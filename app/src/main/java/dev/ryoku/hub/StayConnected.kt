package dev.ryoku.hub

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.content.ContextCompat
import dev.ryoku.hub.enhanced.EnhancedClipboard
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ryotunes.HubApp
import dev.ryoku.hub.ui.AutoCopy
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun presenceTargets(ids: List<String>, selected: String?, service: String?, visible: Boolean,
                             fromService: Boolean = false): Set<String> = when {
    fromService && service != null -> ids.toSet() - service
    !fromService && visible && service == null -> ids.filterNot { it == selected }.toSet()
    else -> emptySet()
}

internal suspend fun keepPresent(saved: List<Peer>, targets: Set<String>, status: suspend (Peer) -> Unit) = supervisorScope {
    for (peer in saved.distinctBy { it.id }) if (peer.id in targets) launch {
        var wait = 5_000L
        while (isActive) {
            try {
                status(peer)
                wait = 5_000L
            } catch (e: LinkException) {
                // Status can return 403 during a desktop lock transition; 401 needs a new pairing.
                if (e.code == 401) return@launch
                wait = (wait * 2).coerceAtMost(30_000L)
            }
            delay(wait)
        }
    }
}

private val PAIR_AGAIN get() = tr("Pair this computer again in Super + K → Phone.")
private val UPDATE_REQUIRED get() = tr("Update Ryoku on this computer to stay connected.")

internal suspend fun retryEventPoll(error: LinkException, backoff: Long, polling: Boolean,
                                    onRetry: (String) -> Unit, wait: suspend (Long) -> Unit = { delay(it) }): Long {
    if (error.code == 401) throw error
    val update = polling && error.code == 404
    onRetry(if (update) UPDATE_REQUIRED else tr("Reconnecting…"))
    wait(if (update) 30_000L else backoff)
    return (backoff * 2).coerceAtMost(30_000L)
}

internal data class Session(
    val id: String? = null,
    val auto: AutoCopy = AutoCopy.Off,
    val detail: String? = null,
    val rejected: String? = null,
    val message: String? = null
) {
    fun detailFor(peerId: String?): String? = when {
        peerId == null -> null
        peerId == rejected -> PAIR_AGAIN
        peerId == id -> detail
        else -> null
    }
}

class StayConnected : Service() {
    companion object {
        internal const val STOP = "disconnect"
        internal val session = MutableStateFlow(Session())
        private var running: StayConnected? = null
        private val pairings = MutableStateFlow(0L)

        internal fun pairingsChanged(repaired: String? = null) {
            if (repaired != null) session.update {
                if (it.rejected == repaired) it.copy(rejected = null,message = null) else it
            }
            pairings.update { it + 1 }
        }

        // Retarget only a running service, never enqueue a new opt-in.
        internal fun move(id: String) { running?.connect(id,false) }

        internal fun start(context: Context, id: String, enhanced: Boolean) {
            val intent = Intent(context,StayConnected::class.java)
                .putExtra("id",id).putExtra("enhanced",enhanced)
            ContextCompat.startForegroundService(context,intent)
        }

        internal fun stop(context: Context) {
            running?.end()
            context.stopService(Intent(context,StayConnected::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client by lazy { LinkClient(this) }
    private val alerts by lazy { HubAlerts(this) }
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private var job: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || intent?.getStringExtra("id") == null) {
            end()
            return START_NOT_STICKY
        }
        val id = intent.getStringExtra("id")!!
        val enhanced = intent.getBooleanExtra("enhanced",false)
        startForeground(HubAlerts.SESSION, alerts.session("Ryoku Hub",tr("Connecting…")),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        running = this
        connect(id,enhanced)
        return START_NOT_STICKY
    }

    private fun end(message: String? = null, rejected: String? = null) {
        if (running === this) {
            running = null
            job?.cancel()
            session.value = Session(rejected = rejected, message = message)
        }
        stopSelf()
    }

    private fun connect(id: String, enhanced: Boolean) {
        if (!manager.areNotificationsEnabled()) return end(tr("Allow Hub notifications to stay connected."))
        job?.cancel()
        alerts.clear()
        session.value = Session(id, if (enhanced) AutoCopy.Starting else AutoCopy.Off)
        job = scope.launch(Dispatchers.Main) {
            try {
                manager.notify(HubAlerts.SESSION, alerts.session("Ryoku Hub",tr("Connecting…")))
                coroutineScope {
                    launch {
                        while (isActive) {
                            if (!manager.areNotificationsEnabled()) throw LinkException(tr("Allow notifications to stay connected."))
                            delay(5_000)
                        }
                    }
                    launch {
                        pairings.collectLatest {
                            while (isActive) {
                                val saved = try { client.peers() } catch (_: LinkException) {
                                    delay(5_000)
                                    continue
                                }
                                val targets = presenceTargets(saved.map { it.id },null,id,false,true)
                                keepPresent(saved,targets) { client.status(it) }
                                break
                            }
                        }
                    }
                    val peer = client.peers().firstOrNull { it.id == id }
                    try {
                        if (peer == null) throw LinkException(PAIR_AGAIN,401)
                        watch(peer,enhanced)
                    } catch (e: LinkException) {
                        if (e.code != 401 || client.peers().none { it.id != id }) throw e
                        ensureActive()
                        alerts.clear()
                        session.value = Session(id,rejected = id,message = PAIR_AGAIN)
                        manager.notify(HubAlerts.SESSION, alerts.session(peer?.name ?: "Ryoku Hub",PAIR_AGAIN))
                        awaitCancellation()
                    }
                }
            } catch (e: LinkException) {
                ensureActive()
                if (e.code == 401) end(PAIR_AGAIN,rejected = id) else end(e.message)
            } catch (_: SecurityException) {
                ensureActive()
                end(tr("Allow Hub notifications to stay connected."))
            }
        }
    }

    private fun unlocked(): Boolean {
        val lock = getSystemService(KeyguardManager::class.java)
        return getSystemService(PowerManager::class.java).isInteractive && !lock.isKeyguardLocked && !lock.isDeviceLocked
    }

    // The thread names the phone kept for that computer, so a notice can say which one ended. A thread the
    // page never carried is left unnamed and the notice falls back to the computer.
    private fun names(peer: String): Map<String, String> =
        (application as HubApp).ryoni.state.value[peer]?.index?.threads?.associate { it.id to it.title }
            ?: emptyMap()

    private suspend fun watch(peer: Peer, enhanced: Boolean) = coroutineScope {
        val relay = ClipRelay()
        val mutex = Mutex()
        val initialized = CompletableDeferred<Unit>()
        var permission = false
        var previousDetail = ""
        var sender: Job? = null
        fun publish(state: Session) {
            session.value = state
            val detail = when {
                state.detail != null -> state.detail
                state.auto == AutoCopy.Active && permission -> tr("Files, camera and clipboard")
                state.auto == AutoCopy.Active -> tr("Clipboard paused")
                else -> tr("Listening for files, photos and Ryoni requests")
            }
            if (detail != previousDetail) {
                previousDetail = detail
                manager.notify(HubAlerts.SESSION, alerts.session(peer.name,detail))
            }
        }
        fun canCopy() = isActive && permission && unlocked() &&
            session.value.auto == AutoCopy.Active && session.value.id == peer.id
        fun pause() {
            sender?.cancel()
            permission = false
            relay.suspendSync()
        }
        val service = if (!enhanced) null else EnhancedClipboard(this@StayConnected,
            unlocked = { isActive && unlocked() },
            onText = { text ->
                if (canCopy()) {
                    val ticket = relay.local(text)
                    if (ticket != null) {
                        sender?.cancel()
                        sender = launch {
                            try {
                                mutex.withLock {
                                    if (canCopy() && relay.current(ticket)) client.setClipboard(peer,text)
                                }
                            } catch (_: LinkException) {
                                pause()
                            }
                        }
                    }
                }
            },
            onState = { state ->
                if (isActive) {
                    if (state != AutoCopy.Active) pause()
                    publish(session.value.copy(auto = state))
                    initialized.complete(Unit)
                }
            },
            onUnsafe = {
                sender?.cancel()
                relay.protect()
            })
        val screen = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = pause()
        }
        ContextCompat.registerReceiver(this@StayConnected, screen,IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            service?.let {
                it.start()
                withTimeoutOrNull(11_000L) { initialized.await() }
            }
            var revision = ""
            var backoff = 1500L
            // The desktop's own lock, so the moment it comes back is a moment worth using.
            var deskOpen = false
            // The page this phone kept for that computer, taken once from the disk so a finished thread can
            // be named. Nothing is asked of the desktop for it, and a computer the phone never saved leaves
            // the notices without a thread name, which is how they read today.
            (application as HubApp).ryoni.open(peer.id)
            val beat = DeskBeat()
            // Sent before this began: those answers were read in the app long ago.
            (application as HubApp).ryoni.answering(peer.id)
            while (isActive) {
                if (!manager.areNotificationsEnabled()) throw LinkException(tr("Allow notifications to stay connected."))
                var polling = true
                try {
                    val listen = session.value.auto == AutoCopy.Active && unlocked()
                    beat.sent((application as HubApp).ryoni.answering(peer.id))
                    val events = client.events(peer,revision,listen)
                    polling = false
                    ensureActive()
                    // Words that waited out a bad link or a sleeping computer go the moment the answer
                    // lands, instead of sitting until the system's own run comes around.
                    val owed = backoff != 1500L
                    val woke = events.unlocked && !deskOpen
                    deskOpen = events.unlocked
                    revision = events.revision
                    backoff = 1500L
                    if (owed || woke) (application as HubApp).ryoni.deliver(peer.id)
                    alerts.update(peer,events)
                    // A thread that stopped working between two answers is news. The first answer after a
                    // connect only records what is busy: the phone was elsewhere while that was working.
                    val gone = beat.read(events, HubAlerts.showing)
                    if (gone.isNotEmpty()) alerts.finished(peer, gone.toList(), names(peer.id))
                    permission = events.clipboard && listen && unlocked()
                    if (!canCopy()) pause()
                    publish(session.value.copy(detail = null))
                    if (canCopy()) {
                        val ticket = relay.changed(events.clipRevision)
                        if (ticket != null) mutex.withLock {
                            if (canCopy() && relay.current(ticket)) {
                                val text = try { client.clipboard(peer) } catch (error: LinkException) {
                                    if (error.code != 422) throw error
                                    null
                                }
                                if (text != null && canCopy() && relay.receive(ticket,text)) {
                                    getSystemService(ClipboardManager::class.java)
                                        .setPrimaryClip(ClipData.newPlainText("Ryoku Hub",text))
                                }
                            }
                        }
                    }
                    delay(100)
                } catch (e: LinkException) {
                    ensureActive()
                    pause()
                    backoff = retryEventPoll(e,backoff,polling,{ detail ->
                        revision = ""
                        alerts.clear()
                        publish(session.value.copy(detail = detail))
                    })
                }
            }
        } finally {
            unregisterReceiver(screen)
            service?.close()
            sender?.cancel()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        alerts.clear()
        if (running === this) {
            running = null
            session.value = Session()
        }
        super.onDestroy()
    }
}

package dev.ryoku.hub

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.content.ContextCompat
import dev.ryoku.hub.enhanced.EnhancedClipboard
import dev.ryoku.hub.enhanced.EnhancedState
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.AutoCopy
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class Session(
    val id: String? = null,
    val auto: AutoCopy = AutoCopy.Off,
    val offline: Boolean = false,
    val message: String? = null
)

class StayConnected : Service() {
    companion object {
        internal const val STOP = "disconnect"
        internal val session = MutableStateFlow(Session())

        internal fun start(context: Context, id: String, enhanced: Boolean) {
            val intent = Intent(context,StayConnected::class.java)
                .putExtra("id",id).putExtra("enhanced",enhanced)
            ContextCompat.startForegroundService(context,intent)
        }

        internal fun stop(context: Context) {
            context.stopService(Intent(context,StayConnected::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client by lazy { LinkClient(this) }
    private val alerts by lazy { HubAlerts(this) }
    private var job: Job? = null
    private var ending: String? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || intent?.getStringExtra("id") == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val id = intent.getStringExtra("id")!!
        val enhanced = intent.getBooleanExtra("enhanced",false)
        job?.cancel()
        alerts.clear()
        ending = null
        startForeground(HubAlerts.SESSION, alerts.session("Ryoku Hub","Connecting…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        session.value = Session(id, if (enhanced) AutoCopy.Starting else AutoCopy.Off)
        job = scope.launch {
            try {
                val peer = client.peers().firstOrNull { it.id == id } ?: throw LinkException("Pair this computer again.")
                watch(peer,enhanced)
            } catch (e: LinkException) {
                ensureActive()
                ending = e.message
                stopSelf(startId)
            } catch (_: SecurityException) {
                ensureActive()
                ending = "Allow Hub notifications to stay connected."
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun unlocked(): Boolean {
        val lock = getSystemService(KeyguardManager::class.java)
        return getSystemService(PowerManager::class.java).isInteractive && !lock.isKeyguardLocked && !lock.isDeviceLocked
    }

    private suspend fun watch(peer: Peer, enhanced: Boolean) = coroutineScope {
        val relay = ClipRelay()
        val mutex = Mutex()
        val initialized = CompletableDeferred<Unit>()
        var permission = false
        var previousDetail = ""
        var sender: Job? = null
        val manager = getSystemService(NotificationManager::class.java)
        fun publish(state: Session) {
            session.value = state
            val detail = when {
                state.offline -> "Waiting for your desktop"
                state.auto == AutoCopy.Active && permission -> "Files, camera and clipboard"
                state.auto == AutoCopy.Active -> "Clipboard paused"
                else -> "Listening for files, photos and Ryoni requests"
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
                    if (state != EnhancedState.Active) pause()
                    publish(session.value.copy(auto = when (state) {
                        EnhancedState.Active -> AutoCopy.Active
                        EnhancedState.PermissionRequired -> AutoCopy.PermissionRequired
                        EnhancedState.Unavailable -> AutoCopy.Unavailable
                        EnhancedState.Unsupported -> AutoCopy.Unsupported
                        EnhancedState.Ready -> AutoCopy.Starting
                    }))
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
            while (isActive) {
                if (!manager.areNotificationsEnabled()) throw LinkException("Allow notifications to stay connected.")
                try {
                    val listen = session.value.auto == AutoCopy.Active && unlocked()
                    val events = client.events(peer,revision,listen)
                    revision = events.revision
                    backoff = 1500L
                    alerts.update(peer,events)
                    permission = events.clipboard && listen && unlocked()
                    if (!canCopy()) pause()
                    publish(session.value.copy(offline = false))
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
                    pause()
                    when (e.code) {
                        401 -> throw e
                        404 -> throw LinkException("Update Ryoku on your computer to stay connected.")
                    }
                    revision = ""
                    alerts.clear()
                    publish(session.value.copy(offline = true))
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(30_000L)
                    try { client.status(peer) } catch (_: LinkException) { }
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
        session.value = Session(message = ending)
        super.onDestroy()
    }
}

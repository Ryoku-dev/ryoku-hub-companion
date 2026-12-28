package dev.ryoku.hub

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.*
import dev.ryoku.hub.link.*
import dev.ryoku.hub.music.TunePlayer
import dev.ryoku.hub.ryotunes.youtube.sharedYouTubeLink
import dev.ryoku.hub.ryoni.*
import dev.ryoku.hub.library.*
import dev.ryoku.hub.kit.KitController
import dev.ryoku.hub.input.PadController
import androidx.core.content.FileProvider
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import dev.ryoku.hub.Pc
import dev.ryoku.hub.trf

internal fun Peer.firstPairOptions(saved: List<Peer>, options: PhoneOptions) =
    options.takeUnless { saved.any { it.pin == pin || it.id == id } }

// What the app wears for a computer while it is quiet. With none chosen, the look of the last one
// forgotten, so unpairing does not change how the app looks.
internal fun keptLook(computer: String?, saved: (String) -> String?) = deskLook(saved("look-${computer ?: "none"}"))

// Messages and tasks the phone still has to send that computer. One in doubt or refused is not waiting.
internal fun waitingOrders(jobs: List<OutboxJob>, computer: String?) = jobs.count {
    it.peer == computer && (it.state == JobState.Sending || it.state == JobState.Waiting && !it.asked)
}

internal fun Page.pairingOrigin(networkOrigin: Page): Page? =
    when (val source = if (this == Page.Network) networkOrigin else this) {
        Page.Pair, Page.Scan -> null
        Page.RyoTunes, Page.Ryoni -> source
        else -> Page.Home
    }

class HubModel(app: Application, saved: SavedStateHandle) : AndroidViewModel(app), HubActions {
    private val photo = CameraHandoff(app,saved)
    private var target: String? = null
    internal var reviewTarget by mutableStateOf<String?>(null)
    internal var threadTarget by mutableStateOf<String?>(null)
    // The computer a notice pointed to, so Ryoni lists it even while another one was chosen there.
    internal var noticeComputer by mutableStateOf("")
    private var destination: Page? = null
    private val prefs = app.getSharedPreferences("hub",0)
    internal val client = LinkClient(app)
    // Where the person was in Ryoni. A desktop that is off, locked or unpaired never empties this: the
    // page opens from the phone's own memory and says what it is holding.
    internal val conversations = dev.ryoku.hub.ryoni.ConversationMemory()
    private val clip = Clipboard(app,client)
    private val desk = ryoniDesk(app,client)
    internal var peers = emptyList<Peer>()
        private set
    internal val peer get() = peers.firstOrNull { it.id == state.selected?.id }
    private var poll: Job? = null
    private var transfer: Job? = null
    private var loadingImage: Job? = null
    private var foreground = false
    private var presence: Job? = null
    private var focused = false
    private var pending = emptyList<Uri>()
    private var pendingText: String? = null
    private var externalShare = false
    private var preparingShare: Job? = null
    private var kept = emptyList<String>()  // the share card's orders, once they are all on the disk
    private var keeping: Job? = null
    private var sending = false             // the person pressed Send on this card
    private var aside = false               // its copy was made while the computer had not answered
    private val removed = mutableSetOf<String>()  // taken back by hand, so their going is not called sent
    internal val connectionRequest = Channel<String>(Channel.CONFLATED)
    internal val shareResult = Channel<String?>(Channel.CONFLATED)
    internal val installDownload = Channel<Exchange>(Channel.CONFLATED)
    var state by mutableStateOf(HubState(
        design = prefs.getString("look",null).orEmpty().design(),
        // Worn from the first frame, so opening the app away from the computer does not change its look twice.
        kept = keptLook(prefs.getString("selected",null)),
        follow = prefs.getBoolean("follow",true),dark = prefs.getBoolean("dark",true)
    ))
        private set

    private val library = MusicController(viewModelScope,client) { music ->
        state = state.copy(music = music)
    }

    private val tools = KitController(viewModelScope,client) { state = state.copy(kit = it) }
    private val pointer = PadController(viewModelScope,client) { state = state.copy(pad = it) }
    internal val updater = HubUpdater(app,viewModelScope,client) { state = state.copy(release = it) }
    private var networkJob: Job? = null
    private var networkOrigin = Page.Settings
    private var pairOrigin = Page.Home
    private var deskTool: Page? = null
    private var binderOrigin = Page.Home

    override fun kit(event: KitEvent) = tools.dispatch(event)
    override fun pad(event: PadEvent) = pointer.dispatch(event)
    private fun keptLook(id: String?) = keptLook(id) { prefs.getString(it,null) }

    override fun updateSource(github: Boolean) = updater.source(github)
    override fun checkUpdate() {
        if (state.release.github || state.release.offer != null) updater.check()
        else {
            notice(trf("Checking %s for updates…",state.selected?.name ?: tr("desktop")))
            refresh()
        }
    }
    fun systemUnavailable() = notice(tr("This action isn’t available on this phone."))

    override fun tryNetwork(tailscale: Boolean) {
        val p = peer ?: return
        if (networkJob?.isActive == true || state.progress != null) return
        networkJob = run {
            state = state.copy(switching = true)
            try {
                val connected = client.status(p, if (tailscale) "tailscale" else "lan")
                if (p == peer) {
                    notice(trf("Connected via %s",connected.route))
                    refresh()
                }
            } finally { state = state.copy(switching = false) }
        }
    }

    override fun downloadLink() {
        val link = pendingText?.trim() ?: return
        if (state.desktop?.downloads != true || state.progress != null) return
        dropKept()
        externalShare = false
        finishShare(null)
        open(Page.Kit)
        kit(KitEvent.Link(link))
    }

    private var sleeve: Job? = null
    private var track: Triple<String,String,String>? = null

    private fun updateSections() {
        val d = state.desktop
        tools.update(peer,foreground && state.page == Page.Kit && d != null,d?.downloads == true,bots = false)
        pointer.update(peer,foreground && d?.input == true &&
            (state.page == Page.Trackpad || (state.page == Page.Viewer && d.screen)))
        if (d == null) updater.update(null,null)
        val desktopPage = state.page == Page.DesktopMusic ||
            (state.page == Page.RyoTunes && state.desktopControl)
        library.update(peer,foreground && desktopPage && state.desktop != null,
            state.desktop?.music == true,locked = state.desktop?.locked == true)
        val p = peer
        val current = if (p != null && d != null && d.music && d.track.isNotEmpty())
            Triple(p.id,d.track,d.artist) else null
        if (current == track) return
        sleeve?.cancel()
        state = state.copy(cover = null)
        track = current
        if (p == null || current == null) return
        sleeve = viewModelScope.launch {
            try {
                val song = client.onDesktop(p) { json("music/now").nowPlaying() } ?: return@launch
                if (song.title == current.second && song.artist == current.third && song.art.isNotEmpty()) {
                    val cover = DesktopMedia(client,p).artwork(song.art)
                    if (current == track) state = state.copy(cover = cover)
                }
            } catch (_: LinkException) { }
        }
    }

    override fun music(event: MusicEvent) = library.dispatch(event)

    init {
        viewModelScope.launch {
            desk.wake()
            desk.shares.collect { followShare(); listShares() }
        }
        viewModelScope.launch { desk.upload.collect { followShare() } }
        viewModelScope.launch { desk.jobs.collect { state = state.copy(owed = waitingOrders(it,state.selected?.id)) } }
        viewModelScope.launch {
            try { peers = client.peers() } catch (e: LinkException) { notice(e.message) }
            val selected = peers.find { it.id == target } ?: peers.find { it.id == prefs.getString("selected",null) } ?: peers.firstOrNull()
            val initial = peers.isEmpty() && !prefs.getBoolean("started",false)
            val standalone = peers.isEmpty() && prefs.getBoolean("listen",false)
            state = state.copy(ready = true,page = if (standalone) Page.RyoTunes else if (initial) Page.Welcome else Page.Home,
                onboarding = initial && !standalone,computers = peers.map { it.entry() })
            choose(selected)
            destination?.let { if (selected != null || it == Page.RyoTunes) open(it) }
            if (photo.ready && selected != null && photo.owner == selected.id) cameraResult(true)
            viewModelScope.launch { publishComputers(app,peers) }
            viewModelScope.launch(Dispatchers.IO) {
                photo.clean()
                TunePlayer.cleanup(app)
            }
        }
        viewModelScope.launch {
            TunePlayer.state.collect { playback ->
                playback.error?.let {
                    notice(it)
                    TunePlayer.clearError()
                }
                val current = if (playback.peerId == null) null else LocalPlayback(
                    Song(playback.title,playback.artist,playback.positionMs),
                    playback.durationMs,playback.playing,playback.preparing)
                state = state.copy(playback = current)
            }
        }
        viewModelScope.launch {
            var lastServiceId: String? = null
            StayConnected.session.collect { session ->
                if (lastServiceId != session.id) {
                    lastServiceId = session.id
                    updatePresence()
                }
                val active = session.id != null && session.id == state.selected?.id
                val selected = state.selected?.id
                val mode = if (active) session.auto else AutoCopy.Off
                if (mode != state.autoCopy) clip.reset()
                state = state.copy(connected = active,autoCopy = mode,connectionDetail = session.detailFor(selected))
                if (session.rejected == null || session.rejected == selected) session.message?.let(::notice)
            }
        }
    }

    private fun notice(message: String?) { state = state.copy(notice = message) }
    override fun clearNotice() = notice(null)
    override fun say(message: String) = notice(message)

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (error: LinkException) {
            notice(error.message)
        } catch (_: java.io.IOException) {
            notice(tr("Check that this phone has enough storage, then try again."))
        }
    }

    override fun quality(sharp: Boolean) { state = state.copy(sharp = sharp) }

    override fun open(page: Page) {
        if (state.page == Page.Desk) deskTool = page.takeIf { target -> deskTools.any { it.page == target } }
        else if (state.page == deskTool && page != Page.Viewer && page != Page.Network && page != deskTool) deskTool = null
        if (page!=Page.Ryoni) { reviewTarget=null; noticeComputer=""; HubAlerts.showing = null }
        if (page == Page.Pair) state.page.pairingOrigin(networkOrigin)?.let { origin ->
            phoneOptions(PhoneOptions())
            pairOrigin = origin
        }
        if (page == Page.Binder && state.page != Page.Binder) binderOrigin = state.page
        if (page == Page.Network && state.page != Page.Network) networkOrigin = state.page
        if (page == Page.RyoTunes && state.selected == null) prefs.edit().putBoolean("listen",true).apply()
        if (page == Page.Home) prefs.edit().putBoolean("started",true).apply()
        state = state.copy(page = page,desktopControl = false,
            onboarding = state.onboarding && (page < Page.Home || page == Page.Network), notice = null)
        updateSections()
    }

    override fun controlDesktop() {
        open(Page.RyoTunes)
        state = state.copy(desktopControl = true)
        updateSections()
    }

    override fun back() {
        if (state.pairing) return
        if (state.page == Page.Pair && pairOrigin == Page.RyoTunes && !externalShare && state.share != null)
            dismissShare()
        if (state.page == Page.RyoTunes && state.desktopControl) {
            if (state.music.playlist != null) return music(MusicEvent.Back)
            state = state.copy(desktopControl = false)
            updateSections()
            return
        }
        if (state.page == Page.DesktopMusic && state.music.playlist != null) return music(MusicEvent.Back)
        if (state.page == deskTool) return open(Page.Desk)
        open(when (state.page) {
            Page.Appearance -> if (state.onboarding) Page.Welcome else Page.Settings
            Page.Network -> networkOrigin
            Page.Binder -> binderOrigin
            Page.About -> Page.Settings
            Page.Viewer -> Page.Mirror
            Page.Mirror, Page.Trackpad, Page.Desk -> Page.Remote
            Page.Scan -> Page.Pair
            Page.Pair -> if (state.onboarding) Page.Welcome else pairOrigin
            else -> Page.Home
        })
    }

    override fun appearance(design: Design, dark: Boolean, follow: Boolean) {
        prefs.edit().putString("look",design.name).putBoolean("dark",dark).putBoolean("follow",follow).apply()
        state = state.copy(design = design, dark = dark, follow = follow)
    }

    fun focus(focused: Boolean) {
        if (this.focused == focused) return
        this.focused = focused
        clip.pause()
        if (focused) refresh()
    }

    fun visible(visible: Boolean) {
        foreground = visible
        // Leaving a share the computer has not answered about keeps it: the app may not come back.
        if (!visible) handOver()
        if (!visible && state.share != null && state.desktop == null && kept.isEmpty() && state.shareLine == null)
            peer?.let(::keepShare)
        updatePresence()
        if (!visible) {
            if (state.page == Page.Viewer) open(Page.Mirror)
            focus(false)
            HubAlerts.showing = null
        }
        refresh()
    }

    private fun updatePresence() {
        presence?.cancel()
        val saved = peers
        val targets = presenceTargets(saved.map { it.id },peer?.id,StayConnected.session.value.id,foreground)
        presence = if (targets.isEmpty()) null else viewModelScope.launch {
            keepPresent(saved,targets) { client.status(it) }
        }
    }

    override fun refresh() {
        poll?.cancel()
        updateSections()
        if (!foreground) return
        val p = peer ?: return
        poll = viewModelScope.launch {
            var retryViewer = true
            while (isActive) {
                try {
                    val data = client.status(p)
                    ensureActive()
                    if (peer?.id != p.id) return@launch
                    retryViewer = true
                    val screen = data.view(state.desktop)
                    updater.update(p, data.build.takeIf { data.updates })
                    val capture = data.capture?.let { CaptureRequest(it.id,it.folder) }
                    if (photo.ready && data.files && photo.request != capture?.id && state.progress == null) {
                        discardPhoto()
                        notice(tr("That camera request ended."))
                    }
                    val look = DeskLook(screen.style,screen.accent,screen.dark)
                    if (look != state.kept) prefs.edit().putString("look-${p.id}",look.saved()).apply()
                    val was = state.desktop
                    state = state.copy(desktop = screen, kept = look, capture = capture, offlineReason = null, removed = false)
                    updateSections()
                    // Back, unlocked or allowed again: what waits for it goes now.
                    if (was == null || was.clipboard != screen.clipboard || was.files != screen.files) desk.deliver(p.id)
                    holdShare()
                    listShares()
                    if (screen.wallpaper == null && data.preview && data.wallpaper.isNotEmpty()) {
                        try {
                            val image = client.wallpaper(p)
                            ensureActive()
                            if (peer?.id != p.id) return@launch
                            state = state.copy(desktop = screen.copy(wallpaper = image))
                        } catch (_: LinkException) { }
                    }
                    ensureActive()
                    if (focused && state.syncing && state.autoCopy != AutoCopy.Active && data.clipboard && state.progress == null && state.share == null) {
                        try { clip.tick(p)?.let(::copied) } catch (_: LinkException) { clip.reset() }
                    } else if (!data.clipboard || state.share != null) clip.reset()
                } catch (e: LinkException) {
                    ensureActive()
                    if (peer?.id != p.id) return@launch
                    clip.reset()
                    if (retryViewer && state.page == Page.Viewer && e.code == 0) {
                        retryViewer = false
                        state = state.copy(desktop = state.desktop?.copy(input = false))
                        updateSections()
                        delay(400)
                        continue
                    }
                    state = state.copy(desktop = null,capture = null,offlineReason = e.message,removed = e.code == 401)
                    updateSections()
                    holdShare()
                    listShares()
                    if (e.code == 401) {
                        if (TunePlayer.state.value.peerId == p.id) stopSong()
                        break
                    }
                }
                delay(if (state.desktop == null) 5000L else if (state.syncing || state.page == Page.Home) 1600L else 3000L)
            }
        }
    }

    private fun choose(p: Peer?) {
        networkJob?.cancel()
        clip.reset()
        if (foreground && p != null && StayConnected.session.value.id != p.id) StayConnected.move(p.id)
        val session = StayConnected.session.value
        val connected = p != null && session.id == p.id
        val cast = dev.ryoku.hub.stream.PhoneCastService.state.value
        if (cast.peerId != null && cast.peerId != p?.id) dev.ryoku.hub.stream.PhoneCastService.stop(getApplication())
        // A copy set aside goes with its computer, before the card turns to another.
        if (aside && state.selected?.id != p?.id) dropKept()
        // A kept card belongs to the computer it was kept for; the list still holds it.
        if (kept.isNotEmpty() && state.selected?.id != p?.id) closeShare()
        if (photo.owner != p?.id) discardPhoto()
        if (state.selected?.id != p?.id) discardMarkup()
        prefs.edit().putString("selected",p?.id).apply()
        state = state.copy(selected = p?.entry(),copiedToDesktop = null,desktop = null,kept = keptLook(p?.id),offlineReason = null,removed = false,
            owed = waitingOrders(desk.jobs.value,p?.id),capture = null,
            connected = connected, autoCopy = if (connected) session.auto else AutoCopy.Off,
            connectionDetail = session.detailFor(p?.id),
            recent = p?.let { Transfers.decode(prefs.getString("files-${it.id}",null)) }.orEmpty(),
            syncing = p != null && prefs.getBoolean("sync-${p.id}",false))
        // A share card still open: no status of this computer has answered yet.
        holdShare()
        updatePresence()
        refresh()
    }

    override fun select(id: String) {
        if (transfer?.isActive == true) return notice(tr("Finish the transfer first."))
        choose(peers.find { it.id == id })
        if (state.page != Page.RyoTunes) open(Page.Home)
    }

    override fun forget(id: String) {
        if (transfer?.isActive == true) return notice(tr("Finish the transfer first."))
        val current = peers.find { it.id == id } ?: return
        run {
            if (TunePlayer.state.value.peerId == id) stopSong()
            client.forget(current)
            peers = peers - current
            StayConnected.pairingsChanged()
            launchShortcuts()
            if (peers.isEmpty()) prefs.edit().putString("look-none",prefs.getString("look-$id",null)).apply()
            prefs.edit().remove("sync-$id").remove("files-$id").remove("look-$id").apply()
            state = state.copy(computers = peers.map { it.entry() })
            if (state.selected?.id == id) choose(peers.firstOrNull())
            if (StayConnected.session.value.id == id) {
                val remaining = peer ?: peers.firstOrNull()
                if (foreground && remaining != null) StayConnected.move(remaining.id)
                else StayConnected.stop(getApplication())
            }
            updatePresence()
            // Last, so nothing still running for it can put a notice back up.
            HubAlerts(getApplication()).forget(id)
        }
    }

    fun decodeCode(uri: Uri) {
        run {
            val link = readCode(getApplication(),uri)
            if (state.page == Page.Pair) pair(link)
        }
    }

    override fun phoneOptions(options: PhoneOptions) {
        if (!state.pairing) state = state.copy(phoneOptions = options)
    }

    override fun pair(uri: String) {
        if (state.pairing) return
        state = state.copy(pairing = true)
        run {
            try {
                val linked = client.pair(uri)
                val options = linked.firstPairOptions(peers,state.phoneOptions)
                if (options != null) prefs.edit().putBoolean("sync-${linked.id}",options.clipboard).apply()
                peers = client.peers()
                StayConnected.pairingsChanged(repaired = linked.id)
                if (StayConnected.session.value.id == linked.id) StayConnected.move(linked.id)
                launchShortcuts()
                state = state.copy(computers = peers.map { it.entry() })
                choose(linked)
                open(if (state.onboarding) Page.Home else pairOrigin)
                notice(trf("Paired with %s",linked.name))
                if (options?.alerts == true) connectionRequest.trySend(linked.id)
            } finally { state = state.copy(pairing = false) }
        }
    }

    private var copyHint: Job? = null

    private fun copied(send: Boolean) {
        copyHint?.cancel()
        state = state.copy(copiedToDesktop = send)
        copyHint = viewModelScope.launch {
            delay(3200)
            state = state.copy(copiedToDesktop = null)
        }
    }

    override fun clipboard(send: Boolean) {
        val p = peer ?: return
        run {
            clip.transfer(p,send)
            if (p == peer && focused) copied(send)
        }
    }

    override fun sync(enable: Boolean) {
        val p = peer ?: return
        prefs.edit().putBoolean("sync-${p.id}",enable).apply()
        if (!enable && state.connected && state.autoCopy != AutoCopy.Off) startSession(false)
        state = state.copy(syncing = enable)
        clip.reset()
        refresh()
    }

    private fun launchShortcuts() {
        viewModelScope.launch { publishComputers(getApplication(),peers) }
    }

    fun showReviews(id:String?) {
        if (id==null || !validId.matches(id)) return
        navigate(Page.Ryoni,id)
        reviewTarget=id
        noticeComputer=id
    }

    // Where the notice about one thread lands: that computer's page, then the thread it named. A name from a
    // lock screen is only a hint, so words that are not one of our ids simply open the page.
    fun openThread(peer:String?, thread:String?) {
        if (peer==null || !validId.matches(peer)) return
        navigate(Page.Ryoni,peer)
        threadTarget = thread?.takeIf { validId.matches(it) }
        noticeComputer = peer
    }

    fun navigate(page: Page, id: String? = null) {
        destination = page
        target = id
        if (!state.ready) return
        if (id != null && peers.any { it.id == id } && id != peer?.id) select(id)
        if (peer != null || page == Page.RyoTunes) open(page)
        refresh()
    }

    fun connectionAllowed(granted: Boolean) {
        if (!granted) return notice(tr("Allow notifications for files, photos and Ryoni requests."))
        startSession(false)
    }

    fun startSession(enhanced: Boolean) {
        val p = peer ?: return
        if (!foreground) return notice(tr("Open Hub to start a connection."))
        if (enhanced && (!state.connected || !state.syncing)) return
        try {
            StayConnected.start(getApplication(), p.id, enhanced)
        } catch (_: IllegalStateException) {
            notice(tr("Open Hub to start a connection."))
        } catch (_: SecurityException) {
            notice(tr("Check notification access and try again."))
        }
    }

    fun newPhoto(): Uri? {
        val p = peer ?: return null
        val request = state.capture
        if (request == null) {
            notice(tr("That request is no longer available."))
            return null
        }
        if (state.progress != null) return null
        state = state.copy(photo = null,notice = null)
        return photo.begin(p.id,request)
    }

    fun cameraError(message: String) {
        if (!photo.ready) discardPhoto()
        notice(message)
    }

    fun cameraResult(success: Boolean) {
        if (!success) return discardPhoto()
        if (photo.owner == null) return
        run {
            try {
                val preview = photo.preview()
                if (photo.owner == peer?.id && photo.ready) state = state.copy(photo = preview,notice = null)
            } catch (error: LinkException) {
                discardPhoto()
                notice(error.message)
            }
        }
    }

    override fun discardPhoto() {
        photo.clear()
        state = state.copy(photo = null)
    }

    override fun declinePhoto() {
        val p = peer ?: return
        val id = state.capture?.id ?: return
        discardPhoto()
        run {
            client.decline(p,id)
            if (peer == p && state.capture?.id == id) state = state.copy(capture = null)
            refresh()
        }
    }

    override fun sendPhoto() {
        val request = state.capture ?: return notice(tr("Reconnect to your computer before sending."))
        if (photo.owner != peer?.id || photo.request != request.id || !photo.ready) return
        transfer { p, progress ->
            val file = client.photo(p,request.id,photo.jpeg,progress)
            rememberFile(Exchange(file))
            discardPhoto()
            state = state.copy(capture = null)
            trf("Saved to %s on %s",request.folder,p.name)
        }
    }

    override fun markup(file: Exchange) {
        val p = peer ?: return
        if (loadingImage?.isActive == true || state.markup != null) return
        if (file.uri == null || file !in state.recent || state.progress != null) return
        loadingImage = run {
            val doc = MarkupImages.open(getApplication(),file)
            if (peer == p && state.page == Page.Files && state.markup == null)
                state = state.copy(markup = doc,notice = null)
        }
    }

    override fun discardMarkup() { state = state.copy(markup = null) }

    override fun sendMarkup() {
        val doc = state.markup ?: return
        transfer { p, progress ->
            val app = getApplication<Application>()
            val output = MarkupImages.render(app,doc)
            try {
                val uri = FileProvider.getUriForFile(app,app.packageName + ".photos",output)
                val name = client.send(p,uri,progress)
                rememberFile(Exchange(name))
                discardMarkup()
                trf("Sent %s to %s",name,p.name)
            } finally { output.delete() }
        }
    }

    override fun playHere(id: String) {
        val current = state.desktop ?: return
        val file = current.inbox.firstOrNull { it.id == id } ?: return
        val song = file.tune ?: return
        if (!current.controls) return notice(trf("Turn on %s.",Pc.controls))
        if (TunePlayer.state.value.transferId == id) return
        val app = getApplication<dev.ryoku.hub.ryotunes.HubApp>()
        if (song.youtubeId.isNotBlank()) {
            transfer { p, _ ->
                val link = "https://music.youtube.com/watch?v=${song.youtubeId}"
                val track = RyoTrack("youtube:${song.youtubeId}",link,song.title,song.artist,
                    art = "https://i.ytimg.com/vi/${song.youtubeId}/hqdefault.jpg",link = link)
                state = state.copy(transferLabel = trf("Getting %s ready",song.title))
                app.player.acceptDesktop(track,song.positionMs) {
                    if (!foreground || p != peer) throw LinkException(tr("Return to Hub to switch devices."))
                    client.pauseTune(p,id)
                }
                open(Page.RyoTunes)
                try { client.finishTune(p,id) } catch (_: java.io.IOException) { }
                tr("Playing on this phone")
            }
            return
        }
        transfer { p, progress ->
            val audio = try {
                withContext(Dispatchers.IO) { TunePlayer.file(app,id) }
            } catch (_: IllegalStateException) {
                throw LinkException(tr("Check available space on your phone."))
            }
            var started = false
            try {
                val track = Track(song.title,song.artist,song.positionMs)
                client.cacheSong(p,RemoteFile(id,file.name,file.bytes,track),audio,progress)
                if (!foreground) throw LinkException(tr("Return to Hub and tap Play to switch devices."))
                app.player.stop()
                TunePlayer.start(app,audio,song.title,song.artist,p.id,id,song.positionMs)
                started = true
                tr("Switching to this phone…")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) {
                throw LinkException(tr("Open Hub to start playing on this phone."))
            } finally { if (!started) audio.delete() }
        }
    }

    override fun toggleSong() { TunePlayer.toggle(getApplication()) }
    override fun seekSong(positionMs: Long) { TunePlayer.seek(getApplication(),positionMs) }
    override fun stopSong() { TunePlayer.stop(getApplication()) }

    override fun control(action: String,value: Int) {
        val p = peer ?: return
        run {
            client.control(p,action,value)
            if (action == "openTunes") notice(trf("Opening RyoTunes on %s",p.name))
            if (p == peer) refresh()
        }
    }

    fun offer(files: List<Uri>, text: String?, external: Boolean = true, song: RyoTrack? = null) {
        if (files.any { !it.externalContent(getApplication()) }) return notice(tr("Choose files from the system picker."))
        // A card that is kept already can make room: nothing is lost with it.
        if (kept.isNotEmpty() && !aside && state.progress == null) closeShare()
        if (state.progress != null || state.share != null) return notice(tr("Finish the current transfer first."))
        pending = files
        pendingText = text?.takeIf { files.isEmpty() && it.isNotBlank() }
        val description = when {
            files.isNotEmpty() -> if (files.size == 1) tr("1 shared file") else trf("%d shared files",files.size)
            pendingText != null -> pendingText?.take(160)
            else -> return notice(tr("No text or files to send."))
        }
        externalShare = external
        state = state.copy(share = description,shareText = pendingText != null,notice = null,
            sharedMusic = if (external) pendingText?.let(::sharedYouTubeLink) else null)
        if (files.isNotEmpty()) preparingShare = viewModelScope.launch {
            val previews = getApplication<Application>().previewFiles(files)
            if (pending === files) {
                val track = song?.takeIf { files.singleOrNull()?.toString() == it.uri }
                state = state.copy(outgoing = if (track == null) previews else listOf(previews.single().copy(song = track)))
                holdShare()
            }
        }
        if (state.ready && state.selected == null && !state.onboarding) open(Page.Pair)
        holdShare()
    }

    override fun confirmShare() {
        val text = pendingText
        val files = pending
        if (!state.shareReady || text == null && files.size != state.outgoing.size) return
        // Kept first, so a dropped link or a closed app does not lose it. A file too big to keep goes
        // straight from where it is.
        val free = getApplication<Application>().filesDir.usableSpace
        if (keepable(state.outgoing.map { it.bytes },free)) {
            val p = peer ?: return
            sending = true
            state = state.copy(progress = -1f,notice = null,
                transferLabel = if (text != null) null else tr("Sending file"))
            return keepShare(p)
        }
        transfer { p,progress ->
            val message = if (text != null) {
                client.setClipboard(p,text)
                trf("Copied to %s",p.name)
            } else sendFiles(p,files,progress)
            finishShare(message)
            message
        }
    }

    fun takeSharedMusic(): String? {
        if (state.progress != null) return null
        val link = state.sharedMusic ?: return null
        dropKept()
        externalShare = false
        finishShare(null)
        open(Page.RyoTunes)
        return link
    }

    override fun dismissShare() {
        if (state.progress != null) return
        // Cancelled before the computer answered: the copy goes too.
        if (aside) dropKept()
        finishShare(state.shareLine.takeIf { state.shareKept })
    }

    override fun removeShare() {
        dropKept()
        finishShare(null)
    }

    override fun shareTo(id: String) {
        if (id == state.selected?.id) return
        dropKept()
        state = state.copy(shareLine = null)
        select(id)
    }

    private fun finishShare(message: String?) {
        closeShare()
        if (externalShare) shareResult.trySend(message)
    }

    // The card goes; what was kept from it stays on the phone.
    private fun closeShare() {
        preparingShare?.cancel()
        keeping?.cancel()
        pending = emptyList()
        pendingText = null
        kept = emptyList()
        aside = false
        if (sending) state = state.copy(progress = null,transferLabel = null)
        sending = false
        state = state.copy(share = null,shareText = false,sharedMusic = null,outgoing = emptyList(),
            shareKept = false,shareLine = null)
    }

    private fun dropKept() {
        keeping?.cancel()
        aside = false
        val p = peer ?: return
        val ids = kept
        kept = emptyList()
        if (sending) state = state.copy(progress = null,transferLabel = null)
        sending = false
        state = state.copy(shareKept = false)
        if (ids.isNotEmpty()) run { ids.forEach { desk.remove(p.id,it) } }
    }

    // A share its computer cannot take now is kept at once, while Android still lets the app read it.
    // One whose computer has not answered yet is copied too, and set aside until it does.
    private fun holdShare() {
        val p = peer ?: return
        if (state.share == null || state.progress != null) return
        // A line already on the card means keeping it failed: trying again every poll would copy it over and over.
        if (state.shareLine != null) return
        val desktop = state.desktop
        val open = desktop != null && (if (state.shareText) desktop.clipboard else desktop.files)
        val asking = desktop == null && state.offlineReason == null
        when (cardCopy(open,asking,kept.isNotEmpty() || keeping?.isActive == true,aside)) {
            CardCopy.Keep -> keepShare(p)
            CardCopy.KeepAside -> keepShare(p,early = true)
            CardCopy.Hand -> handOver()
            CardCopy.Drop -> dropKept()
            CardCopy.Leave -> {}
        }
    }

    // The sender may have the copy set aside now: its computer cannot take it, or the person left.
    // One still being written goes when it is whole.
    private fun handOver() {
        if (!aside) return
        aside = false
        val p = peer ?: return
        if (kept.isEmpty()) return
        desk.free(kept)
        desk.deliver(p.id)
        state = state.copy(shareKept = true)
        followShare()
    }

    private fun keepShare(p: Peer, early: Boolean = false) {
        if (keeping?.isActive == true) return
        val text = pendingText
        val files = pending
        val previews = state.outgoing
        if (text == null && (files.isEmpty() || previews.size != files.size || previews.any { it.issue != null })) return
        val app = getApplication<Application>()
        // Set aside only what fits without a word: the card is still only asking.
        if (early && !keepable(previews.map { it.bytes },app.filesDir.usableSpace)) return
        previews.firstOrNull { it.bytes > keepLimit }?.let {
            state = state.copy(shareLine = overLimit(it.name,p.name,previews.size))
            return
        }
        // Named before they are written, so a card closed halfway can take back what it began.
        val orders = shareOrders(p.id,if (text != null) listOf(text) else previews.map { it.name },System.currentTimeMillis())
        aside = early
        if (early) desk.hold(orders.map { it.id })
        keeping = viewModelScope.launch {
            var whole = false
            try {
                if (text != null) desk.keep(orders.single(),send = false)
                else orders.forEachIndexed { i,order -> desk.keep(order,send = false) { app.contentResolver.openInputStream(files[i]) } }
                whole = true
                kept = orders.map { it.id }
                if (!aside) {
                    desk.free(kept)
                    desk.deliver(p.id)
                    state = state.copy(shareKept = true)
                    followShare()
                }
            } catch (error: LinkException) {
                aside = false
                if (sending) {
                    sending = false
                    state = state.copy(progress = null,transferLabel = null)
                    notice(error.message)
                } else state = state.copy(shareLine = error.message)
            } finally {
                if (!whole) withContext(NonCancellable) { orders.forEach { runCatching { desk.remove(p.id,it.id) } } }
            }
        }
    }

    // The card follows what became of its orders: gone means the computer has them.
    private fun followShare() {
        if (kept.isEmpty() || aside) return
        val name = state.selected?.name ?: return
        val rows = desk.shares.value.filter { it.id in kept }
        if (rows.isEmpty()) {
            val message = if (state.shareText) trf("Copied to %s",name)
                else if (kept.size == 1) trf("Sent %s to %s",state.outgoing.firstOrNull()?.name.orEmpty(),name)
                else trf("Sent %d files to %s",kept.size,name)
            finishShare(message)
            notice(message)
            return
        }
        val stuck = rows.firstOrNull { it.state == JobState.Failed || it.state == JobState.Unsure }
        // Tried and still here, or refused: the card stops counting and says why.
        if (sending && (stuck != null || rows.any { it.tries > 0 })) {
            sending = false
            state = state.copy(progress = null,transferLabel = null)
        }
        desk.upload.value?.let { (id,part) ->
            if (id in kept) {
                sending = true
                state = state.copy(progress = part,transferLabel = tr("Sending file"))
            }
        }
        state = state.copy(shareLine = when {
            stuck?.state == JobState.Failed -> stuck.reason
            stuck != null -> trf("%s may have this already.",name)
            else -> keptSentence(name,state.desktop,state.shareText,state.removed)
        })
    }

    private fun listShares() {
        val now = System.currentTimeMillis()
        peer?.let { state = state.copy(recent = Transfers.decode(prefs.getString("files-${it.id}",null))) }
        state = state.copy(waiting = desk.shares.value.sortedBy { it.created }.map { job ->
            val name = peers.firstOrNull { it.id == job.peer }?.name ?: tr("your computer")
            KeptShare(job.id,job.peer,name,job.text.trim().take(200),job.blob.isNotEmpty(),age(job.created),
                row(job,name).state,job.reason,lapsed(job,now))
        })
    }

    override fun sendKept(id: String) {
        val share = state.waiting.firstOrNull { it.id == id } ?: return
        run {
            // One in doubt or refused goes as a new order; a waiting one only needs the sender.
            val order = if (share.stuck) desk.retry(share.peer,id).id else id
            val before = desk.shares.value.firstOrNull { it.id == order }?.tries ?: 0
            desk.deliver(share.peer,order)
            val after = desk.shares.first { rows ->
                val job = rows.firstOrNull { it.id == order }
                job == null || job.state == JobState.Unsure || job.state == JobState.Failed ||
                    job.state == JobState.Waiting && job.tries > before
            }.firstOrNull { it.id == order }
            if (after == null) { if (order !in removed) notice(trf("Sent to %s",share.computer)) }
            else if (after.state == JobState.Waiting) notice(trf("%s cannot take it yet. It stays on this phone.",share.computer))
        }
    }

    override fun removeKept(id: String) {
        val share = state.waiting.firstOrNull { it.id == id } ?: return
        removed += id
        run { desk.remove(share.peer,id) }
    }

    private fun transfer(block: suspend (Peer,(Long,Long) -> Unit) -> String) {
        val p = peer ?: return
        if (transfer?.isActive == true) return notice(tr("A transfer is already running."))
        state = state.copy(progress = -1f,notice = null)
        transfer = run {
            try {
                var last = -1
                val done = block(p) { bytes, total ->
                    val percent = if (total <= 0) -1 else (bytes * 100 / total).toInt().coerceIn(0,100)
                    if (percent != last) {
                        last = percent
                        viewModelScope.launch {
                            if (state.progress != null) state = state.copy(progress = percent/100f)
                        }
                    }
                }
                notice(done)
            } finally {
                state = state.copy(progress = null,transferLabel = null)
                refresh()
            }
        }
    }

    private fun rememberFile(file: Exchange) {
        val id = peer?.id ?: return
        // Read back, not taken from the screen: a share sent in the background may have added to it.
        val recent = (listOf(file) + Transfers.decode(prefs.getString("files-$id",null))).take(Transfers.limit)
        prefs.edit().putString("files-$id",Transfers.encode(recent)).apply()
        state = state.copy(recent = recent)
    }

    override fun clearTransfers() {
        val id = peer?.id ?: return
        prefs.edit().remove("files-$id").apply()
        state = state.copy(recent = emptyList())
    }

    fun noViewer() = notice(tr("Open this file from Downloads → Ryoku Hub."))

    private suspend fun sendFiles(p: Peer, files: List<Uri>, progress: Progress): String {
        var name = ""
        for ((index,uri) in files.withIndex()) {
            state = state.copy(transferLabel = if (files.size > 1) trf("Sending %d of %d",index + 1,files.size) else tr("Sending file"),progress = -1f)
            val preview = state.outgoing.first()
            name = client.send(p,uri,progress,UploadInfo(preview.name,preview.bytes))
            rememberFile(Exchange(name))
            if (index < files.lastIndex) {
                pending = files.drop(index + 1)
                state = state.copy(share = trf("%d remaining",pending.size),outgoing = state.outgoing.drop(1))
            }
        }
        return if (files.size == 1) trf("Sent %s to %s",name,p.name) else trf("Sent %d files to %s",files.size,p.name)
    }

    override fun saveDownload(id: String, install: Boolean) {
        val desktop = state.desktop ?: return
        if (!desktop.files || !desktop.downloads || state.progress != null) return
        val file = state.kit.jobs.firstOrNull { it.file?.id == id }?.file ?: return
        if (install && !file.name.isApkName()) return
        val saved = state.recent.firstOrNull { it.downloadId == id && it.name == file.name }
        if (install && saved != null && Transfers.installable(saved)) {
            installDownload.trySend(saved)
            return
        }
        transfer { p,progress ->
            state = state.copy(transferLabel = trf("Saving %s",file.name))
            val uri = client.onDesktop(p) {
                download(getApplication(),RemoteFile(id,file.name,file.bytes),null,progress,DownloadSource.Kit)
            }
            val local = Exchange(file.name,uri.toString(),id)
            rememberFile(local)
            if (install && foreground && state.page == Page.Kit && state.kit.tab == KitTab.Downloads)
                installDownload.trySend(local)
            trf("Saved %s to Downloads",file.name)
        }
    }

    override fun receive(id: String) = saveFiles(state.desktop?.inbox.orEmpty().filter { it.id == id })

    override fun receiveAll() = saveFiles(state.desktop?.inbox.orEmpty().filter { it.tune == null })

    private fun saveFiles(files: List<Incoming>) {
        if (files.isEmpty()) return
        transfer { p,progress ->
            files.forEachIndexed { index, f ->
                val label = if (files.size == 1) trf("Receiving %s",f.name) else trf("Receiving %d of %d",index + 1,files.size)
                state = state.copy(transferLabel = label, progress = -1f)
                val uri = client.receive(p,RemoteFile(f.id,f.name,f.bytes),progress)
                rememberFile(Exchange(f.name,uri.toString()))
                state.desktop?.let { latest ->
                    state = state.copy(desktop = latest.copy(inbox = latest.inbox.filterNot { it.id == f.id }))
                }
            }
            if (files.size == 1) trf("Saved %s to Downloads",files.first().name) else trf("Saved %d files to Downloads",files.size)
        }
    }

    override fun cancelTransfer() {
        if (sending) removeShare() else transfer?.cancel()
        notice(tr("Transfer cancelled"))
    }
    fun cameraAllowed(granted: Boolean) {
        if (state.page != Page.Pair) return
        if (granted) open(Page.Scan)
        else notice(tr("Allow camera access to scan, or open a saved QR image."))
    }

    fun scanned(code: String?) {
        if (state.page != Page.Scan) return
        open(Page.Pair)
        if (code == null) notice(tr("Camera unavailable. Open a saved QR image instead."))
        else pair(code)
    }
}

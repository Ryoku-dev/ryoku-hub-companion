package dev.ryoku.hub

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.*
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*

private fun Peer.entry() = Computer(id,name)
private fun String.design() = Design.entries.firstOrNull { it.name.equals(this,true) } ?: Design.Material
private fun Status.view(previous: Desktop?): Desktop {
    val before = previous?.vitals?.history.orEmpty()
    val history = if (cpu < 0) before else (before + cpu).takeLast(32)
    val stats = if (preview) Vitals(cpu, history, memoryUsed, memoryTotal, diskUsed, diskTotal) else null
    val image = previous?.takeIf { preview && it.revision == wallpaper }?.wallpaper
    return Desktop(name, style.design(), dark, accent, files, clipboard, controls, volume,
        muted, battery, nowPlaying, artist, playing, inbox.map { Incoming(it.id,it.name,it.size) },
        hasPlayer, canLaunchTunes, route, stats, image, wallpaper)
}

class HubModel(app: Application) : AndroidViewModel(app), HubActions {
    private val prefs = app.getSharedPreferences("hub",0)
    private val client = LinkClient(app)
    private val clip = Clipboard(app,client)
    private var peers = emptyList<Peer>()
    private val peer get() = peers.firstOrNull { it.id == state.selected?.id }
    private var poll: Job? = null
    private var transfer: Job? = null
    private var foreground = false
    private var focused = false
    private var pending = emptyList<Uri>()
    private var pendingText: String? = null
    var state by mutableStateOf(HubState(
        design = prefs.getString("look",null).orEmpty().design(),
        follow = prefs.getBoolean("follow",true),dark = prefs.getBoolean("dark",true)
    ))
        private set

    init {
        viewModelScope.launch {
            try { peers = client.peers() } catch (e: LinkException) { notice(e.message) }
            val selected = peers.find { it.id == prefs.getString("selected",null) } ?: peers.firstOrNull()
            val initial = peers.isEmpty() && !prefs.getBoolean("started",false)
            state = state.copy(ready = true,page = if (initial) Page.Welcome else Page.Home,
                onboarding = initial,computers = peers.map { it.entry() })
            choose(selected)
        }
    }

    private fun notice(message: String?) { state = state.copy(notice = message) }
    override fun clearNotice() = notice(null)

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (error: LinkException) { notice(error.message) }
    }

    override fun open(page: Page) {
        if (page == Page.Home) prefs.edit().putBoolean("started",true).apply()
        state = state.copy(page = page,onboarding = state.onboarding && page < Page.Home, notice = null)
    }

    override fun back() {
        if (state.pairing) return
        open(when (state.page) {
            Page.Appearance -> if (state.onboarding) Page.Welcome else Page.Settings
            Page.Scan -> Page.Pair
            Page.Pair -> if (state.onboarding) Page.Welcome else Page.Home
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
        if (!visible) focus(false)
        refresh()
    }

    override fun refresh() {
        poll?.cancel()
        if (!foreground) return
        val p = peer ?: return
        poll = viewModelScope.launch {
            while (isActive) {
                try {
                    val data = client.status(p)
                    val screen = data.view(state.desktop)
                    state = state.copy(desktop = screen, offlineReason = null)
                    if (screen.wallpaper == null && data.preview && data.wallpaper.isNotEmpty()) {
                        try {
                            val image = client.wallpaper(p)
                            state = state.copy(desktop = screen.copy(wallpaper = image))
                        } catch (_: LinkException) { }
                    }
                    if (focused && state.syncing && data.clipboard && state.progress == null && state.share == null) {
                        try { clip.tick(p) } catch (_: LinkException) { clip.reset() }
                    } else if (!data.clipboard || state.share != null) clip.reset()
                } catch (e: LinkException) {
                    clip.reset()
                    state = state.copy(desktop = null,offlineReason = e.message)
                    if (e.code == 401) break
                }
                delay(if (state.desktop == null) 5000L else if (state.syncing || state.page == Page.Home) 1600L else 3000L)
            }
        }
    }

    private fun choose(p: Peer?) {
        clip.reset()
        prefs.edit().putString("selected",p?.id).apply()
        state = state.copy(selected = p?.entry(),desktop = null,offlineReason = null,
            recent = if (p?.id == state.selected?.id) state.recent else emptyList(),
            syncing = p != null && prefs.getBoolean("sync-${p.id}",false))
        refresh()
    }

    override fun select(id: String) {
        if (transfer?.isActive == true) return notice("Finish the transfer first.")
        choose(peers.find { it.id == id })
        open(Page.Home)
    }

    override fun forget(id: String) {
        if (transfer?.isActive == true) return notice("Finish the transfer first.")
        val current = peers.find { it.id == id } ?: return
        run {
            client.forget(current)
            peers = peers - current
            prefs.edit().remove("sync-$id").apply()
            state = state.copy(computers = peers.map { it.entry() })
            if (state.selected?.id == id) choose(peers.firstOrNull())
        }
    }

    fun decodeCode(uri: Uri) {
        run {
            val link = readCode(getApplication(),uri)
            if (state.page == Page.Pair) pair(link)
        }
    }

    override fun pair(uri: String) {
        if (state.pairing) return
        state = state.copy(pairing = true)
        run {
            try {
                val linked = client.pair(uri)
                peers = client.peers()
                state = state.copy(computers = peers.map { it.entry() })
                choose(linked)
                open(Page.Home)
                notice("Paired with ${linked.name}")
            } finally { state = state.copy(pairing = false) }
        }
    }

    override fun clipboard(send: Boolean) {
        val p = peer ?: return
        run {
            clip.transfer(p,send)
            notice(if (send) "Copied to ${p.name}" else "Copied to this phone")
        }
    }

    override fun sync(enable: Boolean) {
        val p = peer ?: return
        prefs.edit().putBoolean("sync-${p.id}",enable).apply()
        state = state.copy(syncing = enable)
        clip.reset()
        refresh()
    }

    override fun control(action: String,value: Int) {
        val p = peer ?: return
        run {
            client.control(p,action,value)
            if (action == "openTunes") notice("Opening Ryotunes on ${p.name}")
            if (p == peer) refresh()
        }
    }

    fun offer(files: List<Uri>, text: String?) {
        if (files.any { it.scheme != "content" }) return notice("Choose files from the system picker.")
        pending = files
        pendingText = text?.takeIf { files.isEmpty() && it.isNotBlank() }
        val description = when {
            files.isNotEmpty() -> if (files.size == 1) "1 shared file" else "${files.size} shared files"
            pendingText != null -> pendingText?.take(160)
            else -> return notice("No text or files to send.")
        }
        state = state.copy(share = description,shareText = pendingText != null)
        if (state.ready && state.selected == null && !state.onboarding) open(Page.Pair)
    }

    override fun confirmShare() {
        val p = peer ?: return
        val text = pendingText
        if (text != null) run {
            client.setClipboard(p,text)
            notice("Copied to ${p.name}")
        } else send(pending)
    }

    override fun dismissShare() {
        pending = emptyList()
        pendingText = null
        state = state.copy(share = null,shareText = false)
    }

    private fun transfer(block: suspend (Peer,(Long,Long) -> Unit) -> String) {
        val p = peer ?: return
        if (transfer?.isActive == true) return notice("A transfer is already running.")
        state = state.copy(progress = -1f)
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
                state = state.copy(progress = null)
                refresh()
            }
        }
    }

    private fun rememberFile(file: Exchange) {
        state = state.copy(recent = (listOf(file) + state.recent).take(12))
    }

    fun noViewer() = notice("Open this file from Downloads → Ryoku Hub.")

    fun send(files: List<Uri>) = transfer { p,progress ->
        var name = ""
        for (uri in files) {
            name = client.send(p,uri,progress)
            rememberFile(Exchange(name))
        }
        if (files.size == 1) "Sent $name to ${p.name}" else "Sent ${files.size} files to ${p.name}"
    }

    override fun receive(id: String) {
        val f = state.desktop?.inbox?.find { it.id == id } ?: return
        transfer { p,progress ->
            val uri = client.receive(p,RemoteFile(f.id,f.name,f.bytes),progress)
            rememberFile(Exchange(f.name,uri.toString()))
            state.desktop?.let { latest ->
                state = state.copy(desktop = latest.copy(inbox = latest.inbox.filterNot { it.id == id }))
            }
            "Saved ${f.name} to Downloads"
        }
    }

    override fun cancelTransfer() { transfer?.cancel(); notice("Transfer cancelled") }
    fun cameraAllowed(granted: Boolean) {
        if (state.page != Page.Pair && state.page != Page.Welcome) return
        if (!granted) open(Page.Pair)
        if (granted) open(Page.Scan)
        else notice("Allow camera access to scan, or open a saved QR image.")
    }

    fun scanned(code: String?) {
        if (state.page != Page.Scan) return
        open(Page.Pair)
        if (code == null) notice("Camera unavailable. Open a saved QR image instead.")
        else pair(code)
    }
}

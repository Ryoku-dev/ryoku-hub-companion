package dev.ryoku.hub.ui

import androidx.compose.ui.graphics.ImageBitmap

enum class Page { Welcome, Appearance, Pair, Scan, Home, Files, DesktopMusic, Remote, Kit, Settings, About, Network, Trackpad, Mirror, Desk, Viewer, Binder, Ryoni, RyoTunes }
enum class Design { Material, Lithic, Adwaita, Fluent }
data class CaptureRequest(val id: String, val folder: String)
data class PhotoPreview(val folder: String, val image: ImageBitmap)
enum class AutoCopy { Off, Starting, Active, Missing, Unavailable, PermissionRequired, Unsupported, Failed }

data class Computer(val id: String, val name: String)
data class Exchange(val name: String, val uri: String? = null, val downloadId: String? = null)
data class Song(val title: String, val artist: String, val positionMs: Long, val youtubeId: String = "")
data class LocalPlayback(val song: Song, val durationMs: Long, val playing: Boolean, val preparing: Boolean)
data class Incoming(val id: String, val name: String, val bytes: Long, val tune: Song? = null)
data class Vitals(
    val cpu: Int, val history: List<Int>,
    val memoryUsed: Long, val memoryTotal: Long,
    val diskUsed: Long, val diskTotal: Long
)

data class Desktop(
    val name: String, val style: Design, val dark: Boolean, val accent: String,
    val files: Boolean, val clipboard: Boolean, val controls: Boolean,
    val volume: Int, val muted: Boolean, val battery: Int, val track: String,
    val artist: String, val playing: Boolean, val inbox: List<Incoming>,
    val hasPlayer: Boolean, val canLaunchTunes: Boolean,
    val route: String, val vitals: Vitals?,
    val wallpaper: ImageBitmap?, val revision: String, val music: Boolean = false,
    val input: Boolean = false, val downloads: Boolean = false, val bots: Boolean = false,
    val updates: Boolean = false, val tailscale: Boolean = false,
    val screen: Boolean = false, val directTouch: Boolean = false, val binder: Boolean = false,
    val mirror: Boolean = false, val ryoni: Boolean = false, val reviews: Boolean = false,
    val sharing: ScreenPhase = ScreenPhase.Idle, val locked: Boolean = false
)

// How a computer looked when it last answered: what Follow desktop wears while that computer is quiet.
data class DeskLook(val style: Design, val accent: String, val dark: Boolean) {
    fun saved() = "${style.name}|$accent|$dark"
}

fun deskLook(saved: String?): DeskLook? {
    val parts = saved?.split('|')?.takeIf { it.size == 3 } ?: return null
    val style = Design.entries.firstOrNull { it.name == parts[0] } ?: return null
    return DeskLook(style, parts[1], parts[2] == "true")
}

data class PhoneOptions(val clipboard: Boolean = true, val alerts: Boolean = true)

data class HubState(
    val ready: Boolean = false,
    val page: Page = Page.Welcome,
    val onboarding: Boolean = true,
    val computers: List<Computer> = emptyList(),
    val selected: Computer? = null,
    val desktop: Desktop? = null,
    val kept: DeskLook? = null,
    val offlineReason: String? = null,
    // The computer no longer knows this phone, so only a new code brings it back.
    val removed: Boolean = false,
    // Messages and tasks still to go to the chosen computer.
    val owed: Int = 0,
    val design: Design = Design.Material,
    val follow: Boolean = true,
    val dark: Boolean = true,
    val syncing: Boolean = false,
    val connected: Boolean = false,
    val connectionDetail: String? = null,
    val autoCopy: AutoCopy = AutoCopy.Off,
    val capture: CaptureRequest? = null,
    val photo: PhotoPreview? = null,
    val markup: MarkupDocument? = null,
    val cover: ImageBitmap? = null,
    val copiedToDesktop: Boolean? = null,
    val kit: KitState = KitState(),
    val pad: PadState = PadState(),
    val release: Release = Release(),
    val sharp: Boolean = false,
    val switching: Boolean = false,
    val music: MusicState = MusicState(),
    val desktopControl: Boolean = false,
    val playback: LocalPlayback? = null,
    val pairing: Boolean = false,
    val phoneOptions: PhoneOptions = PhoneOptions(),
    val share: String? = null,
    val shareText: Boolean = false,
    val sharedMusic: String? = null,
    val outgoing: List<Outgoing> = emptyList(),
    // Shares the phone still owes a computer. shareKept says the card's own is among them, and shareLine
    // is the sentence the card says about that.
    val waiting: List<KeptShare> = emptyList(),
    val shareKept: Boolean = false,
    val shareLine: String? = null,
    val recent: List<Exchange> = emptyList(),
    val transferLabel: String? = null,
    val progress: Float? = null,
    val notice: String? = null
) {
    val synced get() = if (!follow) null else desktop?.let { DeskLook(it.style, it.accent, it.dark) } ?: kept
    val look get() = synced?.style ?: design
    val night get() = page == Page.Welcome || (synced?.dark ?: dark)
}

interface Actions : HubActions {
    val desk: DeskActions
    val tunes: RyoSession
    fun openSharedMusic()
    fun connection(enable: Boolean)
    fun enhanced(enable: Boolean)
    fun openShizuku()
    @androidx.compose.runtime.Composable
    fun Ryoni()
    @androidx.compose.runtime.Composable
    fun PhoneMirror(desktop: Desktop, compact: Boolean = false)
    @androidx.compose.runtime.Composable
    fun Binder(back: () -> Unit)
    @androidx.compose.runtime.Composable
    fun Video(quality: String, modifier: androidx.compose.ui.Modifier, size: (Int, Int) -> Unit,
              frame: () -> Unit, error: (String) -> Unit)
    fun clock(): String
    fun openTailscale()
    fun installUpdate()
    fun animationSettings()
    fun wirelessSettings()
    fun takePhoto()
    fun scan()
    fun chooseCode()
    fun pickFiles()
    fun openFile(uri: String)
}

interface HubActions {
    fun quality(sharp: Boolean)
    fun open(page: Page)
    fun controlDesktop()
    fun back()
    fun say(message: String) {}
    fun phoneOptions(options: PhoneOptions)
    fun pair(uri: String)
    fun select(id: String)
    fun forget(id: String)
    fun refresh()
    fun appearance(design: Design, dark: Boolean, follow: Boolean)
    fun clipboard(send: Boolean)
    fun sync(enable: Boolean)
    fun declinePhoto()
    fun discardPhoto()
    fun sendPhoto()
    fun markup(file: Exchange)
    fun discardMarkup()
    fun sendMarkup()
    fun kit(event: KitEvent)
    fun pad(event: PadEvent)
    fun downloadLink()
    fun saveDownload(id: String, install: Boolean = false)
    fun tryNetwork(tailscale: Boolean)
    fun updateSource(github: Boolean)
    fun checkUpdate()
    fun music(event: MusicEvent)
    fun playHere(id: String)
    fun toggleSong()
    fun seekSong(positionMs: Long)
    fun stopSong()
    fun confirmShare()
    fun dismissShare()
    fun removeShare()
    fun shareTo(id: String)
    fun sendKept(id: String)
    fun removeKept(id: String)
    fun cancelTransfer()
    fun receive(id: String)
    fun receiveAll()
    fun clearTransfers()
    fun control(action: String, value: Int = 0)
    fun clearNotice()
}

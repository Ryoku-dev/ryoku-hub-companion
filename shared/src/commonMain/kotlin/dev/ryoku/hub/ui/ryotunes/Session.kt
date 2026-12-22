package dev.ryoku.hub.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

enum class RyoSource { Audius, Radio }
class RyoSheets {
    internal val credits = mutableStateMapOf<String,RyoTrack>()
    internal var index by mutableStateOf(RyoIndex(RyoLibrary()))
    var expanded by mutableStateOf(false)
    internal var importing by mutableStateOf(false)
    internal var downloads by mutableStateOf<DownloadRequest?>(null)
    internal var destination by mutableStateOf<MusicDestination?>(null)
    var sharedLink by mutableStateOf<String?>(null)
    internal var connecting by mutableStateOf(false)
    fun reset() {
        expanded = false
        sharedLink = null
        importing = false
        downloads = null
        destination = null
        connecting = false
        currentMenu = false
        menu = null
        playlist = null
        editing = null
        naming = false
        adding = null
        message = null
    }
    internal var currentMenu by mutableStateOf(false)
    internal var menu by mutableStateOf<RyoTrack?>(null)
    internal var playlist by mutableStateOf<RyoPlaylist?>(null)
    internal var editing by mutableStateOf<RyoPlaylist?>(null)
    internal var naming by mutableStateOf(false)
    internal var adding by mutableStateOf<List<RyoTrack>?>(null)
    var message by mutableStateOf<String?>(null)
}

interface RyoSession : RyoActions {
    val desktopLibrary: DesktopLibrary
    val sheets: RyoSheets
    val access: Boolean
    val library: StateFlow<RyoLibrary>
    val playback: StateFlow<RyoPlayback>
    val levels: StateFlow<FloatArray>
    fun loadLibrary()
    fun refresh()
    fun allowMusic()
    fun pickMusic()
    fun pickFolder()
    fun pickPlaylist()
    fun forgetFolder(uri: String)
    fun exportPlaylist(tracks: List<RyoTrack>)
    fun excludeFolder(path: String?)
    fun chooseOutput()
    fun share(track: RyoTrack)
    fun shareList(name: String, tracks: List<RyoTrack>)
    fun sendToDesktop(track: RyoTrack)
    override fun connectDevices() { sheets.connecting = true }
    fun download(track: RyoTrack)
    fun downloadAll(tracks: List<RyoTrack>)
    fun cancelDownload(track: RyoTrack)
    fun removeDownload(track: RyoTrack)
    suspend fun findAlbums(): Int
    fun create(name: String, tracks: List<RyoTrack>)
    fun rename(id: String, name: String)
    fun delete(id: String)
    fun add(id: String, tracks: List<RyoTrack>)
    fun remove(id: String, trackId: String)
    fun dismissError()
    val youtubeAccount: YouTubeAccount
    fun cachedYouTube(section: YouTubeSection, value: String): YouTubePage?
    suspend fun youtube(section: YouTubeSection, value: String = ""): YouTubePage
    fun playlistId(url: String): String?
    suspend fun youtubeCollection(id: String): List<RyoTrack>
    @Composable fun Video(player: RyoPlayback, modifier: Modifier, onClose: () -> Unit)
    fun openYouTube(track: RyoTrack)
    suspend fun browse(source: RyoSource, query: String, genre: String? = null): List<RyoTrack>
    override fun showPlayer() { sheets.expanded = true }
    override fun closePlayer() { sheets.expanded = false }
    override fun options(track: RyoTrack, nowPlaying: Boolean) {
        sheets.currentMenu = nowPlaying
        sheets.playlist = null
        sheets.menu = track
    }
}

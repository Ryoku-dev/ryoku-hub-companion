package dev.ryoku.hub.ui

import androidx.compose.ui.graphics.ImageBitmap

data class RyoTrack(
    val id: String, val uri: String, val title: String, val artist: String = "",
    val album: String = "", val albumId: String = "", val art: String = "",
    val durationMs: Long = 0, val added: Long = 0, val trackNumber: Int = 0,
    val genre: String = "", val folder: String = "", val year: Int = 0,
    val radio: Boolean = false, val original: String = "", val link: String = "",
    val artistId: String = "", val video: Boolean = false, val videoId: String = "",
    val artRevision: Long = 0
) {
    val downloaded get() = (youtubeId != null || id.startsWith("audius:") || desktopCopyId != null) && uri.startsWith("content://")
    val online get() = radio || isDesktopPreview || (id.startsWith("youtube:") || id.startsWith("audius:")) && !downloaded
}

data class RyoPlaylist(val id: String, val name: String, val tracks: List<String>)

data class RyoFolder(val name: String, val uri: String)

data class RyoLibrary(
    val tracks: List<RyoTrack> = emptyList(),
    val likes: Set<String> = emptySet(),
    val playlists: List<RyoPlaylist> = emptyList(),
    val recent: List<String> = emptyList(),
    val plays: Map<String,Int> = emptyMap(),
    val downloading: Map<String,Int> = emptyMap(),
    val pending: List<RyoTrack> = emptyList(),
    // Songs that could not be saved, with why. They stay listed until tried again or taken off.
    val failed: Map<String,String> = emptyMap(),
    val folders: List<RyoFolder> = emptyList(),
    val loading: Boolean = false, val error: String? = null
)

data class RyoLine(val text: String, val timeMs: Long? = null)
enum class RyoRepeat { Off, All, One }

data class RyoPlayback(
    val queue: List<RyoTrack> = emptyList(), val index: Int = 0,
    val playing: Boolean = false, val loading: Boolean = false,
    val positionMs: Long = 0, val durationMs: Long = 0,
    val repeat: RyoRepeat = RyoRepeat.Off, val shuffle: Boolean = false,
    val speed: Float = 1f, val sleepMinutes: Int = 0,
    val error: String? = null, val radioCount: Int = 0
) {
    val current get() = queue.getOrNull(index)
    val radioStart get() = (queue.size - radioCount).coerceIn((index + 1).coerceIn(0, queue.size), queue.size)
}

interface RyoControls {
    fun play(tracks: List<RyoTrack>, index: Int = 0, shuffle: Boolean = false)
    fun toggle()
    fun next()
    fun previous()
    fun seek(positionMs: Long)
    fun jump(index: Int)
    fun enqueue(tracks: List<RyoTrack>, next: Boolean = false)
    fun remove(index: Int)
    fun move(from: Int, to: Int)
    fun promote(index: Int)
    fun shuffle()
    fun repeat()
    fun speed(value: Float)
    fun sleep(minutes: Int)
    fun stop()
    fun clearError()
}

interface RyoActions : RyoControls {
    suspend fun artwork(track: RyoTrack, size: Int): ImageBitmap?
    suspend fun lyrics(track: RyoTrack): List<RyoLine>
    fun like(track: RyoTrack)
    fun options(track: RyoTrack, nowPlaying: Boolean = false)
    fun connectDevices()
    fun showPlayer()
    fun closePlayer()
}

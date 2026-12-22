package dev.ryoku.hub.ui

import androidx.compose.ui.graphics.ImageBitmap

enum class Shelf { Liked, Downloads, Playlists }

data class MusicItem(
    val id: String, val title: String, val artist: String, val art: String,
    val durationMs: Long, val playlist: Boolean, val count: Int
)

data class NowPlaying(
    val id: String, val title: String, val artist: String, val art: String, val playing: Boolean,
    val positionMs: Long, val durationMs: Long, val volume: Int? = null
) {
    fun matches(item: MusicItem) = !item.playlist && if (id.isNotEmpty()) id == item.id
        else title == item.title && artist == item.artist
}

internal fun List<MusicItem>.indexOfNow(now: NowPlaying?) =
    if (now == null) -1 else indexOfFirst(now::matches)

interface MusicMedia {
    suspend fun artwork(id: String): ImageBitmap?
    suspend fun levels(): FloatArray
}

data class MusicState(
    val media: MusicMedia? = null,
    val shelf: Shelf = Shelf.Liked,
    val playlist: MusicItem? = null,
    val items: List<MusicItem> = emptyList(),
    val more: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val now: NowPlaying? = null,
    val playerError: String? = null,
    val pending: MusicEvent? = null,
    val controlError: String? = null
)

internal fun MusicState.shouldLoadMoreForFollow(follow: Boolean, current: Int) =
    follow && current < 0 && now != null && more && !loading && error == null

sealed interface MusicEvent {
    data class Browse(val shelf: Shelf) : MusicEvent
    data class Choose(val item: MusicItem) : MusicEvent
    data class Volume(val percent: Int) : MusicEvent
    data class Seek(val positionMs: Long) : MusicEvent
    data object Previous : MusicEvent
    data object Toggle : MusicEvent
    data object Next : MusicEvent
    data object Back : MusicEvent
    data object Refresh : MusicEvent
    data object More : MusicEvent
    data object DismissError : MusicEvent
}

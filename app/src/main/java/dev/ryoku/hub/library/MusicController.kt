package dev.ryoku.hub.library

import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*

internal class MusicController(
    private val scope: CoroutineScope,
    private val client: LinkClient,
    private val emit: (MusicState) -> Unit
) {
    private var state = MusicState()
        set(value) {
            field = value
            emit(value)
        }
    private var owner: Peer? = null
    private var player: Job? = null
    private var library: Job? = null
    private var control: Job? = null

    private var limited = false

    fun update(peer: Peer?, active: Boolean, enabled: Boolean, locked: Boolean) {
        val listen = peer != null && active && enabled
        if (limited == locked && owner == peer && listen == (state.media != null) && (enabled || state.playlist == null)) return
        player?.cancel()
        library?.cancel()
        control?.cancel()
        (state.media as? DesktopMedia)?.close()
        val previous = if (peer == owner && enabled && limited == locked) state else MusicState()
        limited = locked
        owner = peer
        state = MusicState(shelf = previous.shelf, playlist = previous.playlist)
        if (!listen) return
        state = state.copy(media = DesktopMedia(client, peer))
        load(peer)
        watch(peer)
    }

    fun dispatch(event: MusicEvent) {
        val peer = owner ?: return
        if (state.media == null) return
        when (event) {
            is MusicEvent.Browse -> if (!limited || event.shelf != Shelf.Downloads) load(peer, event.shelf, null)
            is MusicEvent.Choose -> if (event.item.playlist) load(peer, Shelf.Playlists, event.item)
                else send(peer, event)
            MusicEvent.Back -> load(peer, Shelf.Playlists, null)
            MusicEvent.Refresh -> {
                load(peer)
                watch(peer)
            }
            MusicEvent.More -> if (!state.loading && state.more) load(peer, append = true)
            MusicEvent.DismissError -> state = state.copy(controlError = null)
            else -> send(peer, event)
        }
    }

    private fun load(
        peer: Peer, shelf: Shelf = state.shelf, playlist: MusicItem? = state.playlist, append: Boolean = false
    ) {
        library?.cancel()
        val retained = if (append) state.items else emptyList()
        state = state.copy(shelf = shelf, playlist = playlist, items = retained, loading = true,
            error = null, more = append)
        library = scope.launch {
            try {
                val (items, more) = client.onDesktop(peer) {
                    val response = json(musicPath(shelf, playlist?.id, retained.size))
                    response.library() to response.optBoolean("more")
                }
                ensureActive()
                if (owner != peer) return@launch
                state = state.copy(items = retained + items, loading = false, more = more && items.isNotEmpty())
            } catch (error: LinkException) {
                ensureActive()
                if (owner != peer) return@launch
                state = state.copy(loading = false, error = error.message, more = append && error.code != 409)
            }
        }
    }

    private fun watch(peer: Peer) {
        player?.cancel()
        player = scope.launch {
            while (isActive) {
                try {
                    val current = client.onDesktop(peer) { json("music/now").nowPlaying() }
                    ensureActive()
                    if (owner != peer) return@launch
                    val recovered = state.playerError != null && state.error != null && state.items.isEmpty()
                    if (current != state.now || state.playerError != null)
                        state = state.copy(now = current, playerError = null)
                    if (recovered) load(peer)
                } catch (error: LinkException) {
                    ensureActive()
                    if (owner != peer) return@launch
                    if (error.message != state.playerError) state = state.copy(now = null, playerError = error.message)
                }
                delay(if (state.now?.playing == true) 1000L else 2500L)
            }
        }
    }

    private fun send(peer: Peer, event: MusicEvent) {
        if (state.pending != null) return
        state = state.copy(pending = event, controlError = null)
        control = scope.launch {
            try {
                client.onDesktop(peer) { playback(event) }
                ensureActive()
                if (owner != peer) return@launch
                val updated = when (event) {
                    is MusicEvent.Seek -> state.now?.copy(positionMs = event.positionMs)
                    is MusicEvent.Volume -> state.now?.copy(volume = event.percent)
                    else -> state.now
                }
                state = state.copy(pending = null, now = updated)
                watch(peer)
            } catch (error: LinkException) {
                ensureActive()
                if (owner != peer) return@launch
                state = state.copy(pending = null, controlError = error.message)
            }
        }
    }
}

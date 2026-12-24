package dev.ryoku.hub.ryotunes.playback

import dev.ryoku.hub.tr
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import dev.ryoku.hub.ui.RyoControls
import dev.ryoku.hub.ui.RyoPlayback
import dev.ryoku.hub.ui.RyoTrack
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class RyoPlayer(
    context: Context,
    private val scope: CoroutineScope,
    private val played: (RyoTrack) -> Unit
) : RyoControls, ServiceConnection {
    private val app = context.applicationContext
    private var bound = false
    private val service = MutableStateFlow<RyoPlaybackService?>(null)
    val boundService = service.asStateFlow()
    private val snapshot = MutableStateFlow(RyoPlayback())
    private var observing: Job? = null
    val state = snapshot.asStateFlow()
    @OptIn(ExperimentalCoroutinesApi::class)
    val levels = service.transformLatest<RyoPlaybackService?, FloatArray> { player ->
        if (player != null) emitAll(player.levels)
    }.stateIn(scope, SharingStarted.WhileSubscribed(), FloatArray(0))

    fun connect() {
        if (bound) return
        val intent = Intent(app, RyoPlaybackService::class.java).setAction(RyoPlaybackService.LOCAL)
        bound = runCatching { app.bindService(intent, this, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) snapshot.update { it.copy(error = tr("Couldn’t open the music player.")) }
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        val player = (binder as RyoPlaybackService.Local).player
        player.played = played
        observing?.cancel()
        observing = scope.launch { player.state.collect { snapshot.value = it } }
        service.value = player
    }

    override fun onServiceDisconnected(name: ComponentName) {
        observing?.cancel()
        service.value = null
        snapshot.update { it.copy(playing = false, loading = false, error = tr("Music playback stopped unexpectedly.")) }
    }

    fun release() {
        observing?.cancel()
        service.value = null
        if (bound) app.unbindService(this)
        bound = false
    }

    private fun send(command: RyoPlaybackService.() -> Unit) {
        connect()
        if (bound) scope.launch(Dispatchers.Main.immediate) {
            val player = service.filterNotNull().first()
            player.restored.join()
            try {
                player.command()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: RuntimeException) {
                player.state.update { it.copy(error = tr("Couldn’t start playback. Try another song.")) }
            }
        }
    }

    suspend fun acceptDesktop(track: RyoTrack, position: Long, pauseDesktop: suspend () -> Long) {
        connect()
        val player = withTimeoutOrNull(5000) { service.filterNotNull().first() }
            ?: throw dev.ryoku.hub.link.LinkException(tr("Open RyoTunes on your phone and retry."))
        player.restored.join()
        player.acceptDesktop(track,position,pauseDesktop)
    }

    override fun play(tracks: List<RyoTrack>, index: Int, shuffle: Boolean) = send { play(tracks, index, shuffle) }
    override fun toggle() = send { toggle() }
    override fun next() = send { next() }
    override fun previous() = send { previous() }
    override fun seek(positionMs: Long) = send { seek(positionMs) }
    override fun jump(index: Int) = send { jump(index) }
    override fun enqueue(tracks: List<RyoTrack>, next: Boolean) = send { enqueue(tracks, next) }
    override fun remove(index: Int) = send { remove(index) }
    override fun move(from: Int, to: Int) = send { move(from, to) }
    override fun promote(index: Int) = send { promote(index) }
    override fun shuffle() = send { shuffle() }
    override fun repeat() = send { repeat() }
    override fun speed(value: Float) = send { speed(value) }
    override fun sleep(minutes: Int) = send { sleep(minutes) }
    override fun stop() = send { stop() }
    override fun clearError() = send { clearError() }
}

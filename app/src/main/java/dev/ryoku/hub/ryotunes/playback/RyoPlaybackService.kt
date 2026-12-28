package dev.ryoku.hub.ryotunes.playback

import dev.ryoku.hub.tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import dev.ryoku.hub.ryotunes.youtube.SongDataSource
import dev.ryoku.hub.ryotunes.youtube.SongUnavailable
import dev.ryoku.hub.ryotunes.youtube.YouTubeMusic
import dev.ryoku.hub.ryotunes.youtube.videoSource
import androidx.media3.exoplayer.source.MediaSource
import dev.ryoku.hub.ui.youtubeId
import dev.ryoku.hub.ui.isDesktopPreview
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import dev.ryoku.hub.MainActivity
import dev.ryoku.hub.R
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.music.TunePlayer
import dev.ryoku.hub.ryotunes.HubApp
import dev.ryoku.hub.ryotunes.widget.RyoWidget
import dev.ryoku.hub.ryotunes.widget.WidgetAction
import dev.ryoku.hub.ryotunes.widget.widgetState
import dev.ryoku.hub.ui.RyoControls
import dev.ryoku.hub.ui.RyoPlayback
import dev.ryoku.hub.ui.RyoRepeat
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.YouTubeSection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException

@OptIn(UnstableApi::class)
internal class RyoPlaybackService : MediaSessionService(), RyoControls, Player.Listener {
    companion object {
        const val LOCAL = "dev.ryoku.hub.ryotunes.LOCAL"
    }

    inner class Local : Binder() {
        val player get() = this@RyoPlaybackService
    }

    val state = MutableStateFlow(RyoPlayback())
    val levels = MutableStateFlow(FloatArray(0))
    var played: (RyoTrack) -> Unit = {}
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store by lazy { ResumeStore(applicationContext) }
    private var session: MediaSession? = null
    private var engine: ExoPlayer? = null
    private var queue = PlayQueue()
    private var clock: Job? = null
    private var sleepTimer: Job? = null
    private var recommendations: Job? = null
    private var countPlay = false
    val restored = scope.launch(start = CoroutineStart.LAZY) {
        val (list, snapshot) = store.restore()
        queue = list
        state.value = snapshot
        scope.launch { state.collect { RyoWidget.playback(applicationContext, it) } }
    }

    private val local by lazy { ProgressiveMediaSource.Factory { ContentDataSource(this) } }
    private val remote by lazy {
        // Keep every nested HLS request on HTTPS, including keys and segments.
        DefaultMediaSourceFactory(ResolvingDataSource.Factory(DefaultHttpDataSource.Factory()) { request ->
            if (!request.uri.scheme.equals("https", true)) throw IOException("Insecure stream")
            request
        })
    }

    private val youtube by lazy { ProgressiveMediaSource.Factory { SongDataSource() } }

    private val previews by lazy { ProgressiveMediaSource.Factory { DesktopAudio(this) } }

    private fun RyoTrack.source() = when {
        isDesktopPreview -> previews.createMediaSource(item())
        youtubeId != null && !downloaded -> youtube.createMediaSource(item())
        online -> remote.createMediaSource(item())
        else -> local.createMediaSource(item())
    }

    private fun showWidgetStartup() {
        val channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
        val name = getString(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_NAME_RESOURCE_ID)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, name, NotificationManager.IMPORTANCE_LOW))
        val notice = Notification.Builder(this, channel)
            .setContentTitle(getString(R.string.ryotunes))
            .setSmallIcon(R.drawable.ryo_widget_meter)
            .setOnlyAlertOnce(true)
            .build()
        startForeground(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, notice)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        val action = WidgetAction.entries.firstOrNull { it.action == intent?.action } ?: return result
        // Android requires foreground promotion even when the saved queue has disappeared.
        val starting = !isPlaybackOngoing
        if (starting) showWidgetStartup()
        scope.launch {
            try {
                restored.join()
                if (!state.value.widgetState().accepts(action)) return@launch
                played = (application as HubApp).collection::played
                when (action) {
                    WidgetAction.Play -> start(player())
                    WidgetAction.Pause -> engine?.pause()
                    WidgetAction.Previous -> previous()
                    WidgetAction.Next -> next()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                state.update { it.copy(error = tr("Couldn’t start playback. Try another song.")) }
            } finally {
                if (starting && !isPlaybackOngoing && engine?.playWhenReady != true) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelfResult(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? {
        val binder = super.onBind(intent)
        if (intent?.action != LOCAL) return binder
        restored.start()
        return Local()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    private fun player(restore: Boolean = true): ExoPlayer {
        engine?.let { return it }
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val player = ExoPlayer.Builder(this, Waveform(levels).renderers(this))
            .setLoadControl(DefaultLoadControl.Builder()
                .setBufferDurationsMsForStreaming(15_000,50_000,800,1500)
                .setBackBuffer(30_000,false)
                .build())
            .setAudioAttributes(attributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val activity = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction("dev.ryoku.hub.RYOTUNES"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        session = MediaSession.Builder(this, player).setSessionActivity(activity)
            .setCallback(TransportControls).build().also(::addSession)
        engine = player
        player.repeatMode = state.value.repeat.toMode()
        player.pauseAtEndOfMediaItems = state.value.sleepMinutes == -1
        player.addListener(this)
        if (restore && queue.tracks.isNotEmpty()) load(player, state.value.index, state.value.positionMs)
        return player
    }

    private fun load(player: ExoPlayer, index: Int, positionMs: Long) {
        player.setMediaSources(queue.tracks.map { it.source() }, queue.source(index), positionMs)
        applyOrder(player)
    }

    private class VideoRequest {
        val failed = CompletableDeferred<Unit>()
    }

    suspend fun watch(song: RyoTrack, id: String, display: (Player) -> Unit) {
        val request = VideoRequest()
        val source = videoSource(id, song.item().buildUpon().setTag(request).build())
        if (state.value.current?.id != song.id) return
        val player = player()
        try {
            switchSource(player, player.currentMediaItemIndex, source)
            display(player)
            request.failed.await()
            yield()
            throw SongUnavailable()
        } finally {
            if (player === engine) {
                val index = (0 until player.mediaItemCount).firstOrNull {
                    player.getMediaItemAt(it).localConfiguration?.tag === request
                }
                if (index != null) switchSource(player, index, queue.tracks[index].source())
            }
        }
    }

    private fun switchSource(player: ExoPlayer, index: Int, source: MediaSource) {
        val pendingPlay = countPlay
        if (player.currentMediaItemIndex == index) {
            val position = player.currentPosition.coerceAtLeast(0)
            player.setMediaSources(queue.tracks.mapIndexed { i, track ->
                if (i == index) source else track.source()
            }, index, position)
            player.prepare()
        } else {
            // The listener already advanced. Leave the new track and its buffer alone.
            player.removeMediaItem(index)
            player.addMediaSource(index, source)
        }
        countPlay = pendingPlay
        applyOrder(player)
    }

    private fun applyOrder(player: ExoPlayer) {
        queue.order?.let { player.setShuffleOrder(DefaultShuffleOrder(it.toIntArray(), System.nanoTime())) }
        player.shuffleModeEnabled = queue.order != null
        publish(player)
    }

    private fun start(player: ExoPlayer) {
        TunePlayer.stop(this)
        clearError()
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    private fun validate(tracks: List<RyoTrack>): Boolean {
        if (tracks.isEmpty()) return false
        if (tracks.all { it.playable() }) return true
        state.update { it.copy(error = tr("Choose audio on this phone or a secure stream.")) }
        return false
    }

    private fun cancelRadio() {
        recommendations?.cancel()
        recommendations = null
    }

    private fun requestRadio(player: ExoPlayer) {
        val seed = queue.radioSeed(state.value.repeat) ?: return
        recommendations = scope.launch {
            val songs = try {
                YouTubeMusic().load(YouTubeSection.Radio, seed).songs
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@launch
            }
            ensureActive()
            if (engine !== player || player.currentMediaItemIndex != 0 ||
                player.repeatMode != Player.REPEAT_MODE_OFF || player.playbackState == Player.STATE_ENDED) return@launch
            val updated = queue.withRadio(seed, songs)
            if (updated === queue) return@launch
            queue = updated
            player.addMediaSources(updated.tracks.takeLast(updated.radioCount).map { it.source() })
            publish(player)
        }
    }

    suspend fun acceptDesktop(track: RyoTrack, position: Long, pauseDesktop: suspend () -> Long) {
        if (!track.playable()) throw LinkException(tr("Choose another song on your desktop."))
        cancelRadio()
        val player = player(restore = false)
        val requested = PlayQueue(listOf(track))
        val ready = CompletableDeferred<Boolean>()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) ready.complete(true)
            }
            override fun onPlayerError(error: PlaybackException) { ready.complete(false) }
        }
        player.pause()
        clearError()
        queue = requested
        load(player,0,position)
        player.addListener(listener)
        try {
            player.prepare()
            if (withTimeoutOrNull(20_000) { ready.await() } != true || queue !== requested || player !== engine)
                throw LinkException(tr("Couldn’t load this song. Playback stayed on your computer."))
            val at = pauseDesktop()
            if (queue !== requested || player !== engine) throw LinkException(tr("Playback changed on this phone."))
            player.seekTo(at.coerceAtLeast(0))
            start(player)
        } finally {
            if (player === engine) player.removeListener(listener)
        }
    }

    override fun play(tracks: List<RyoTrack>, index: Int, shuffle: Boolean) {
        if (!validate(tracks) || index !in tracks.indices) return
        cancelRadio()
        val player = player(restore = false)
        if (!shuffle && queue.order == null && queue.radioCount == 0 &&
            player.mediaItemCount == tracks.size && queue.tracks == tracks) {
            player.seekToDefaultPosition(index)
        } else {
            val list = PlayQueue(tracks.toList())
            queue = if (shuffle) list.shuffled() else list
            load(player, if (shuffle) 0 else index, 0)
        }
        start(player)
        requestRadio(player)
    }

    override fun toggle() {
        if (state.value.current == null) return
        val player = player()
        if (player.playWhenReady && player.playbackState in Player.STATE_BUFFERING..Player.STATE_READY) {
            player.pause()
        } else start(player)
    }

    override fun next() {
        if (state.value.current == null) return
        val player = player()
        if (!player.hasNextMediaItem()) return
        player.seekToNextMediaItem()
        start(player)
    }

    override fun previous() {
        if (state.value.current == null) return
        val player = player()
        if (player.hasPreviousMediaItem() && (state.value.current?.radio == true || player.currentPosition <= 3000))
            player.seekToPreviousMediaItem()
        else player.seekToDefaultPosition()
        start(player)
    }

    override fun seek(positionMs: Long) {
        val current = state.value
        if (current.current?.radio != false || current.durationMs <= 0) return
        player().seekTo(positionMs.coerceIn(0, current.durationMs))
    }

    override fun jump(index: Int) {
        if (index !in queue.visible.indices) return
        val player = player()
        player.seekToDefaultPosition(queue.source(index))
        start(player)
    }

    override fun enqueue(tracks: List<RyoTrack>, next: Boolean) {
        if (!validate(tracks)) return
        val player = player()
        for (index in queue.radioMatches(tracks)) {
            queue = queue.remove(index)
            player.removeMediaItem(index)
        }
        val at = if (next && queue.tracks.isNotEmpty()) state.value.index + 1 else queue.radioStart
        val source = if (queue.order == null) at else queue.tracks.size
        queue = queue.add(at, tracks)
        player.addMediaSources(source, tracks.map { it.source() })
        applyOrder(player)
    }

    override fun remove(index: Int) {
        if (index !in queue.visible.indices) return
        if (index == 0) cancelRadio()
        if (queue.tracks.size == 1) {
            stop()
            queue = PlayQueue()
            state.update { RyoPlayback(repeat = it.repeat, speed = it.speed) }
            store.save(queue, state.value)
            return
        }
        val player = player()
        val removed = queue.source(index)
        queue = queue.remove(index)
        player.removeMediaItem(removed)
        applyOrder(player)
    }

    override fun move(from: Int, to: Int) = move(from, to, promote = false)

    override fun promote(index: Int) {
        if (index in queue.radioStart until queue.visible.size && index > state.value.index)
            move(index, queue.radioStart, promote = true)
    }

    private fun move(from: Int, to: Int, promote: Boolean) {
        val updated = queue.move(from, to, promote)
        if (updated === queue) return
        if (from == 0 || to == 0) cancelRadio()
        val player = player()
        queue = updated
        if (queue.order == null && from != to) player.moveMediaItem(from, to)
        applyOrder(player)
    }

    override fun shuffle() {
        if (queue.tracks.isEmpty()) return
        cancelRadio()
        val player = player()
        queue = if (queue.order == null) queue.shuffled(player.currentMediaItemIndex) else PlayQueue(queue.tracks)
        applyOrder(player)
    }

    override fun repeat() {
        val repeat = when (state.value.repeat) {
            RyoRepeat.Off -> RyoRepeat.All
            RyoRepeat.All -> RyoRepeat.One
            RyoRepeat.One -> RyoRepeat.Off
        }
        player().repeatMode = repeat.toMode()
    }

    override fun speed(value: Float) {
        if (!value.isFinite() || state.value.current?.radio != false) return
        val speed = value.coerceIn(0.5f, 2f)
        state.update { it.copy(speed = speed) }
        engine?.setPlaybackSpeed(speed)
        store.save(queue, state.value)
    }

    override fun sleep(minutes: Int) {
        sleepTimer?.cancel()
        val timer = if (minutes == -1 && state.value.current?.radio == true) 0 else minutes.coerceAtLeast(-1)
        engine?.pauseAtEndOfMediaItems = timer == -1
        state.update { it.copy(sleepMinutes = timer) }
        if (timer <= 0) return
        val deadline = SystemClock.elapsedRealtime() + timer * 60_000L
        sleepTimer = scope.launch {
            while (true) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) break
                state.update { it.copy(sleepMinutes = ((remaining + 59_999L) / 60_000).toInt()) }
                delay(minOf(remaining, 60_000L))
            }
            engine?.pause()
            state.update { it.copy(sleepMinutes = 0) }
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) sleep(0)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        countPlay = mediaItem != null
        val player = engine ?: return
        if (player.currentMediaItemIndex != 0) cancelRadio()
        val live = queue.tracks.getOrNull(player.currentMediaItemIndex)?.radio == true
        if (live && state.value.sleepMinutes == -1) sleep(0)
        player.setPlaybackSpeed(if (live) 1f else state.value.speed)
        clearError()
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        if (repeatMode != Player.REPEAT_MODE_OFF) cancelRadio()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) cancelRadio()
    }

    override fun onPlayerError(error: PlaybackException) {
        val video = engine?.currentMediaItem?.localConfiguration?.tag as? VideoRequest
        if (video != null) {
            video.failed.complete(Unit)
            return
        }
        cancelRadio()
        val unavailable = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<SongUnavailable>().firstOrNull()
        val message = playFault(unavailable,error.errorCode,state.value.current?.online == true)
        state.update { it.copy(error = message) }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (player !== engine) return
        publish(player)
        if (player.isPlaying && countPlay) {
            countPlay = false
            state.value.current?.let(played)
        }
        if (player.isPlaying && clock?.isActive != true) {
            clock = scope.launch {
                var saved = SystemClock.elapsedRealtime()
                while (isActive) {
                    delay(300)
                    state.update { it.copy(positionMs = player.currentPosition.coerceAtLeast(0)) }
                    val now = SystemClock.elapsedRealtime()
                    if (now - saved >= 10_000) {
                        store.save(queue, state.value)
                        saved = now
                    }
                }
            }
        } else if (!player.isPlaying) {
            clock?.cancel()
            if (levels.value.isNotEmpty()) levels.value = FloatArray(0)
        }
    }

    private fun publish(player: Player) {
        if (player.mediaItemCount != queue.tracks.size) return
        val index = queue.index(player.currentMediaItemIndex)
        queue = queue.advance(index)
        val track = queue.visible.getOrNull(index)
        val duration = if (track?.radio == true) 0 else player.duration.takeIf { it > 0 } ?: track?.durationMs ?: 0
        state.update { it.copy(
            queue = queue.visible, index = index, playing = player.isPlaying,
            loading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING,
            positionMs = player.currentPosition.coerceAtLeast(0), durationMs = duration,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> RyoRepeat.All
                Player.REPEAT_MODE_ONE -> RyoRepeat.One
                else -> RyoRepeat.Off
            },
            shuffle = queue.order != null, radioCount = queue.radioCount
        ) }
        store.save(queue, state.value)
    }

    override fun clearError() = state.update { it.copy(error = null) }

    override fun stop() {
        cancelRadio()
        sleep(0)
        clock?.cancel()
        engine?.let {
            it.removeListener(this)
            it.pause()
            it.stop()
            if (queue.radioCount != 0) {
                val at = queue.radioStart
                queue = PlayQueue(queue.tracks.take(at))
                it.removeMediaItems(at, it.mediaItemCount)
            }
            publish(it)
            it.release()
        }
        engine = null
        session?.release()
        session = null
        levels.value = FloatArray(0)
        stopSelf()
    }

    override fun onDestroy() {
        stop()
        scope.cancel()
        super.onDestroy()
    }
}

private fun RyoRepeat.toMode() = when (this) {
    RyoRepeat.Off -> Player.REPEAT_MODE_OFF
    RyoRepeat.All -> Player.REPEAT_MODE_ALL
    RyoRepeat.One -> Player.REPEAT_MODE_ONE
}

private fun RyoTrack.item(): MediaItem {
    val metadata = MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
        .setMediaType(if (radio) MediaMetadata.MEDIA_TYPE_RADIO_STATION else MediaMetadata.MEDIA_TYPE_MUSIC)
    if (art.startsWith("content://") || art.startsWith("https://")) metadata.setArtworkUri(Uri.parse(art))
    return MediaItem.Builder().setMediaId(id).setUri(uri).setMediaMetadata(metadata.build()).build()
}

@OptIn(UnstableApi::class)
private object TransportControls : MediaSession.Callback {
    override fun onConnectAsync(session: MediaSession, controller: MediaSession.ControllerInfo) =
        Futures.immediateFuture(
            if (!controller.isTrusted) MediaSession.ConnectionResult.reject()
            else MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                    .remove(Player.COMMAND_SET_MEDIA_ITEM)
                    .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                    .remove(Player.COMMAND_SET_SHUFFLE_MODE)
                    .remove(Player.COMMAND_SET_SPEED_AND_PITCH)
                    .build())
                .build()
        )
}

// Why a song stopped. YouTube asking for a confirmation cannot be answered from here, so such a song is
// simply one this phone cannot play.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun playFault(unavailable: SongUnavailable?, code: Int, online: Boolean): String =
    if (unavailable?.requiresConfirmation == true) tr("This song can’t be played here.")
    else if (unavailable != null) tr("This track is unavailable here.")
    else when (code) {
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION, PlaybackException.ERROR_CODE_PERMISSION_DENIED ->
            tr("Allow music access or pick this file again.")
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> tr("This song moved or was removed. Refresh your library.")
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            tr("Can’t reach the stream. Check your connection and retry.")
        else -> if (online) tr("This stream is unavailable. Try again later.")
            else tr("This phone couldn’t play the audio. Try another file.")
    }

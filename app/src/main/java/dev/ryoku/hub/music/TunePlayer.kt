package dev.ryoku.hub.music

import dev.ryoku.hub.tr
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.os.PowerManager
import androidx.core.content.ContextCompat
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.validId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs

class TunePlayer : Service() {
    companion object {
        private const val NOTICE = 210
        private val playback = MutableStateFlow(Playback())
        internal val state = playback.asStateFlow()
        private var cleaned = false

        @Synchronized
        fun cleanup(context: Context) {
            if (!cleaned) {
                TuneCache(context.cacheDir).clear()
                cleaned = true
            }
        }

        fun file(context: Context, transferId: String): File {
            cleanup(context)
            return TuneCache(context.cacheDir).target(transferId)
        }

        fun start(context: Context, file: File, title: String, artist: String, peerId: String,
                  transferId: String, positionMs: Long) {
            if (!validId.matches(peerId) || !TuneCache(context.cacheDir).accepts(file, transferId))
                throw LinkException(tr("Download this song again."))
            val load = Intent(context, TunePlayer::class.java).setAction("load")
                .putExtra("id", transferId).putExtra("peer", peerId).putExtra("file", file.name)
                .putExtra("title", title.take(256)).putExtra("artist", artist.take(256))
                .putExtra("position", positionMs.coerceAtLeast(0))
            ContextCompat.startForegroundService(context, load)
        }

        fun toggle(context: Context) = command(context, if (state.value.playing) "pause" else "play")
        fun seek(context: Context, positionMs: Long) = command(context, "seek", positionMs)
        fun stop(context: Context) { context.stopService(Intent(context, TunePlayer::class.java)) }
        fun clearError() = playback.update { it.copy(error = null) }

        private fun command(context: Context, action: String, position: Long = 0) {
            val id = state.value.transferId ?: return
            context.startService(Intent(context, TunePlayer::class.java).setAction(action)
                .putExtra("id", id).putExtra("position", position))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client by lazy { LinkClient(this) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) play()
                AudioManager.AUDIOFOCUS_LOSS -> pause()
                else -> pause(transient = true)
            }
        }.build()
    private var resumeOnGain = false
    private var player: MediaPlayer? = null
    private var handoff: Job? = null
    private var clock: Job? = null
    private lateinit var session: TuneSession
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }

    override fun onCreate() {
        super.onCreate()
        session = TuneSession(this, object : MediaSession.Callback() {
            override fun onPlay() = play()
            override fun onPause() = pause()
            override fun onStop() = end()
            override fun onSeekTo(pos: Long) = seekTo(pos)
        })
        ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        if (intent?.action == "load" && id != null) {
            val peer = intent.getStringExtra("peer").orEmpty()
            val file = File(File(cacheDir, "tunes"), intent.getStringExtra("file").orEmpty())
            val cache = TuneCache(cacheDir)
            when {
                id == state.value.transferId -> cache.discard(file)
                !validId.matches(peer) || !cache.accepts(file, id) -> {
                    cache.discard(file)
                    end(tr("Download this song again."))
                }
                else -> load(file, Playback(
                    title = intent.getStringExtra("title").orEmpty().ifBlank { "RyoTunes" },
                    artist = intent.getStringExtra("artist").orEmpty(), peerId = peer,
                    transferId = id, positionMs = intent.getLongExtra("position", 0), preparing = true))
            }
        } else if (player == null) stopSelf()
        else if (intent != null && id == state.value.transferId) when (intent.action) {
            "play" -> play()
            "pause" -> pause()
            "seek" -> seekTo(intent.getLongExtra("position", 0))
            "stop" -> end()
        }
        return START_NOT_STICKY
    }

    private fun load(file: File, track: Playback) {
        release()
        publish(track)
        val media = try { MediaPlayer() } catch (_: RuntimeException) {
            file.delete()
            return end(tr("This phone couldn’t start playback."))
        }
        player = media
        media.setOnErrorListener { failed, _, _ ->
            if (failed === player) end(tr("This phone couldn’t play that song."))
            true
        }
        media.setOnCompletionListener { if (it === player) end() }
        handoff = scope.launch {
            try {
                // MediaPlayer owns a duplicate descriptor. Unlink before decoding so a crash leaves no song.
                try {
                    media.setAudioAttributes(attributes)
                    media.setWakeMode(this@TunePlayer, PowerManager.PARTIAL_WAKE_LOCK)
                    file.inputStream().use { media.setDataSource(it.fd) }
                } finally { file.delete() }
                val id = checkNotNull(track.transferId)
                val peer = client.peers().firstOrNull { it.id == track.peerId }
                    ?: return@launch end(tr("Pair this computer again to play here."))
                withTimeout(15_000) { media.prepareAt(track.positionMs) }
                if (!gainFocus()) return@launch end(tr("Another app is using audio."))
                media.setVolume(0f, 0f)
                media.start()
                check(media.isPlaying)
                val updated = try {
                    client.pauseTune(peer, id)
                } catch (_: LinkException) {
                    ensureActive()
                    return@launch end(tr("Couldn’t pause RyoTunes. Check your desktop and try again."))
                }
                ensureActive()
                if (updated !in 0L until media.duration) return@launch end(tr("This song has finished."))
                if (abs(media.currentPosition - updated) > 200) media.seekTo(updated, MediaPlayer.SEEK_CLOSEST)
                media.setVolume(1f, 1f)
                publish(track.copy(positionMs = updated, durationMs = media.duration.toLong(),
                    preparing = false, playing = true))
                startClock()
                try {
                    client.finishTune(peer, id)
                } catch (failure: LinkException) {
                    ensureActive()
                    if (failure.code == 401 || failure.code == 403) end(tr("Playback permission was removed."))
                    else playback.update { it.copy(error = tr("Playing here. Couldn’t confirm the transfer.")) }
                }
            } catch (_: TimeoutCancellationException) {
                end(tr("This song took too long to load."))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                end(tr("This phone couldn’t play that song."))
            }
        }
    }

    private suspend fun MediaPlayer.prepareAt(position: Long) = suspendCancellableCoroutine<Unit> { ready ->
        setOnPreparedListener {
            if (!ready.isActive) return@setOnPreparedListener
            try {
                require(duration > 0 && position < duration)
                if (position == 0L) ready.resume(Unit)
                else {
                    setOnSeekCompleteListener {
                        setOnSeekCompleteListener(null)
                        if (ready.isActive) ready.resume(Unit)
                    }
                    seekTo(position, MediaPlayer.SEEK_CLOSEST)
                }
            } catch (failure: RuntimeException) {
                ready.resumeWith(Result.failure(failure))
            }
        }
        prepareAsync()
    }

    private fun publish(track: Playback) {
        playback.value = track
        session.update(track)
        startForeground(NOTICE, session.notification(track), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    }

    private fun startClock() {
        clock?.cancel()
        clock = scope.launch {
            while (isActive) {
                delay(750)
                val position = player?.currentPosition?.toLong() ?: break
                playback.update { it.copy(positionMs = position) }
            }
        }
    }

    private fun gainFocus() = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun play() {
        val media = player ?: return
        val track = state.value
        if (track.preparing || track.playing) return
        resumeOnGain = false
        if (!gainFocus()) {
            playback.update { it.copy(error = tr("Another app is using audio.")) }
            return
        }
        media.start()
        publish(track.copy(playing = true))
        startClock()
    }

    private fun pause(transient: Boolean = false) {
        val media = player ?: return
        val track = state.value
        if (track.preparing) return end()
        if (!transient) {
            resumeOnGain = false
            audio.abandonAudioFocusRequest(focus)
        }
        if (!track.playing) return
        resumeOnGain = transient
        media.pause()
        publish(track.copy(playing = false, positionMs = media.currentPosition.toLong()))
        clock?.cancel()
        clock = scope.launch { delay(300_000); end() }
    }

    private fun seekTo(position: Long) {
        val media = player ?: return
        if (state.value.preparing) return
        val target = position.coerceIn(0L, state.value.durationMs)
        media.seekTo(target, MediaPlayer.SEEK_CLOSEST)
        playback.update { it.copy(positionMs = target) }
        session.update(state.value)
    }

    private fun release() {
        handoff?.cancel()
        clock?.cancel()
        resumeOnGain = false
        player?.release()
        player = null
        audio.abandonAudioFocusRequest(focus)
    }

    private fun end(message: String? = null) {
        release()
        playback.value = Playback(error = message)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        release()
        scope.cancel()
        session.release()
        unregisterReceiver(noisy)
        playback.update { Playback(error = it.error) }
        super.onDestroy()
    }
}

package dev.ryoku.hub.ryotunes.playback

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import dev.ryoku.hub.ryotunes.library.Originals
import dev.ryoku.hub.ryotunes.library.MusicFiles
import dev.ryoku.hub.ui.RyoPlayback
import dev.ryoku.hub.ui.RyoRepeat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class ResumeStore(context: Context) {
    private val originals by lazy { Originals(context) }
    private val songs by lazy { MusicFiles(context,"ryotunes.youtube") }
    private val file = AtomicFile(File(context.noBackupFilesDir, "ryotunes-queue.json"))
    private val prefs by lazy { context.getSharedPreferences("ryotunes-position", Context.MODE_PRIVATE) }
    private var last: PlayQueue? = null

    suspend fun restore(): Pair<PlayQueue, RyoPlayback> = withContext(dispatcher) {
        val previous = runCatching { PlayQueue.decode(file.readFully().decodeToString()) }.getOrDefault(PlayQueue())
        val queue = if (previous.tracks.none { it.online && !it.radio }) previous else
            runCatching { previous.offline(originals.read(prune = false).files + songs.read().files) }.getOrDefault(previous)
        last = queue
        val index = prefs.getInt("index", 0).takeIf { it in queue.visible.indices } ?: 0
        val track = queue.visible.getOrNull(index)
        val resume = track != null && !track.radio && track.id == prefs.getString("id", null)
        val position = if (resume) prefs.getLong("position", 0).coerceAtLeast(0) else 0
        queue to RyoPlayback(
            queue = queue.visible, index = index,
            positionMs = position.takeUnless { track != null && track.durationMs in 1..it } ?: 0,
            durationMs = track?.durationMs ?: 0,
            shuffle = queue.order != null,
            repeat = RyoRepeat.entries.getOrNull(prefs.getInt("repeat", 0)) ?: RyoRepeat.Off,
            speed = prefs.getFloat("speed", 1f).takeIf { it in 0.5f..2f } ?: 1f
        )
    }

    fun save(queue: PlayQueue, state: RyoPlayback) {
        if (queue !== last) {
            last = queue
            io.launch {
                try {
                    val bytes = queue.encode().encodeToByteArray()
                    val output = file.startWrite()
                    try {
                        output.write(bytes)
                        file.finishWrite(output)
                    } catch (error: Exception) {
                        file.failWrite(output)
                        throw error
                    }
                } catch (error: Exception) {
                    Log.w("RyoTunes", "Could not save the queue", error)
                }
            }
        }
        prefs.edit().putString("id", state.current?.id).putInt("index", state.index)
            .putLong("position", state.positionMs).putFloat("speed", state.speed)
            .putInt("repeat", state.repeat.ordinal).apply()
    }

    companion object {
        private val dispatcher = Dispatchers.IO.limitedParallelism(1)
        private val io = CoroutineScope(dispatcher)
    }
}

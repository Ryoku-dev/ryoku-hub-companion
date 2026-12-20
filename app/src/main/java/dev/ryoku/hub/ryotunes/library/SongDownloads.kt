package dev.ryoku.hub.ryotunes.library

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import dev.ryoku.hub.ryotunes.playback.playable
import dev.ryoku.hub.ryotunes.playback.toRyoTrack
import dev.ryoku.hub.ryotunes.playback.toTrackJson
import dev.ryoku.hub.ryotunes.youtube.SongDataSource
import dev.ryoku.hub.ryotunes.youtube.YouTubeMusic
import dev.ryoku.hub.ryotunes.youtube.songs
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.downloadCredits
import dev.ryoku.hub.ui.youtubeId
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.EOFException
import java.io.InterruptedIOException

internal fun downloadSelection(tracks: List<RyoTrack>, existing: Set<String>) = tracks.distinctBy { it.id }.filter {
    it.id !in existing && it.online && !it.radio && it.playable() &&
        (it.youtubeId != null || it.originalUrl() != null)
}

@OptIn(UnstableApi::class)
internal class SongDownloads(context: Context) {
    private val queue = context.getSharedPreferences("ryotunes.queue",0)
    val files = MusicFiles(context,"ryotunes.youtube")
    private val catalog = YouTubeMusic()
    suspend fun credits(track: RyoTrack) =
        withTimeoutOrNull(5000L) { track.downloadCredits(catalog::load) } ?: track
    private val pending = queue.all.values.filterIsInstance<String>().mapNotNull {
        runCatching { JSONObject(it) }.getOrNull()
    }.sortedBy { it.optLong("order") }.mapNotNull {
        runCatching { it.toRyoTrack() }.getOrNull()?.takeIf { t -> t.youtubeId != null && t.online && t.playable() }
    }.associateByTo(linkedMapOf()) { it.id }
    val tracks get() = pending.values.toList()
    val first get() = pending.values.firstOrNull()
    val count get() = pending.size
    private var active: Deferred<Unit>? = null

    fun enqueue(tracks: List<RyoTrack>) {
        val edit = queue.edit()
        var order = queue.getLong("order",0L)
        for (track in tracks) {
            if (track.youtubeId == null || track.id in pending) continue
            edit.putString(track.id,track.toTrackJson().put("order",++order).toString())
            pending[track.id] = track
        }
        edit.putLong("order",order).apply()
    }

    fun remove(id: String) {
        if (id == first?.id) active?.cancel()
        pending.remove(id)
        queue.edit().remove(id).apply()
    }

    suspend fun save(track: RyoTrack, progress: (Int) -> Unit) = supervisorScope {
        val work = async(Dispatchers.IO) {
            val credited = credits(track)
            val stream = runInterruptible { songs.resolve(track.uri) }
            require(stream.size in 1..128L*1024*1024)
            val format = if (stream.mime == "audio/mp4") "m4a" else "webm"
            files.save(credited.copy(original = format),stream.size) { output ->
                runInterruptible {
                    val source = SongDataSource(stream)
                    try {
                        source.open(DataSpec(Uri.parse(track.uri)))
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        var percent = -1
                        while (total < stream.size) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                            val read = source.read(buffer,0,buffer.size)
                            if (read == C.RESULT_END_OF_INPUT) throw EOFException()
                            output.write(buffer,0,read)
                            total += read
                            val next = (total * 100 / stream.size).toInt()
                            if (next != percent) { percent = next; progress(next) }
                        }
                    } finally { source.close() }
                }
                ensureActive()
            }
        }
        active = work
        try { work.await() } finally { active = null }
    }
}

package dev.ryoku.hub.ryotunes.library

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import dev.ryoku.hub.ryotunes.playback.playable
import dev.ryoku.hub.ryotunes.playback.toRyoTrack
import dev.ryoku.hub.ryotunes.playback.toTrackJson
import dev.ryoku.hub.ryotunes.youtube.SongDataSource
import dev.ryoku.hub.ryotunes.youtube.SongUnavailable
import dev.ryoku.hub.ryotunes.youtube.YouTubeMusic
import dev.ryoku.hub.ryotunes.youtube.songs
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.downloadCredits
import dev.ryoku.hub.ui.youtubeId
import dev.ryoku.hub.tr
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.EOFException
import java.io.InterruptedIOException

internal fun downloadSelection(tracks: List<RyoTrack>, existing: Set<String>) = tracks.distinctBy { it.id }.filter {
    it.id !in existing && it.online && !it.radio && it.playable() &&
        (it.youtubeId != null || it.originalUrl() != null)
}

// Why a song could not be saved, for its row. It is kept in English and translated when shown.
internal fun downloadFault(cause: Throwable) =
    if (generateSequence(cause) { it.cause }.any { it is SongUnavailable }) "This song can’t be saved on this phone."
    else "Couldn’t save. Check your connection or storage."

// The message over the page gives the same reason as the row.
internal fun downloadNotice(title: String, fault: String) = "$title: ${tr(fault)}"

// What still has to be saved, kept across restarts. One that failed stays here with the reason, out of
// turn, until the person tries again or takes it off.
internal class SongQueue(private val queue: SharedPreferences) {
    private val pending = linkedMapOf<String,RyoTrack>()
    private val broken = linkedMapOf<String,String>()
    private var taken: String? = null

    init {
        queue.all.values.filterIsInstance<String>().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
            .sortedBy { it.optLong("order") }.forEach { row ->
                val track = runCatching { row.toRyoTrack() }.getOrNull()
                    ?.takeIf { it.youtubeId != null && it.online && it.playable() } ?: return@forEach
                pending[track.id] = track
                row.optString("failed").takeIf(String::isNotEmpty)?.let { broken[track.id] = it }
            }
    }

    val tracks get() = pending.values.toList()
    val failed get() = broken.mapValues { tr(it.value) }
    val first get() = pending.values.firstOrNull { it.id !in broken }
    val count get() = pending.size - broken.size

    // A song tried again can stand before the one being saved, so "first" no longer says which that is.
    fun take() = first?.also { taken = it.id }

    fun done(track: RyoTrack) {
        if (pending[track.id] === track && track.id !in broken) remove(track.id)
    }

    fun enqueue(tracks: List<RyoTrack>) {
        val edit = queue.edit()
        var order = queue.getLong("order",0L)
        for (track in tracks) {
            if (track.youtubeId == null || (track.id in pending && track.id !in broken)) continue
            // One tried again keeps its place in the list.
            val place = queue.getString(track.id,null)?.let { JSONObject(it).optLong("order") } ?: ++order
            edit.putString(track.id,track.toTrackJson().put("order",place).toString())
            broken.remove(track.id)
            pending[track.id] = track
        }
        edit.putLong("order",order).apply()
    }

    fun fail(id: String, reason: String) {
        val row = queue.getString(id,null) ?: return
        broken[id] = reason
        queue.edit().putString(id,JSONObject(row).put("failed",reason).toString()).apply()
    }

    // True when the one being saved was taken off, and its download has to stop.
    fun remove(id: String): Boolean {
        pending.remove(id)
        broken.remove(id)
        queue.edit().remove(id).apply()
        return id == taken
    }
}

@OptIn(UnstableApi::class)
internal class SongDownloads(context: Context) {
    private val queue = SongQueue(context.getSharedPreferences("ryotunes.queue",0))
    val files = MusicFiles(context,"ryotunes.youtube")
    private val catalog = YouTubeMusic()
    suspend fun credits(track: RyoTrack) =
        withTimeoutOrNull(5000L) { track.downloadCredits(catalog::load) } ?: track
    val tracks get() = queue.tracks
    val failed get() = queue.failed
    fun take() = queue.take()
    fun done(track: RyoTrack) = queue.done(track)
    val count get() = queue.count
    private var active: Deferred<Unit>? = null

    fun enqueue(tracks: List<RyoTrack>) = queue.enqueue(tracks)

    fun fail(id: String, reason: String) = queue.fail(id,reason)

    fun remove(id: String) {
        if (queue.remove(id)) active?.cancel()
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

package dev.ryoku.hub.ryotunes.library

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore.Audio.Media as Audio
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ryotunes.playback.toRyoTrack
import dev.ryoku.hub.ryotunes.playback.toTrackJson
import dev.ryoku.hub.ui.*
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream

private val formats = audioTypes + mapOf("m4b" to "audio/mp4", "oga" to "audio/ogg")
private val folder = "${Environment.DIRECTORY_MUSIC}/RyoTunes/"

internal fun JSONObject.desktopPage(offset: Int): DownloadPage {
    val rows = getJSONArray("items")
    val tracks = (0 until rows.length()).mapNotNull { i ->
        val row = rows.getJSONObject(i)
        val id = row.optString("copyId").takeIf(validId::matches) ?: return@mapNotNull null
        val ext = row.optString("extension").removePrefix(".").takeIf { it in formats } ?: return@mapNotNull null
        val size = row.optLong("bytes").takeIf { it in 1..128L * 1024 * 1024 } ?: return@mapNotNull null
        DesktopDownload(RyoTrack("ryoku:$id","",row.optString("title").take(200),
            row.optString("artist").take(200),original = ext),size)
    }
    return DownloadPage(tracks,if (optBoolean("more") && rows.length() > 0) offset + rows.length() else null)
}

internal class DesktopCopies(app: Context) {
    private val files = MusicFiles(app,"ryotunes.desktop")
    fun read() = files.read()
    fun remove(track: RyoTrack) = files.remove(track)

    suspend fun save(bridge: Bridge, download: DesktopDownload, progress: Progress) {
        val track = download.track
        val id = track.id.removePrefix("ryoku:")
        require(validId.matches(id) && track.original in formats)
        files.save(track,download.bytes) { output ->
            bridge.request("music/download/$id","GET") { input, check ->
                transfer(input,output,download.bytes,check,progress)
            }
        }
    }
}

internal fun JSONObject.matchesFile(track: RyoTrack) =
    track.downloaded && optString("id") == track.id && optString("uri") == track.uri

internal class MusicFiles(app: Context, name: String) {
    private val records = app.getSharedPreferences(name,0)
    private val resolver = app.contentResolver

    suspend fun save(track: RyoTrack, bytes: Long, write: suspend (OutputStream) -> Unit) {
        val values = ContentValues().apply {
            put(Audio.RELATIVE_PATH,folder)
            put(Audio.DISPLAY_NAME,track.audioName())
            put(Audio.MIME_TYPE,if (track.original == "webm") "audio/webm" else formats.getValue(track.original))
            put(Audio.IS_PENDING,1)
        }
        val uri = resolver.insert(Audio.EXTERNAL_CONTENT_URI,values) ?: throw IOException()
        var saved = false
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException()
            output.use { write(it) }
            val copy = track.copy(uri = uri.toString(),folder = folder.trimEnd('/'),added = System.currentTimeMillis()/1000)
            if (resolver.update(uri,ContentValues().apply { put(Audio.IS_PENDING,0) },null,null) != 1)
                throw IOException()
            records.edit().putString(uri.lastPathSegment,copy.toTrackJson().put("bytes",bytes).toString()).apply()
            saved = true
        } finally {
            if (!saved) runCatching { resolver.delete(uri,null,null) }
        }
    }

    private fun record(track: RyoTrack): Pair<String,JSONObject>? {
        val id = track.uri.substringAfterLast('/').toLongOrNull()?.toString() ?: return null
        val row = records.getString(id,null)?.let(::JSONObject) ?: return null
        return if (row.matchesFile(track)) id to row else null
    }

    fun remove(track: RyoTrack) {
        val (id,row) = record(track) ?: throw IOException()
        val deleted = resolver.delete(Audio.EXTERNAL_CONTENT_URI,
            "${Audio._ID} = ? AND ${Audio.RELATIVE_PATH} = ? AND ${Audio.SIZE} = ? AND ${Audio.IS_PENDING} = 0",
            arrayOf(id,folder,row.getLong("bytes").toString()))
        if (deleted != 1) throw IOException()
        records.edit().remove(id).apply()
    }

    fun updateCredits(track: RyoTrack): Boolean {
        val (id,row) = record(track) ?: return false
        records.edit().putString(id,track.toTrackJson().put("bytes",row.getLong("bytes")).toString()).apply()
        return true
    }

    fun read(): Copies {
        val all = records.all
        if (all.isEmpty()) return Copies()
        val tracks = mutableListOf<RyoTrack>()
        val indexed = mutableSetOf<String>()
        resolver.query(Audio.EXTERNAL_CONTENT_URI,arrayOf(Audio._ID,Audio.SIZE,Audio.DURATION),
            "${Audio.RELATIVE_PATH} = ? AND ${Audio.IS_PENDING} = 0",arrayOf(folder),null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val value = all[id] as? String ?: continue
                val track = runCatching {
                    val row = JSONObject(value)
                    require(row.getLong("bytes") == cursor.getLong(1))
                    val track = row.toRyoTrack()
                    track.copy(durationMs = cursor.getLong(2).takeIf { it > 0 } ?: track.durationMs)
                }.getOrNull() ?: continue
                indexed.add("audio:$id")
                tracks.add(track)
            }
        }
        return Copies(tracks,indexed)
    }
}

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

internal class DesktopCopies(private val app: Context) {
    private val records = app.getSharedPreferences("ryotunes.desktop",0)
    private val resolver = app.contentResolver

    suspend fun save(bridge: Bridge, download: DesktopDownload, progress: Progress) {
        val track = download.track
        val id = track.id.removePrefix("ryoku:")
        require(validId.matches(id) && track.original in formats)
        val values = ContentValues().apply {
            put(Audio.RELATIVE_PATH,folder)
            put(Audio.DISPLAY_NAME,track.audioName())
            put(Audio.MIME_TYPE,formats.getValue(track.original))
            put(Audio.IS_PENDING,1)
        }
        val uri = resolver.insert(Audio.EXTERNAL_CONTENT_URI,values) ?: throw IOException()
        var saved = false
        try {
            bridge.request("music/download/$id","GET") { input, check ->
                val output = resolver.openOutputStream(uri) ?: throw IOException()
                output.use { transfer(input,it,download.bytes,check,progress) }
            }
            val copy = track.copy(uri = uri.toString(),folder = folder.trimEnd('/'),added = System.currentTimeMillis()/1000)
            if (resolver.update(uri,ContentValues().apply { put(Audio.IS_PENDING,0) },null,null) != 1)
                throw IOException()
            records.edit().putString(uri.lastPathSegment,copy.toTrackJson().put("bytes",download.bytes).toString()).apply()
            saved = true
        } finally {
            if (!saved) runCatching { resolver.delete(uri,null,null) }
        }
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
                    row.toRyoTrack().copy(durationMs = cursor.getLong(2))
                }.getOrNull() ?: continue
                indexed.add("audio:$id")
                tracks.add(track)
            }
        }
        return Copies(tracks,indexed)
    }
}

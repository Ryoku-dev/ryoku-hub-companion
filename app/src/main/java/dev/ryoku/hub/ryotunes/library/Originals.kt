package dev.ryoku.hub.ryotunes.library

import android.app.DownloadManager
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import dev.ryoku.hub.ryotunes.playback.toRyoTrack
import dev.ryoku.hub.ryotunes.playback.toTrackJson
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.tr
import org.json.JSONObject

internal val audioTypes = mapOf("mp3" to "audio/mpeg","m4a" to "audio/mp4","wav" to "audio/wav",
    "ogg" to "audio/ogg","flac" to "audio/flac","aac" to "audio/aac","opus" to "audio/opus")

internal fun RyoTrack.originalUrl(): String? {
    if (!id.startsWith("audius:") || !online || radio || original !in audioTypes) return null
    val key = id.removePrefix("audius:")
    if (!key.matches(Regex("[A-Za-z0-9]{1,64}"))) return null
    return "https://api.audius.co/v1/tracks/$key/download?app_name=RyokuHub"
}

internal fun RyoTrack.audioName(): String {
    val label = listOf(artist,title).filter { it.isNotBlank() }.joinToString(" - ")
        .replace(Regex("""[\p{Cntrl}/\\:*?"<>|]""")," ").trim(' ','.').take(48)
    return "${label.ifBlank { "Track" }} (${id.substringAfter(':')}).$original"
}

internal data class Copies(
    val files: List<RyoTrack> = emptyList(),
    val mediaIds: Set<String> = emptySet(),
    val progress: Map<String,Int> = emptyMap(),
    val pending: List<RyoTrack> = emptyList(),
    val failed: Map<String,String> = emptyMap()
)

// True when an original has failed that was not told yet. Kept on the phone, so a start does not say it again.
internal fun SharedPreferences.newFailure(failed: Set<String>): Boolean {
    val told = getStringSet("toldOriginals",null).orEmpty()
    if (told == failed) return false
    edit().putStringSet("toldOriginals",failed.toSet()).apply()
    return !told.containsAll(failed)
}

// Where an original stands in Downloads: the order it was first asked for. Android answers newest change
// first, which moved a row when it was tried again and while it loaded.
internal fun originalPlace(record: JSONObject) = record.optLong("order",record.optLong("request"))

internal class Originals(context: Context) {
    private val requests = context.getSharedPreferences("ryotunes.originals",0)
    private val manager = context.getSystemService(DownloadManager::class.java)

    fun start(track: RyoTrack) {
        val url = track.originalUrl() ?: return
        val place = requests.getString(track.id,null)?.let { originalPlace(JSONObject(it)) }
        drop(track, DownloadManager.STATUS_FAILED)
        if (requests.contains(track.id)) return
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(track.title).setDescription(track.artist)
            .setMimeType(audioTypes.getValue(track.original))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC,"RyoTunes/${track.audioName()}")
        val id = manager.enqueue(request)
        val record = track.toTrackJson().put("request",id).put("order",place ?: id)
        requests.edit().putString(track.id,record.toString()).apply()
    }

    fun remove(track: RyoTrack) {
        val stored = JSONObject(requests.getString(track.id,null) ?: error("Unknown download"))
        val id = stored.getLong("request")
        check(stored.getString("id") == track.id && manager.getUriForDownloadedFile(id)?.toString() == track.uri)
        check(manager.remove(id) == 1)
        requests.edit().remove(track.id).apply()
    }

    fun cancel(track: RyoTrack) = drop(track, DownloadManager.STATUS_PAUSED or DownloadManager.STATUS_PENDING or
        DownloadManager.STATUS_RUNNING or DownloadManager.STATUS_FAILED)

    private fun drop(track: RyoTrack, states: Int) {
        val id = requests.getString(track.id,null)?.let { JSONObject(it).getLong("request") } ?: return
        val query = DownloadManager.Query().setFilterById(id).setFilterByStatus(states)
        if (manager.query(query)?.use { it.moveToFirst() } == true) {
            manager.remove(id)
            requests.edit().remove(track.id).apply()
        }
    }

    fun read(prune: Boolean = true): Copies {
        val records = requests.all.values.mapNotNull { value ->
            runCatching { JSONObject(value as String) }.getOrNull()
        }.associateBy { it.optLong("request") }
        if (records.isEmpty()) return Copies()
        val files = mutableListOf<RyoTrack>()
        val indexed = mutableSetOf<String>()
        val progress = mutableMapOf<String,Int>()
        val pending = mutableListOf<RyoTrack>()
        val missing = records.keys.toMutableSet()
        val failed = mutableMapOf<String,String>()
        val query = DownloadManager.Query()
        val cursor = manager.query(query) ?: error("No downloads")
        cursor.use { c ->
            fun number(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
            while (c.moveToNext()) {
                val id = number(DownloadManager.COLUMN_ID)
                val track = records[id]?.toRyoTrack() ?: continue
                when (number(DownloadManager.COLUMN_STATUS).toInt()) {
                    DownloadManager.STATUS_FAILED -> {
                        pending.add(track)
                        failed[track.id] = tr("Couldn’t save. Check your connection or storage.")
                    }
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        val uri = manager.getUriForDownloadedFile(id) ?: continue
                        val media = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIAPROVIDER_URI))
                        media?.substringAfterLast('/')?.toLongOrNull()?.let { indexed.add("audio:$it") }
                        files.add(track.copy(uri = uri.toString(),art = "",folder = "Music/RyoTunes",
                            added = number(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)/1000))
                    }
                    else -> {
                        pending.add(track)
                        val bytes = number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                        val total = number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        progress[track.id] = if (total > 0) (100L*bytes/total).toInt().coerceIn(0,100) else -1
                    }
                }
                missing.remove(id)
            }
        }
        if (prune && missing.isNotEmpty()) requests.edit().apply {
            for (id in missing) remove(records.getValue(id).getString("id"))
        }.apply()
        val places = records.values.associate { it.optString("id") to originalPlace(it) }
        return Copies(files,indexed,progress,pending.sortedBy { places[it.id] },failed)
    }
}

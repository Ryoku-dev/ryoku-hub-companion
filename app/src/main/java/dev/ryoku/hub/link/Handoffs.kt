package dev.ryoku.hub.link

import dev.ryoku.hub.tr
import org.json.JSONObject
import java.io.File

data class Request(val id: String, val folder: String)
internal data class Events(
    val revision: String, val clipboard: Boolean, val clipRevision: String,
    val capture: Request?, val inbox: List<RemoteFile>, val reviews:Set<String> = emptySet(),
    val working:Set<String>? = null, val unlocked: Boolean = false
)

internal fun JSONObject.capture(): Request? {
    val obj = optJSONObject("capture") ?: return null
    val id = obj.optString("id").takeIf(validId::matches) ?: return null
    return Request(id, safeName(obj.optString("folder")).take(120))
}

internal fun JSONObject.pending(): List<RemoteFile> {
    val files = optJSONArray("inbox") ?: return emptyList()
    return (0 until files.length()).mapNotNull { i ->
        val row = files.getJSONObject(i)
        val id = row.getString("id").takeIf(validId::matches) ?: return@mapNotNull null
        val tune = row.optJSONObject("tune")?.let {
            val youtube = it.optString("youtubeId")
            if (youtube.isNotEmpty() && !youtube.matches(Regex("[A-Za-z0-9_-]{11}"))) return@mapNotNull null
            Track(it.optString("title").take(200),it.optString("artist").take(200),
                it.optLong("positionMs").coerceIn(0,100_000_000_000L),youtube)
        }
        RemoteFile(id, safeName(row.getString("name")), row.getLong("size"), tune)
    }
}

// Threads Ryoni is busy with right now. Only a desktop that was asked answers.
internal fun JSONObject.ryoniWorking():Set<String>? {
    val ids=optJSONArray("working") ?: return null
    return (0 until minOf(ids.length(),96)).mapNotNull { ids.optString(it).takeIf(validId::matches) }.toSet()
}

internal fun JSONObject.pendingReviews():Set<String> {
    if (!optBoolean("unlocked")) return emptySet()
    val ids=optJSONArray("reviewIds") ?: return emptySet()
    return (0 until minOf(ids.length(),96)).mapNotNull { ids.optString(it).takeIf(validId::matches) }.toSet()
}

internal suspend fun Bridge.events(revision: String, clips: Boolean): Events =
    request("events", "GET", write = { connection, _ ->
        connection.setRequestProperty("X-Ryoku-Reviews","1")
        if (revision.isNotEmpty()) connection.setRequestProperty("X-Ryoku-Revision",revision)
        if (clips) connection.setRequestProperty("X-Ryoku-Clipboard","1")
    }) { response, _ ->
        val data = response.json()
        val marker = data.getString("revision")
        if (!marker.matches(Regex("[A-Za-z0-9_=-]{1,128}"))) throw LinkException(tr("Invalid event marker."))
        val unlocked = data.optBoolean("unlocked")
        val files = unlocked && data.optBoolean("files")
        val clipboard = clips && unlocked && data.optBoolean("clipboard")
        Events(marker, clipboard, if (clipboard) data.optString("clipRevision") else "",
            if (files) data.capture() else null, if (files) data.pending() else emptyList(),data.pendingReviews(),
            data.ryoniWorking(), unlocked)
    }

internal suspend fun Bridge.photo(id: String, jpeg: File, progress: Progress): String {
    if (!validId.matches(id)) throw LinkException(tr("That camera request expired."))
    val size = jpeg.length()
    if (size !in 1..48L * 1024 * 1024) throw LinkException(tr("Try taking a smaller photo."))
    return request("capture/$id", "POST", write = { connection, check ->
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "image/jpeg")
        connection.setFixedLengthStreamingMode(size)
        jpeg.inputStream().use { source ->
            connection.outputStream.use { target -> transfer(source,target,size,check,progress) }
        }
    }) { response, _ -> safeName(response.json().getString("name")) }
}

internal suspend fun Bridge.cacheSong(file: RemoteFile, target: File, progress: Progress) {
    if (!validId.matches(file.id) || file.tune == null || file.size !in 1..128L * 1024 * 1024)
        throw LinkException(tr("Choose another song in Ryotunes."))
    request("files/${file.id}", "GET") { input, check ->
        target.outputStream().use { output -> transfer(input,output,file.size,check,progress) }
    }
}

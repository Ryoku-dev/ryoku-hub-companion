package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.BuildConfig
import dev.ryoku.hub.ui.RyoLine
import dev.ryoku.hub.ui.RyoTrack
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

private val videoLabel = Regex("""(?i)\s*[\[(](?:official\s+)?(?:music video|video|audio|lyric(?:s| video)?|visuali[sz]er|hd|4k)[\])]""")
private val channel = Regex("""(?i)(?:\s+- Topic|VEVO)$""")
private val punctuation = Regex("""[^\p{L}\p{N}]""")
private fun String.key() = lowercase().replace(punctuation, "")

internal class LyricCache(private val directory: File, private val fetch: (String) -> String = ::lrclib) {
    fun lookup(track: RyoTrack): List<RyoLine> {
        if (track.radio) return emptyList()
        var artist = track.artist.replace(channel, "").trim()
        var title = track.title.replace(videoLabel, "").trim()
        if (" - " in title && (artist.isEmpty() || title.substringBefore(" - ").key() == artist.key())) {
            artist = title.substringBefore(" - ").trim()
            title = title.substringAfter(" - ").trim()
        }
        if (artist.equals("<unknown>", true) || artist.equals("Unknown artist", true) ||
            listOf(artist, title).any { it.key().isBlank() || it.length > 200 || "://" in it || it.startsWith('/') })
            return emptyList()
        fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
        val query = "track_name=${encode(title)}&artist_name=${encode(artist)}"
        val key = UUID.nameUUIDFromBytes("$query&${track.durationMs}".toByteArray())
        val path = File(directory, "ryotunes-$key.lrc")
        if (path.isFile) try {
            parseLyrics(path.inputStream().use { it.lyricText() }).takeIf { it.isNotEmpty() }?.let { return it }
        } catch (_: IOException) { } catch (_: IllegalArgumentException) { }
        val results = JSONArray(fetch(query))
        val best = (0 until results.length()).mapNotNull { index ->
            val song = results.optJSONObject(index) ?: return@mapNotNull null
            if (song.optString("trackName").key() != title.key() ||
                song.optString("artistName").key() != artist.key()) return@mapNotNull null
            val seconds = song.optDouble("duration", 0.0)
            val gap = if (track.durationMs > 0 && seconds > 0) abs(track.durationMs / 1000.0 - seconds) else 4.0
            if (gap > 8) return@mapNotNull null
            val field = listOf("syncedLyrics", "plainLyrics").firstOrNull {
                !song.isNull(it) && song.optString(it).isNotBlank()
            } ?: return@mapNotNull null
            val text = song.getString(field)
            if (text.length > 256 * 1024) return@mapNotNull null
            text to (gap + if (field == "syncedLyrics") 0 else 10)
        }.minByOrNull { it.second }?.first ?: return emptyList()
        val lines = parseLyrics(best)
        if (lines.isNotEmpty()) try {
            val temp = File.createTempFile("lrclib", ".tmp", directory)
            try { temp.writeText(best); temp.renameTo(path) } finally { temp.delete() }
        } catch (_: IOException) { }
        return lines
    }
}

private fun lrclib(query: String): String {
    val request = URL("https://lrclib.net/api/search?$query").openConnection() as HttpsURLConnection
    try {
        request.connectTimeout = 4000
        request.readTimeout = 6500
        request.instanceFollowRedirects = false
        request.setRequestProperty("User-Agent","RyokuHub/${BuildConfig.VERSION_NAME} (https://github.com/Ryoku-dev/ryoku-hub-companion)")
        if (request.responseCode != 200) throw IOException("Lyrics unavailable")
        return request.inputStream.use { it.lyricText(1024 * 1024) }
    } finally { request.disconnect() }
}

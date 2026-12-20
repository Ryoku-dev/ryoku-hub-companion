package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.BuildConfig
import dev.ryoku.hub.ryotunes.library.audioTypes
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import org.json.*
import java.io.IOException
import java.net.*

private const val audius = "https://api.audius.co/v1/tracks"
private const val client = "app_name=RyokuHub"

internal fun radioUrls(term: String, genre: String?) : List<String> {
    val field = if (genre == null) "name" else "tag"
    val search = URLEncoder.encode((genre ?: term).trim().take(128), "UTF-8")
    return listOf("all", "de1", "de2").map {
        "https://$it.api.radio-browser.info/json/stations/search?hidebroken=true&order=clickcount&reverse=true&limit=72&$field=$search"
    }
}

internal suspend fun discover(source: RyoSource, query: String, genre: String?) = withContext(Dispatchers.IO) {
    val search = URLEncoder.encode(query.trim().take(128),"UTF-8")
    val urls = when (source) {
        RyoSource.Audius -> listOf(when {
            search.isBlank() -> "$audius/trending?$client&limit=32"
            else -> "$audius/search?$client&limit=40&query=$search"
        })
        RyoSource.Radio -> radioUrls(query,genre)
    }
    for (url in urls) {
        ensureActive()
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 4500
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent","RyokuHub/${BuildConfig.VERSION_NAME}")
                if (connection.responseCode != 200) continue
                val body = connection.inputStream.bufferedReader().use { reader ->
                    val bytes = CharArray(8192)
                    buildString {
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = reader.read(bytes)
                            if (count < 0) break
                            if (length + count > 2_000_000) throw IOException()
                            appendRange(bytes,0,count)
                        }
                    }
                }
                return@withContext parseDiscovery(source,body)
            } finally { connection.disconnect() }
        } catch (_: IOException) { }
          catch (_: JSONException) { }
    }
    throw IOException("No directory available")
}

private fun JSONObject.field(name: String) = if (isNull(name)) "" else optString(name).trim().take(512)
private val identifier = Regex("[a-zA-Z0-9-]{1,64}")
internal fun audiusStream(id: String) = id.takeIf(identifier::matches)?.let { "$audius/$it/stream?$client" }
private fun String.secureUrl(): Boolean = runCatching {
    val url = URI(this)
    url.scheme == "https" && !url.host.isNullOrBlank() && url.userInfo == null
}.getOrDefault(false)

internal fun parseDiscovery(source: RyoSource, text: String): List<RyoTrack> {
    val live = source == RyoSource.Radio
    val array = if (live) JSONArray(text) else JSONObject(text).getJSONArray("data")
    return (0 until array.length()).mapNotNull { n ->
        val row = array.optJSONObject(n) ?: return@mapNotNull null
        val id = row.field(if (live) "stationuuid" else "id")
        val name = row.field(if (live) "name" else "title")
        if (!id.matches(identifier) || name.isBlank()) return@mapNotNull null
        if (live) {
            val url = listOf(row.field("url_resolved"),row.field("url")).firstOrNull { it.secureUrl() }
                ?: return@mapNotNull null
            val tag = row.field("tags").split(',').firstOrNull { it.length in 2..22 && it.any(Char::isLetter) }.orEmpty()
            val country = row.field("country").takeIf { it.length <= 20 } ?: row.field("countrycode")
            val bitrate = row.optInt("bitrate").takeIf { it in 8..4096 }?.let { "$it kbps" }.orEmpty()
            val detail = listOf(country,tag,bitrate).filter(String::isNotBlank).joinToString(" · ")
            RyoTrack("radio:$id",url,name,detail.ifBlank { "Live radio" },genre = tag,radio = true,
                link = row.field("homepage").takeIf { it.secureUrl() }.orEmpty())
        } else {
            if (!row.optBoolean("is_streamable") || row.optBoolean("is_stream_gated") ||
                row.optBoolean("is_delete") || row.optBoolean("is_unlisted")) return@mapNotNull null
            val art = row.optJSONObject("artwork")
            val image = art?.field("1000x1000").orEmpty().ifBlank { art?.field("480x480").orEmpty() }
            val allowed = row.optBoolean("is_downloadable") && row.optBoolean("is_original_available") &&
                !row.optBoolean("is_download_gated",true)
            val format = row.field("orig_filename").substringAfterLast('.',"").lowercase()
            RyoTrack("audius:$id",audiusStream(id) ?: return@mapNotNull null,name,
                row.optJSONObject("user")?.field("name").orEmpty(),art = image.takeIf { it.secureUrl() }.orEmpty(),
                durationMs = row.optInt("duration").coerceAtLeast(0) * 1000L,genre = row.field("genre"),
                original = if (allowed && format in audioTypes) format else "",link = row.field("permalink"))
        }
    }.distinctBy { it.id }
}

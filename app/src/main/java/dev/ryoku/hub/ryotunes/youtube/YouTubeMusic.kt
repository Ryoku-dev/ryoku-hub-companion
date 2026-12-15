package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONException
import java.io.IOException
import java.net.URI

internal class YouTubeMusic {
    private val cache = linkedMapOf<Pair<YouTubeSection,String>,Pair<Long,YouTubePage>>()

    fun cached(section: YouTubeSection, value: String): YouTubePage? {
        val key = try { youtubeRequest(section,value) } catch (_: InvalidYouTubeLink) { return null }
        val now = android.os.SystemClock.elapsedRealtime()
        return synchronized(cache) { cache[key]?.takeIf { now - it.first < 300_000 }?.second }
    }

    suspend fun load(section: YouTubeSection, value: String): YouTubePage {
        val key = youtubeRequest(section,value)
        val (target,query) = key
        cached(target,query)?.let { return it }
        val page = when (target) {
            YouTubeSection.Home -> home()
            YouTubeSection.Collection -> {
                require(collectionId.matches(query))
                browse(query)
            }
            YouTubeSection.Radio -> mix(query)
            else -> search(target,query)
        }
        if (!page.empty) synchronized(cache) {
            if (cache.size >= 15) cache.remove(cache.keys.first())
            cache[key] = android.os.SystemClock.elapsedRealtime() to page
        }
        return page
    }

    private suspend fun home() = coroutineScope {
        val curated = async { optional { browse("FEmusic_home") } }
        val charts = optional { browse("FEmusic_charts") }
        val lists = charts.shelves.flatMap { it.cards }.filter { it.id.startsWith("VL") }
        val trending = lists.firstOrNull { it.title.startsWith("Trending") }
            ?: lists.firstOrNull { it.title.startsWith("Daily Top") } ?: lists.firstOrNull()
        val picks = trending?.let { optional { browse(it.id) } } ?: YouTubePage()
        val feed = curated.await()
        val shelves = feed.shelves.take(1) + charts.shelves + feed.shelves.drop(1)
        val page = YouTubePage(picks.songs.ifEmpty { feed.songs },shelves,
            if (picks.songs.isEmpty()) "Quick picks" else trending?.title.orEmpty())
        if (page.empty) throw IOException("No music feed")
        page
    }

    private suspend fun optional(fetch: suspend () -> YouTubePage) = try { fetch() }
        catch (_: IOException) { YouTubePage() }
        catch (_: JSONException) { YouTubePage() }

    private suspend fun browse(id: String) = request("browse",JSONObject().put("browseId",id))

    private suspend fun mix(id: String): YouTubePage {
        require(id.matches(Regex("[a-zA-Z0-9_-]{11}")))
        val page = request("next",JSONObject().put("videoId",id).put("playlistId","RDAMVM$id"))
        return if (page.songs.firstOrNull()?.youtubeId == id) page else YouTubePage()
    }

    private suspend fun search(section: YouTubeSection, value: String): YouTubePage {
        val filter = when (section) {
            YouTubeSection.All -> null
            YouTubeSection.Songs -> "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
            YouTubeSection.Albums -> "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
            YouTubeSection.Artists -> "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"
            YouTubeSection.Playlists -> "EgeKAQQoAEABagoQAxAEEAoQCRAF"
            else -> error("Expected a search filter")
        }
        return request("search",JSONObject().put("query",value).put("params",filter))
    }

    private suspend fun request(path: String, body: JSONObject) = runInterruptible(Dispatchers.IO) {
        parseCatalog(musicRequest(path,body))
    }
}

private val linkLike = Regex("""(?i)(?:[a-z][a-z0-9+.-]*://|(?:^|\s)(?://|www\.|(?:[\w-]+\.)+[a-z]{2,}/|mailto:|data:))""")

internal fun youtubeRequest(section: YouTubeSection, value: String): Pair<YouTubeSection,String> {
    if (section in listOf(YouTubeSection.Home,YouTubeSection.Collection,YouTubeSection.Radio)) return section to value
    val query = value.trim()
    youtubeLink(query)?.let { return it }
    if (linkLike.containsMatchIn(query)) throw InvalidYouTubeLink()
    return section to query.take(160)
}

internal fun youtubeLink(value: String): Pair<YouTubeSection,String>? {
    val url = runCatching { URI(value.trim()) }.getOrNull() ?: return null
    val host = url.host?.lowercase()
    if (!url.scheme.equals("https",true) || host !in setOf("music.youtube.com","youtube.com","www.youtube.com",
            "m.youtube.com","youtu.be") || url.host != url.rawAuthority) return null
    fun parameter(key: String) = url.rawQuery?.split('&')?.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')
    if (url.path == "/playlist" && host != "youtu.be") return parameter("list")?.let { "VL$it" }
        ?.takeIf(collectionId::matches)?.let { YouTubeSection.Collection to it }
    val id = when {
        host == "youtu.be" -> url.path.removePrefix("/")
        url.path == "/watch" -> parameter("v")
        url.path.startsWith("/shorts/") -> url.path.removePrefix("/shorts/")
        else -> null
    }
    return id?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{11}")) }?.let { YouTubeSection.Radio to it }
}

internal fun sharedYouTubeLink(text: String): String? {
    if (text.length > 2048) return null
    val (section,id) = youtubeLink(text) ?: return null
    return if (section == YouTubeSection.Collection) "https://music.youtube.com/playlist?list=${id.removePrefix("VL")}"
        else "https://music.youtube.com/watch?v=$id"
}

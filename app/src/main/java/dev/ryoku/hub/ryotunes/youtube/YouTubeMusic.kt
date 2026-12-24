package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.tr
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
                val result = browse(query)
                if (query.startsWith("MPRE")) result.copy(songs = result.songs.map { it.copy(albumId = query) })
                else result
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

    suspend fun collection(id: String): List<RyoTrack> {
        require(collectionId.matches(id) && !id.startsWith("UC"))
        return allSongs(load(YouTubeSection.Collection,id)) { token ->
            request("browse",JSONObject().put("continuation",token))
        }
    }

    private suspend fun home() = coroutineScope {
        val curated = async { optional { browse("FEmusic_home") } }
        val charts = optional { browse("FEmusic_charts") }
        homeFeed(charts,curated.await()) { id -> optional { browse(id) } }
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
            YouTubeSection.Videos -> "EgWKAQIQAWoKEAkQBRAKEAMQBA%3D%3D"
            YouTubeSection.Songs -> "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
            YouTubeSection.Albums -> "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
            YouTubeSection.Artists -> "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"
            YouTubeSection.Playlists -> "EgeKAQQoAEABagoQAxAEEAoQCRAF"
            else -> error("Expected a search filter")
        }
        val result = request("search",JSONObject().put("query",value).put("params",filter))
        if (section == YouTubeSection.All) {
            val extra = if (result.songs.isNotEmpty() && result.songs.all { it.video })
                optional { search(YouTubeSection.Songs,value) }.songs else emptyList()
            return result.copy(songs = songFirst(result.songs,extra))
        }
        return if (section == YouTubeSection.Videos) YouTubePage(result.songs
            .filter { it.durationMs in 1..1_800_000L }
            .map { it.copy(video = true, videoId = it.youtubeId.orEmpty()) })
        else result
    }

    private suspend fun request(path: String, body: JSONObject) = runInterruptible(Dispatchers.IO) {
        parseCatalog(musicRequest(path,body))
    }
}

internal fun songFirst(results: List<RyoTrack>, extra: List<RyoTrack>) =
    (results + extra).sortedBy { it.video }.distinctBy { it.id }

internal suspend fun homeFeed(charts: YouTubePage,feed: YouTubePage,
                              browse: suspend (String) -> YouTubePage): YouTubePage {
    val shelves = feed.shelves.take(1) + charts.shelves + feed.shelves.drop(1)
    val lists = charts.shelves.flatMap { it.cards }.filter { it.id.startsWith("VL") }
    val primary = lists.firstOrNull { it.title.startsWith("Daily Top") }
        ?: lists.firstOrNull { it.title.startsWith("Trending") } ?: lists.firstOrNull()
    val alternatives = feed.shelves.mapNotNull { shelf -> shelf.cards.firstOrNull { it.id.startsWith("VL") } }
    val backups = (alternatives.take(2) + lists.filter { it != primary } +
        shelves.flatMap { it.cards }.filter { it.id.startsWith("VL") || it.album })
    val options = (listOfNotNull(primary) + backups).distinctBy { it.id }.take(4)
    for (card in options) {
        if (card != primary && (feed.songs.isNotEmpty() || charts.songs.isNotEmpty())) break
        val songs = browse(card.id).songs
        if (songs.isNotEmpty()) return YouTubePage(songs,shelves,card.title)
    }
    val page = YouTubePage(feed.songs.ifEmpty { charts.songs },shelves,tr("Quick picks"))
    if (page.empty) throw IOException("No music feed")
    return page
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

internal suspend fun allSongs(first: YouTubePage, next: suspend (String) -> YouTubePage): List<RyoTrack> {
    val songs = first.songs.toMutableList()
    val seen = hashSetOf<String>()
    var cursor = first.continuation
    while (cursor != null) {
        if (!seen.add(cursor) || seen.size > 100) throw IOException("Playlist did not finish")
        val page = next(cursor)
        if (page.empty && page.continuation == null) throw IOException("Playlist page unavailable")
        songs.addAll(page.songs)
        cursor = page.continuation
    }
    return songs.distinctBy { it.id }
}

internal fun playlistId(url: String): String? {
    val parsed = runCatching { URI(url.trim().takeIf { it.length <= 2048 } ?: return null) }.getOrNull() ?: return null
    val link = youtubeLink(url) ?: return null
    if (link.first == YouTubeSection.Collection) return link.second
    val list = parsed.rawQuery?.split('&')?.firstOrNull { it.startsWith("list=") }?.substringAfter('=') ?: return null
    return "VL$list".takeIf { collectionId.matches(it) }
}

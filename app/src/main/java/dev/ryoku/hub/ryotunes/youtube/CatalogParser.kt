package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.ui.*
import org.json.JSONArray
import org.json.JSONObject

internal val video = Regex("[a-zA-Z0-9_-]{11}")
internal val collectionId = Regex("(?:UC|MPRE|VL)[a-zA-Z0-9_-]{3,150}")

private fun JSONArray?.rows() = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }
private fun JSONObject?.text() = this?.optJSONArray("runs").rows().joinToString("") { it.optString("text") }
    .ifBlank { this?.optString("simpleText").orEmpty() }.trim().take(256)
private fun JSONObject.cover() = (optJSONObject("thumbnail") ?: optJSONObject("thumbnailRenderer"))
    ?.let { it.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail") ?: it }
    ?.optJSONArray("thumbnails").rows().maxByOrNull { it.optInt("width") }?.optString("url").orEmpty()
    .takeIf { it.startsWith("https://") && it.length <= 2048 }.orEmpty()
private fun JSONObject.columns() = optJSONArray("flexColumns").rows().map {
    it.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
}
private fun JSONObject.browseId() = optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
    ?.optString("browseId").orEmpty()

private fun JSONObject.card(): YouTubeCard? {
    if (has("playlistItemData") || has("videoId")) return null
    val columns = columns()
    val label = optJSONObject("title") ?: columns.firstOrNull()
    val id = browseId().ifBlank { label?.optJSONArray("runs")?.optJSONObject(0)?.browseId().orEmpty() }
        .takeIf(collectionId::matches) ?: return null
    val title = label.text()
    if (title.isBlank()) return null
    val subtitle = (optJSONObject("subtitle") ?: columns.getOrNull(1)).text()
        .removePrefix("Album • ").removePrefix("Single • ").removePrefix("Artist • ")
    return YouTubeCard(id,title,subtitle,cover())
}

private val playbackTime = Regex("""(?:\d{1,3}:){1,2}\d{2}""")

private fun JSONObject.song(header: JSONObject?, artist: String = ""): RyoTrack? {
    val id = optJSONObject("playlistItemData")?.optString("videoId")?.takeIf(video::matches)
        ?: optString("videoId").takeIf(video::matches)
        ?: optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf(video::matches)
        ?: optJSONObject("onTap")?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf(video::matches)
        ?: return null
    if (optString("musicItemRendererDisplayPolicy").endsWith("GREY_OUT")) return null
    val columns = columns()
    val name = (optJSONObject("title") ?: columns.firstOrNull()).text()
    if (name.isBlank()) return null
    val runs = (optJSONObject("longBylineText") ?: optJSONObject("subtitle") ?: columns.getOrNull(1))?.optJSONArray("runs").rows()
    val by = runs.firstOrNull { it.browseId().startsWith("UC") }?.optString("text")
        ?: runs.map { it.optString("text").trim() }.firstOrNull {
            it.any(Char::isLetterOrDigit) && it !in listOf("Song","Video","Single") &&
                !it.endsWith(" plays") && !it.endsWith(" views") && !playbackTime.matches(it)
        } ?: artist
    val time = optJSONObject("lengthText").text().ifBlank {
        optJSONArray("fixedColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
            ?.optJSONObject("text").text()
    }.ifBlank { runs.lastOrNull()?.optString("text").orEmpty() }
    val seconds = if (playbackTime.matches(time))
        time.split(':').fold(0L) { total,t -> total * 60 + t.toLong() } else 0L
    val album = runs.firstOrNull { it.browseId().startsWith("MPRE") }
    val link = "https://music.youtube.com/watch?v=$id"
    return RyoTrack("youtube:$id",link,name,by.ifBlank { header?.optJSONObject("straplineTextOne").text() },
        album = album?.optString("text") ?: header?.optJSONObject("title").text(),
        art = cover().ifBlank { header?.cover().orEmpty() }.ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
        durationMs = seconds * 1000,link = link)
}

internal fun parseCatalog(root: JSONObject): YouTubePage {
    var top: YouTubeCard? = null
    val tracks = mutableListOf<RyoTrack>()
    val shelves = mutableListOf<YouTubeShelf>()
    val cards = mutableListOf<YouTubeCard>()
    val header = root.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")
        ?.optJSONArray("tabs")?.optJSONObject(0)?.optJSONObject("tabRenderer")?.optJSONObject("content")
        ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.optJSONObject(0)
        ?.optJSONObject("musicResponsiveHeaderRenderer")?.takeIf {
            it.optJSONObject("subtitle").text().substringBefore(" • ") in listOf("Album","EP","Single")
        }

    fun read(value: Any?, into: MutableList<YouTubeCard>, depth: Int, artist: String = "") {
        if (depth > 36) return
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) read(value.opt(i),into,depth+1,artist)
            is JSONObject -> for (name in value.keys()) {
                when (name) {
                    "musicResponsiveListItemRenderer", "musicTwoRowItemRenderer", "playlistPanelVideoRenderer" -> {
                        val row = value.optJSONObject(name) ?: continue
                        val card = row.card()
                        if (card != null) into.add(card)
                        else row.song(header,artist)?.let { tracks.add(it) }
                    }
                    "musicCardShelfRenderer" -> {
                        val row = value.optJSONObject(name) ?: continue
                        top = row.card()
                        if (top == null) row.song(header)?.let { tracks.add(it) }
                        read(row.optJSONArray("contents"),into,depth+1,top?.takeIf { it.artist }?.title.orEmpty())
                    }
                    "musicCarouselShelfRenderer" -> {
                        val shelf = value.optJSONObject(name) ?: continue
                        val title = shelf.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                            ?.optJSONObject("title").text()
                        val items = mutableListOf<YouTubeCard>()
                        read(shelf.optJSONArray("contents"),items,depth+1)
                        if (items.isNotEmpty()) shelves.add(YouTubeShelf(title,items.distinctBy { it.id }))
                    }
                    "contents", "content", "tabs", "tabRenderer", "sectionListRenderer", "musicShelfRenderer", "itemSectionRenderer",
                    "musicPlaylistShelfRenderer", "gridRenderer", "items", "singleColumnBrowseResultsRenderer",
                    "twoColumnBrowseResultsRenderer", "secondaryContents", "tabbedSearchResultsRenderer",
                    "singleColumnMusicWatchNextResultsRenderer", "tabbedRenderer", "watchNextTabbedResultsRenderer",
                    "musicQueueRenderer", "playlistPanelRenderer", "playlistPanelVideoWrapperRenderer", "primaryRenderer" ->
                        read(value.opt(name),into,depth+1)
                }
            }
        }
    }
    read(root,cards,0)
    val related = cards.distinctBy { it.id }.filterNot { it.id == top?.id }
    if (related.isNotEmpty()) shelves.add(YouTubeShelf("",related))
    return YouTubePage(tracks.distinctBy { it.id },shelves,top = top)
}

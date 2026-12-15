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

private fun JSONObject.albumLink(): String? {
    val id = browseId()
    if (id.startsWith("MPRE") || id.startsWith("VLOLAK")) return id
    val type = optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        ?.optJSONObject("browseEndpointContextSupportedConfigs")?.optJSONObject("browseEndpointMusicConfig")
        ?.optString("pageType")
    return id.takeIf { type == "MUSIC_PAGE_TYPE_ALBUM" && it.isNotBlank() }
}

private fun JSONObject.menuLink(icon: String) = optJSONObject("menu")?.optJSONObject("menuRenderer")
    ?.optJSONArray("items").rows().firstNotNullOfOrNull {
        val item = it.optJSONObject("menuNavigationItemRenderer")
        item?.takeIf { row -> row.optJSONObject("icon")?.optString("iconType") == icon }
            ?.browseId()?.takeIf(collectionId::matches)
    }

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

private fun JSONObject.videoType(): String {
    val endpoint = optJSONObject("overlay")?.optJSONObject("musicItemThumbnailOverlayRenderer")
        ?.optJSONObject("content")?.optJSONObject("musicPlayButtonRenderer")?.optJSONObject("playNavigationEndpoint")
        ?: optJSONObject("navigationEndpoint")
    return endpoint?.optJSONObject("watchEndpoint")?.optJSONObject("watchEndpointMusicSupportedConfigs")
        ?.optJSONObject("watchEndpointMusicConfig")?.optString("musicVideoType").orEmpty()
}

private fun JSONObject.song(header: JSONObject?, artist: YouTubeCard? = null): RyoTrack? {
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
    val credits = runs + columns.drop(1).flatMap { it?.optJSONArray("runs").rows() } +
        header?.optJSONObject("straplineTextOne")?.optJSONArray("runs").rows()
    val channel = credits.firstOrNull { it.browseId().startsWith("UC") }
    val by = channel?.optString("text")
        ?: runs.map { it.optString("text").trim() }.firstOrNull {
            it.any(Char::isLetterOrDigit) && it !in listOf("Song","Video","Single") &&
                !it.endsWith(" plays") && !it.endsWith(" views") && !playbackTime.matches(it)
        } ?: artist?.title.orEmpty()
    val time = optJSONObject("lengthText").text().ifBlank {
        optJSONArray("fixedColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
            ?.optJSONObject("text").text()
    }.ifBlank {
        columns.drop(1).asReversed().firstNotNullOfOrNull { it.text().takeIf(playbackTime::matches) }.orEmpty()
    }.ifBlank { runs.lastOrNull()?.optString("text").orEmpty() }
    val seconds = if (playbackTime.matches(time))
        time.split(':').fold(0L) { total,t -> total * 60 + t.toLong() } else 0L
    val isVideo = videoType() in listOf("MUSIC_VIDEO_TYPE_UGC","MUSIC_VIDEO_TYPE_OMV") ||
        runs.firstOrNull()?.optString("text") == "Video"
    if (isVideo && seconds !in 1L..1_800L) return null
    val album = credits.firstOrNull { it.albumLink() != null }
    val albumKey = album?.albumLink() ?: menuLink("ALBUM")
    val plainAlbum = if (!isVideo && album == null && albumKey != null) {
        val parts = columns.getOrNull(1).text().split(" • ")
        parts.indexOf(by).takeIf { it >= 0 }?.let { parts.getOrNull(it + 1) }?.takeUnless {
            it == by || it.endsWith(" plays") || it.endsWith(" views") || playbackTime.matches(it)
        }
    } else null
    val link = "https://music.youtube.com/watch?v=$id"
    return RyoTrack("youtube:$id",link,name,by.ifBlank { header?.optJSONObject("straplineTextOne").text() },
        album = album?.optString("text") ?: plainAlbum ?: header?.optJSONObject("title").text(),
        albumId = albumKey.orEmpty(), artistId = channel?.browseId() ?: menuLink("ARTIST") ?: artist?.id.orEmpty(),
        art = header?.cover().orEmpty().ifBlank { cover() }.ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
        durationMs = seconds * 1000,link = link, video = isVideo, videoId = if (isVideo) id else "")
}

internal fun parseCatalog(root: JSONObject): YouTubePage {
    var top: YouTubeCard? = null
    val tracks = mutableListOf<RyoTrack>()
    val shelves = mutableListOf<YouTubeShelf>()
    val cards = mutableListOf<YouTubeCard>()
    var continuation: String? = null
    val title = root.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")
        ?.optJSONArray("tabs")?.optJSONObject(0)?.optJSONObject("tabRenderer")?.optJSONObject("content")
        ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.optJSONObject(0)
        ?.optJSONObject("musicResponsiveHeaderRenderer")
    val header = title?.takeIf {
            it.optJSONObject("subtitle").text().substringBefore(" • ") in listOf("Album","EP","Single")
        }

    fun read(value: Any?, into: MutableList<YouTubeCard>, depth: Int, artist: YouTubeCard? = null) {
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
                        read(row.optJSONArray("contents"),into,depth+1,top?.takeIf { it.artist })
                    }
                    "musicCarouselShelfRenderer" -> {
                        val shelf = value.optJSONObject(name) ?: continue
                        val title = shelf.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                            ?.optJSONObject("title").text()
                        val items = mutableListOf<YouTubeCard>()
                        read(shelf.optJSONArray("contents"),items,depth+1)
                        if (items.isNotEmpty()) shelves.add(YouTubeShelf(title,items.distinctBy { it.id }))
                    }
                    "continuationItemRenderer" -> continuation = value.optJSONObject(name)
                        ?.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")
                        ?.optString("token")?.takeIf { it.length in 1..16384 }
                    "onResponseReceivedActions", "appendContinuationItemsAction", "continuationItems",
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
    return YouTubePage(tracks.distinctBy { it.id },shelves,title?.optJSONObject("title").text(),
        top = top,continuation = continuation)
}

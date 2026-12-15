package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.library.library
import dev.ryoku.hub.ui.*
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.time.Duration
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal class YouTubeAccessExpired : IOException()

internal suspend fun authorizedLibrary(token: String, renew: suspend (String) -> String?,
                                       read: suspend (String) -> YouTubeLibrary): YouTubeLibrary {
    return try { read(token) }
    catch (error: YouTubeAccessExpired) { read(renew(token) ?: throw error) }
}

private val accountListId = Regex("[A-Za-z0-9_-]{3,150}")

internal fun libraryUrl(shelf: Shelf, playlist: String?, cursor: String?): URL {
    val path = when {
        shelf == Shelf.Liked && playlist == null ->
            "videos?myRating=like&part=snippet,contentDetails&fields=nextPageToken,items(id,snippet(title,channelTitle),contentDetails(duration))"
        shelf == Shelf.Playlists && playlist == null ->
            "playlists?mine=true&part=snippet,contentDetails&fields=nextPageToken,items(id,snippet(title,thumbnails),contentDetails(itemCount))"
        shelf == Shelf.Playlists && playlist != null && accountListId.matches(playlist) ->
            "playlistItems?playlistId=$playlist&part=snippet&fields=nextPageToken,items(snippet(title,videoOwnerChannelTitle,resourceId(videoId)))"
        else -> error("Invalid library section")
    }
    val page = cursor?.let { "&pageToken=" + URLEncoder.encode(it,"UTF-8") }.orEmpty()
    return URL("https://youtube.googleapis.com/youtube/v3/$path&maxResults=50$page")
}

internal fun youtubeLibrary(token: String,shelf: Shelf,playlist: String?,cursor: String?): YouTubeLibrary {
    val connection = libraryUrl(shelf,playlist,cursor).openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 10000
        connection.useCaches = false
        connection.setRequestProperty("Authorization","Bearer $token")
        when (connection.responseCode) {
            200 -> return parseLibrary(connection.inputStream.bufferedReader().use { JSONObject(it.readText()) },
                shelf == Shelf.Playlists && playlist == null)
            401,403 -> {
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw libraryFailure(connection.responseCode,body)
            }
            else -> throw IOException("YouTube library unavailable")
        }
    } finally { connection.disconnect() }
}

internal fun libraryFailure(status: Int,body: String): Exception {
    val error = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
    val reason = error?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")
    val details = error?.optJSONArray("details")
    val disabled = (0 until (details?.length() ?: 0)).any { details?.optJSONObject(it)?.optString("reason") == "SERVICE_DISABLED" }
    return YouTubeLibraryDenied(when {
        reason == "youtubeSignupRequired" -> "Create a YouTube channel for this Google account or switch accounts."
        reason == "accessNotConfigured" || disabled -> "Ryoku Hub needs the YouTube Data API enabled in Google Cloud."
        reason == "quotaExceeded" || reason == "dailyLimitExceeded" -> "YouTube’s daily request limit was reached. Try again tomorrow."
        reason == "unsupportedSupervisedAccount" -> "This account doesn’t allow YouTube access. Switch accounts to continue."
        reason == "insufficientPermissions" -> "Allow read access to your YouTube library when you choose your account."
        status == 401 -> return YouTubeAccessExpired()
        else -> "YouTube didn’t grant access to this library."
    })
}

private fun song(id: String,title: String,artist: String,ms: Long): RyoTrack? {
    if (!video.matches(id) || title.isBlank() || title == "Private video" || title == "Deleted video") return null
    val link = "https://music.youtube.com/watch?v=$id"
    return RyoTrack("youtube:$id",link,title.take(256),artist.removeSuffix(" - Topic").take(256),
        art = "https://i.ytimg.com/vi/$id/hqdefault.jpg",durationMs = ms.coerceAtLeast(0),link = link)
}

private fun countLabel(n: Int) = when (n) {
    -1 -> "Playlist"
    1 -> "1 track"
    else -> "$n tracks"
}

internal fun parseLibrary(response: JSONObject,lists: Boolean): YouTubeLibrary {
    val songs = mutableListOf<RyoTrack>()
    val playlists = mutableListOf<YouTubeCard>()
    val items = response.optJSONArray("items") ?: return YouTubeLibrary()
    for (i in 0 until items.length()) {
        val item = items.getJSONObject(i)
        val snippet = item.optJSONObject("snippet") ?: continue
        val title = snippet.optString("title")
        val details = item.optJSONObject("contentDetails")
        if (lists) {
            val id = item.optString("id").takeIf(accountListId::matches) ?: continue
            val cover = snippet.optJSONObject("thumbnails")?.optJSONObject("high")?.optString("url").orEmpty()
            playlists.add(YouTubeCard(id,title,countLabel(details?.optInt("itemCount",-1) ?: -1),cover))
        } else {
            val id = snippet.optJSONObject("resourceId")?.optString("videoId") ?: item.optString("id")
            val artist = snippet.optString("videoOwnerChannelTitle",snippet.optString("channelTitle"))
            val duration = details?.optString("duration")?.let {
                runCatching { Duration.parse(it).toMillis() }.getOrNull()
            }
            song(id,title,artist,duration ?: 0L)?.let(songs::add)
        }
    }
    return YouTubeLibrary(songs,playlists,response.optString("nextPageToken").takeIf { it.isNotBlank() })
}

internal fun desktopLibrary(response: JSONObject,offset: Int): YouTubeLibrary {
    val items = response.library()
    val rows = response.optJSONArray("items") ?: return YouTubeLibrary()
    val songs = items.mapIndexedNotNull { index,item ->
        if (item.playlist) null else song(rows.getJSONObject(index).optString("youtubeId"),
            item.title,item.artist,item.durationMs)
    }
    val lists = items.filter { it.playlist }.map { YouTubeCard(it.id,it.title,countLabel(it.count),"") }
    val next = if (items.isNotEmpty() && response.optBoolean("more")) (offset + items.size).toString() else null
    return YouTubeLibrary(songs,lists,next)
}

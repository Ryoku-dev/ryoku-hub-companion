package dev.ryoku.hub.ryotunes.youtube

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

@OptIn(UnstableApi::class)
internal suspend fun videoSource(id: String, item: MediaItem): MediaSource = runInterruptible(Dispatchers.IO) {
    val streams = songs.cachedVideo(id) ?: resolveVideo(id)
    val watch = item.buildUpon().setUri("https://music.youtube.com/watch?v=$id").build()
    val picture = ProgressiveMediaSource.Factory {
        SongDataSource(streams.picture) { _,stale -> resolveVideo(id,stale).picture }
    }.createMediaSource(watch)
    val sound = streams.sound ?: return@runInterruptible picture
    val audio = ProgressiveMediaSource.Factory { SongDataSource(sound) }.createMediaSource(watch)
    MergingMediaSource(true,true,picture,audio)
}

internal data class VideoStreams(val picture: PlaybackStream, val sound: PlaybackStream?)

internal fun resolveVideo(
    id: String,
    stale: PlaybackStream? = null,
    rangeSize: (String) -> Long = ::rangeSize,
    get: (String, MusicClient) -> JSONObject = ::playerRequest
): VideoStreams = resolveStream(id,stale,get) { response,client ->
    if (response.optJSONObject("playabilityStatus")?.optString("status") != "OK") throw SongUnavailable()
    val data = response.videoData(id) ?: throw SongUnavailable()
    val audio = response.audioStream()?.copy(client = client)
    if (audio != null) {
        val picture = data.optJSONArray("adaptiveFormats")?.picture(stale)
        if (picture != null) return@resolveStream VideoStreams(picture.copy(client = client),audio)
    }
    data.optJSONArray("formats")?.picture(stale,rangeSize)?.let { VideoStreams(it.copy(client = client),null) }
}

private fun JSONObject.videoData(id: String): JSONObject? {
    val details = optJSONObject("videoDetails") ?: return null
    if (details.optString("videoId") != id || details.optLong("lengthSeconds") !in 1L..1_800L ||
        details.optBoolean("isLive") || details.optBoolean("isLiveContent") || details.optBoolean("isPrivate")) return null
    return optJSONObject("streamingData")?.takeUnless { it.has("drmFamilies") || it.has("licenseInfos") }
}

internal fun JSONObject.companionPicture(id: String, sound: PlaybackStream) =
    videoData(id)?.optJSONArray("adaptiveFormats")?.picture(null)?.copy(client = sound.client)

private fun JSONArray.picture(stale: PlaybackStream?, combinedSize: ((String) -> Long)? = null): PlaybackStream? {
    var best: PlaybackStream? = null
    var resolution = 0
    for (i in 0 until length()) {
        val format = optJSONObject(i) ?: continue
        val height = minOf(format.optInt("height"),format.optInt("width",Int.MAX_VALUE))
        if (height !in 1..720 || height < resolution) continue
        val type = format.optString("mimeType")
        val mime = type.substringBefore(';')
        when (mime) {
            "video/mp4" -> if ("avc1" !in type || combinedSize != null && "mp4a" !in type) continue
            "video/webm" -> if ("vp9" !in type || combinedSize != null || height == resolution) continue
            else -> continue
        }
        val itag = format.optInt("itag")
        if (itag <= 0 || stale != null && itag != stale.itag) continue
        val url = format.playbackUrl() ?: continue
        val size = if (combinedSize != null && !format.has("contentLength")) combinedSize(url)
            else format.optLong("contentLength")
        val stream = PlaybackStream(url,size,itag,mime)
        if (size <= 0 || stale != null && !stale.sameFormat(stream)) continue
        best = stream
        resolution = height
    }
    return best
}

private fun rangeSize(url: String): Long {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 4500
        connection.readTimeout = 7000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Range","bytes=0-0")
        if (connection.responseCode != 206) throw SongUnavailable()
        return connection.getHeaderField("Content-Range")?.removePrefix("bytes 0-0/")?.toLongOrNull()
            ?: throw SongUnavailable()
    } finally { connection.disconnect() }
}

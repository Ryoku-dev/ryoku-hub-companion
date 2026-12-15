package dev.ryoku.hub.ryotunes.youtube

import org.json.JSONObject
import org.json.JSONException
import java.io.IOException
import java.net.URI

internal class SongUnavailable : IOException("YouTube Music can’t play this track")

internal data class AudioStream(val uri: String,val size: Long)

internal fun resolveSong(watchUrl: String): AudioStream {
    val id = watchUrl.removePrefix("https://music.youtube.com/watch?v=")
    if (id == watchUrl || !id.matches(Regex("[A-Za-z0-9_-]{11}"))) throw SongUnavailable()
    try {
        return musicRequest("player",JSONObject().put("videoId",id),player = true).audioStream()
            ?: throw SongUnavailable()
    } catch (_: JSONException) { throw SongUnavailable() }
}

internal fun JSONObject.audioStream(): AudioStream? {
    if (optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
    val formats = optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return null
    return (0 until formats.length()).mapNotNull { i ->
        val item = formats.optJSONObject(i) ?: return@mapNotNull null
        if (item.optLong("contentLength") <= 0) return@mapNotNull null
        if (item.has("drmFamilies") || item.has("audioTrack") &&
            item.optJSONObject("audioTrack")?.optBoolean("audioIsDefault") != true) return@mapNotNull null
        val type = item.optString("mimeType").substringBefore(';')
        if (type != "audio/mp4" && type != "audio/webm") return@mapNotNull null
        val uri = runCatching { URI(item.getString("url")) }.getOrNull() ?: return@mapNotNull null
        if (uri.scheme != "https" || uri.rawAuthority != uri.host || uri.host?.endsWith(".googlevideo.com") != true ||
            uri.path != "/videoplayback") return@mapNotNull null
        item
    }.maxWithOrNull(compareBy<JSONObject> { it.optInt("itag") == 140 }.thenBy { it.optInt("bitrate") })
        ?.let { AudioStream(it.getString("url"),it.getLong("contentLength")) }
}

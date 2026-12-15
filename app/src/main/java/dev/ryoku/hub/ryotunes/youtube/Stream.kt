package dev.ryoku.hub.ryotunes.youtube

import org.json.JSONObject
import org.json.JSONException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI

internal class SongUnavailable : IOException("YouTube Music can’t play this track")

internal data class AudioStream(
    val uri: String, val size: Long, val itag: Int = 140, val mime: String = "audio/mp4",
    val client: MusicClient = MusicClient.VISIONOS
) {
    fun sameFormat(other: AudioStream) = itag == other.itag && size == other.size && mime == other.mime
}

internal val songs = SongResolver { id,client -> musicRequest("player",JSONObject().put("videoId",id),client) }

internal class SongResolver(
    private val now: () -> Long = System::currentTimeMillis,
    private val get: (String, MusicClient) -> JSONObject
) {
    private data class Cached(val stream: AudioStream, val expires: Long)
    private val cache = LinkedHashMap<String,Cached>(16,.75f,true)

    fun resolve(watchUrl: String, stale: AudioStream? = null): AudioStream {
        val id = watchUrl.removePrefix("https://music.youtube.com/watch?v=")
        if (id == watchUrl || !video.matches(id)) throw SongUnavailable()
        synchronized(cache) {
            val hit = cache[id]
            if (hit != null && now() < hit.expires && hit.stream !== stale &&
                (stale == null || hit.stream.sameFormat(stale))) return hit.stream
            if (hit?.stream === stale) cache.remove(id)
        }
        val order = MusicClient.entries.sortedBy { it == stale?.client }
        var failure: IOException? = null
        for (client in order) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val response = try { get(id,client) }
            catch (e: IOException) {
                if (e is InterruptedIOException && e !is SocketTimeoutException) throw e
                failure = e
                continue
            } catch (_: JSONException) { continue }
            val status = response.optJSONObject("playabilityStatus")?.optString("status")
            if (status in setOf("LOGIN_REQUIRED","AGE_CHECK_REQUIRED","CONTENT_CHECK_REQUIRED")) throw SongUnavailable()
            val stream = response.audioStream()?.copy(client = client) ?: continue
            // A seek must read the same file that Media3 used to build its sample index.
            if (stale != null && !stale.sameFormat(stream)) continue
            val lifetime = response.optJSONObject("streamingData")?.optLong("expiresInSeconds",900L) ?: 900L
            synchronized(cache) {
                cache[id] = Cached(stream,now() + (lifetime.coerceIn(30,900) - 30) * 1000L)
                if (cache.size > 32) cache.remove(cache.keys.first())
            }
            return stream
        }
        throw failure ?: SongUnavailable()
    }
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
        ?.let { AudioStream(it.getString("url"),it.getLong("contentLength"),it.optInt("itag"),
            it.getString("mimeType").substringBefore(';')) }
}

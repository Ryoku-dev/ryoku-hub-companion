package dev.ryoku.hub.ryotunes.youtube

import org.json.JSONObject
import org.json.JSONException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI

internal class SongUnavailable(val requiresConfirmation: Boolean = false) : IOException("YouTube Music can’t play this track")

internal data class PlaybackStream(
    val uri: String, val size: Long, val itag: Int = 140, val mime: String = "audio/mp4",
    val client: MusicClient = MusicClient.VISIONOS
) {
    fun sameFormat(other: PlaybackStream) = itag == other.itag && size == other.size && mime == other.mime
}

internal fun playerRequest(id: String, client: MusicClient) =
    musicRequest("player",JSONObject().put("videoId",id),client)

internal fun <T : Any> resolveStream(
    id: String,
    stale: PlaybackStream?,
    get: (String, MusicClient) -> JSONObject,
    select: (JSONObject, MusicClient) -> T?
): T {
    if (!video.matches(id)) throw SongUnavailable()
    var failure: IOException? = null
    for (client in MusicClient.entries.sortedBy { it == stale?.client }) {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        val response = try { get(id,client) }
        catch (e: IOException) {
            if (e is InterruptedIOException && e !is SocketTimeoutException) throw e
            failure = e
            continue
        } catch (_: JSONException) { continue }
        val status = response.optJSONObject("playabilityStatus")?.optString("status")
        if (status in setOf("LOGIN_REQUIRED","AGE_CHECK_REQUIRED","CONTENT_CHECK_REQUIRED"))
            throw SongUnavailable(requiresConfirmation = true)
        select(response,client)?.let { return it }
    }
    throw failure ?: SongUnavailable()
}

internal val songs = SongResolver(get = ::playerRequest)

internal class SongResolver(
    private val now: () -> Long = System::currentTimeMillis,
    private val get: (String, MusicClient) -> JSONObject
) {
    private data class Cached(val stream: PlaybackStream, val picture: PlaybackStream?, val expires: Long)
    private val cache = LinkedHashMap<String,Cached>(16,.75f,true)

    fun cachedVideo(id: String): VideoStreams? = synchronized(cache) {
        val hit = cache[id] ?: return null
        if (now() >= hit.expires) return null
        VideoStreams(hit.picture ?: return null, hit.stream)
    }

    fun resolve(watchUrl: String, stale: PlaybackStream? = null): PlaybackStream {
        val id = watchUrl.removePrefix("https://music.youtube.com/watch?v=")
        if (id == watchUrl) throw SongUnavailable()
        synchronized(cache) {
            val hit = cache[id]
            if (hit != null && now() < hit.expires && hit.stream !== stale &&
                (stale == null || hit.stream.sameFormat(stale))) return hit.stream
            if (hit?.stream === stale) cache.remove(id)
        }
        return resolveStream(id,stale,get) { response,client ->
            val stream = response.audioStream()?.copy(client = client) ?: return@resolveStream null
            // A seek must read the same file that Media3 used to build its sample index.
            if (stale != null && !stale.sameFormat(stream)) return@resolveStream null
            val lifetime = response.optJSONObject("streamingData")?.optLong("expiresInSeconds",900L) ?: 900L
            val picture = response.companionPicture(id,stream)
            synchronized(cache) {
                cache[id] = Cached(stream,picture,now() + (lifetime.coerceIn(30,900) - 30) * 1000L)
                if (cache.size > 32) cache.remove(cache.keys.first())
            }
            stream
        }
    }
}

internal fun JSONObject.playbackUrl(): String? {
    if (has("drmFamilies") || has("signatureCipher") || has("cipher")) return null
    val uri = runCatching { URI(getString("url")) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.rawAuthority != uri.host || uri.host?.endsWith(".googlevideo.com") != true ||
        uri.rawPath != "/videoplayback" || uri.fragment != null) return null
    return uri.toString()
}

internal fun JSONObject.audioStream(): PlaybackStream? {
    if (optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
    val formats = optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return null
    return (0 until formats.length()).mapNotNull { i ->
        val item = formats.optJSONObject(i) ?: return@mapNotNull null
        if (item.optLong("contentLength") <= 0) return@mapNotNull null
        if (item.has("audioTrack") &&
            item.optJSONObject("audioTrack")?.optBoolean("audioIsDefault") != true) return@mapNotNull null
        val type = item.optString("mimeType").substringBefore(';')
        if (type != "audio/mp4" && type != "audio/webm") return@mapNotNull null
        item.takeIf { it.playbackUrl() != null }
    }.maxWithOrNull(compareBy<JSONObject> { it.optInt("itag") == 140 }.thenBy { it.optInt("bitrate") })
        ?.let { PlaybackStream(it.getString("url"),it.getLong("contentLength"),it.optInt("itag"),
            it.getString("mimeType").substringBefore(';')) }
}

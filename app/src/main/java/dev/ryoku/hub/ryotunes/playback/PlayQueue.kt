package dev.ryoku.hub.ryotunes.playback

import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.youtubeUrl
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

internal fun RyoTrack.playable(): Boolean = runCatching {
    if (uri.startsWith("ryoku-preview:")) return@runCatching desktopPreview(uri)?.second == id.removePrefix("ryoku:") && id.startsWith("ryoku:")
    val source = URI(uri)
    if (id.startsWith("youtube:")) return@runCatching uri == youtubeUrl ||
        downloaded && source.authority == "media" && source.query == null && source.fragment == null &&
            source.path.matches(Regex("/external(?:_primary)?/audio/media/[0-9]+"))
    if (online) source.scheme.equals("https", true) && !source.host.isNullOrBlank() && source.userInfo == null
    else source.scheme == "content" && !source.authority.isNullOrBlank()
}.getOrDefault(false)

internal fun RyoTrack.toTrackJson() = JSONObject().apply {
    put("id", id)
    put("uri", uri)
    put("title", title)
    put("artist", artist)
    put("album", album)
    put("albumId", albumId)
    put("art", art)
    put("duration", durationMs)
    put("added", added)
    put("number", trackNumber)
    put("genre", genre)
    put("folder", folder)
    put("year", year)
    put("radio", radio)
    put("original", original)
    put("link", link)
    put("artistId", artistId)
    put("video", video)
    put("videoId", videoId)
}

internal fun JSONObject.toRyoTrack() = RyoTrack(
    id = getString("id"), uri = getString("uri"), title = getString("title"),
    artist = optString("artist"), album = optString("album"), albumId = optString("albumId"),
    art = optString("art"), durationMs = optLong("duration"), added = optLong("added"),
    trackNumber = optInt("number"), genre = optString("genre"), folder = optString("folder"),
    year = optInt("year"), radio = optBoolean("radio"), original = optString("original"), link = optString("link"),
    artistId = optString("artistId"), video = optBoolean("video"), videoId = optString("videoId")
)

// The player keeps source indices. Every action from the UI uses the displayed order.
internal class PlayQueue(val tracks: List<RyoTrack> = emptyList(), val order: List<Int>? = null) {
    val visible = order?.map(tracks::get) ?: tracks
    private val inverse = order?.let { IntArray(it.size).apply {
        it.forEachIndexed { index, source -> this[source] = index }
    } }

    fun source(index: Int) = order?.get(index) ?: index
    fun index(source: Int) = inverse?.get(source) ?: source

    fun offline(files: List<RyoTrack>): PlayQueue {
        val saved = files.filter { it.downloaded }.associateBy { it.id }
        if (saved.isEmpty()) return this
        return PlayQueue(tracks.map { saved[it.id] ?: it },order)
    }

    fun shuffled(first: Int? = null): PlayQueue {
        val indices = tracks.indices.toMutableList()
        if (first != null) indices.removeAt(first)
        indices.shuffle()
        if (first != null) indices.add(0, first)
        return PlayQueue(tracks, indices)
    }

    fun add(at: Int, songs: List<RyoTrack>): PlayQueue {
        if (order == null) return PlayQueue(tracks.toMutableList().apply { addAll(at, songs) })
        val appended = tracks + songs
        return PlayQueue(appended, order.toMutableList().apply { addAll(at, (tracks.size until appended.size).toList()) })
    }

    fun move(from: Int, to: Int): PlayQueue {
        fun <T> List<T>.move() = toMutableList().apply { add(to, removeAt(from)) }
        return if (order == null) PlayQueue(tracks.move()) else PlayQueue(tracks, order.move())
    }

    fun remove(index: Int): PlayQueue {
        val removed = source(index)
        return PlayQueue(tracks.toMutableList().apply { removeAt(removed) }, order?.mapNotNull {
            when {
                it == removed -> null
                it > removed -> it - 1
                else -> it
            }
        })
    }

    fun encode(): String = JSONObject().apply {
        put("tracks", JSONArray().apply {
            for (t in tracks) put(t.toTrackJson())
        })
        order?.let { put("order", JSONArray(it)) }
    }.toString()

    companion object {
        fun decode(data: String): PlayQueue {
            val json = JSONObject(data)
            val items = json.getJSONArray("tracks")
            val tracks = List(items.length()) { i ->
                items.getJSONObject(i).toRyoTrack().also { require(it.playable()) }
            }
            val order = json.optJSONArray("order")?.let { array ->
                require(array.length() == tracks.size)
                List(array.length(), array::getInt).also {
                    require(it.all { n -> n in tracks.indices } && it.distinct().size == tracks.size)
                }
            }
            return PlayQueue(tracks, order)
        }
    }
}

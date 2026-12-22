package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ryotunes.playback.playable
import dev.ryoku.hub.ryotunes.audiusStream
import dev.ryoku.hub.ryotunes.playback.toRyoTrack
import dev.ryoku.hub.ryotunes.playback.toTrackJson
import dev.ryoku.hub.ui.RyoLibrary
import dev.ryoku.hub.ui.RyoPlaylist
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.youtubeUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class ScannedPlaylist(val id: String, val name: String, val tracks: List<String>)

internal fun playlistTreePrefix(tree: String) =
    "m3u:" + UUID.nameUUIDFromBytes(tree.encodeToByteArray()) + ":"

internal fun scannedPlaylistId(tree: String, document: String) =
    playlistTreePrefix(tree) + UUID.nameUUIDFromBytes(document.encodeToByteArray())

internal data class LibraryRecords(
    val likes: Set<String> = emptySet(),
    val playlists: List<RyoPlaylist> = emptyList(),
    val recent: List<String> = emptyList(),
    val plays: Map<String, Int> = emptyMap(),
    val online: List<RyoTrack> = emptyList()
) {
    fun like(id: String) = copy(likes = if (id in likes) likes - id else likes + id)

    fun played(id: String) = copy(
        recent = (listOf(id) + (recent - id)).take(100),
        plays = plays + (id to (plays.getOrDefault(id, 0) + 1))
    )

    fun create(name: String, ids: List<String>): LibraryRecords {
        if (name.isBlank()) return this
        val playlist = RyoPlaylist(UUID.randomUUID().toString(), name.trim(), ids.distinct())
        return copy(playlists = playlists + playlist)
    }

    fun scanTree(tree: String, lists: List<ScannedPlaylist>, ignored: Set<String>): LibraryRecords {
        val prefix = playlistTreePrefix(tree)
        val incoming = lists.filterNot { it.id in ignored }
        val ids = incoming.mapTo(hashSetOf()) { it.id }
        var next = copy(playlists = playlists.filterNot { it.id.startsWith(prefix) && it.id !in ids })
        for (list in incoming) {
            val tracks = list.tracks.distinct()
            if (next.playlists.any { it.id == list.id }) next = next.edit(list.id) { copy(tracks = tracks) }
            else next = next.copy(playlists = next.playlists + RyoPlaylist(list.id, list.name, tracks))
        }
        return next
    }

    fun forgetTree(tree: String): LibraryRecords {
        val prefix = playlistTreePrefix(tree)
        return copy(playlists = playlists.filterNot { it.id.startsWith(prefix) })
    }

    fun edit(id: String, change: RyoPlaylist.() -> RyoPlaylist?) =
        copy(playlists = playlists.mapNotNull { if (it.id == id) it.change() else it })

    fun remember(tracks: List<RyoTrack>): LibraryRecords {
        // Likes and playlists should survive removing a downloaded copy.
        val streams = tracks.map { track ->
            if (!track.downloaded) track else {
                val uri = track.youtubeUrl ?: audiusStream(track.id.substringAfter("audius:","")) ?: return@map track
                track.copy(uri = uri,folder = "",added = 0)
            }
        }.filter { it.online && it.playable() }
        if (streams.isEmpty() && online.isEmpty()) return this
        val saved = likes + plays.keys + playlists.flatMap { it.tracks }
        return copy(online = (streams + online).distinctBy { it.id }.filter { it.id in saved })
    }

    fun publish(previous: RyoLibrary, local: List<RyoTrack>, hidden: Set<String> = emptySet()): RyoLibrary {
        val tracks = if (online.isEmpty()) local else (local + online.filterNot { it.id in hidden }).distinctBy { it.id }
        val available = tracks.mapTo(HashSet()) { it.id }
        return previous.copy(
            tracks = tracks,
            likes = likes.intersect(available),
            playlists = playlists.map { list ->
                list.copy(tracks = list.tracks.filter(available::contains))
            },
            recent = recent.filter(available::contains),
            plays = plays.filterKeys(available::contains),
            loading = false
        )
    }

    fun encode(): String = JSONObject()
        .put("likes", JSONArray(likes))
        .put("recent", JSONArray(recent))
        .put("plays", JSONObject(plays))
        .put("playlists", JSONArray(playlists.map {
            JSONObject().put("id", it.id).put("name", it.name).put("tracks", JSONArray(it.tracks))
        }))
        .put("online", JSONArray(online.map(RyoTrack::toTrackJson))).toString()

    companion object {
        fun decode(value: String?): LibraryRecords {
            if (value.isNullOrEmpty()) return LibraryRecords()
            val json = JSONObject(value)
            val plays = json.optJSONObject("plays") ?: JSONObject()
            return LibraryRecords(
                json.strings("likes").toSet(),
                json.objects("playlists").map {
                    RyoPlaylist(it.getString("id"), it.getString("name"), it.strings("tracks"))
                }.filterNot { it.id.startsWith("tree:") },
                json.strings("recent"),
                plays.keys().asSequence().associateWith(plays::getInt),
                json.objects("online").map(JSONObject::toRyoTrack).filter { it.online && it.playable() }
            )
        }

        private fun JSONObject.strings(key: String) = (optJSONArray(key) ?: JSONArray()).let {
            List(it.length(), it::getString)
        }

        private fun JSONObject.objects(key: String) = (optJSONArray(key) ?: JSONArray()).let {
            List(it.length(), it::getJSONObject)
        }
    }
}

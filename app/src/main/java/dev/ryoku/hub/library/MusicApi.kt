package dev.ryoku.hub.library

import dev.ryoku.hub.link.Bridge
import dev.ryoku.hub.ui.*
import org.json.JSONObject

internal val musicId = Regex("[A-Za-z0-9_-]{1,192}")

internal fun musicPath(shelf: Shelf, playlist: String?, offset: Int): String {
    require(offset >= 0)
    if (playlist == null) return "music/${shelf.name.lowercase()}?offset=$offset"
    require(shelf == Shelf.Playlists && musicId.matches(playlist))
    return "music/playlist?offset=$offset&id=$playlist"
}

internal fun JSONObject.library(): List<MusicItem> {
    val rows = optJSONArray("items") ?: return emptyList()
    return List(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        val kind = row.getString("kind")
        require(kind == "playlist" || kind == "track")
        val playlist = kind == "playlist"
        MusicItem(
            row.getString("id").also { require(musicId.matches(it)) },
            row.optString("title").ifBlank { if (playlist) "Untitled playlist" else "Untitled track" },
            row.optString("artist"), row.coverId(), row.optLong("durationMs").coerceAtLeast(0),
            playlist, row.optInt("count", -1)
        )
    }
}

private fun JSONObject.coverId() = optString("art").takeIf(musicId::matches).orEmpty()

internal fun JSONObject.nowPlaying(): NowPlaying? {
    val title = optString("title").takeIf { it.isNotBlank() } ?: return null
    val duration = optLong("durationMs").coerceAtLeast(0)
    return NowPlaying(optString("id"), title, optString("artist"), coverId(), optBoolean("playing"),
        optLong("positionMs").coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE), duration,
        volume = (opt("volume") as? Number)?.toDouble()?.takeIf { it in 0.0..100.0 && it % 1.0 == 0.0 }?.toInt())
}

internal fun JSONObject.bands(): FloatArray {
    val values = optJSONArray("levels") ?: return floatArrayOf()
    return FloatArray(values.length().coerceAtMost(128)) { i ->
        values.optDouble(i, 0.0).takeIf(Double::isFinite)?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f
    }
}

internal suspend fun Bridge.playback(event: MusicEvent) {
    val body = JSONObject()
    val action = when (event) {
        is MusicEvent.Choose -> {
            require(!event.item.playlist && musicId.matches(event.item.id))
            json("music/play", body.put("id", event.item.id))
            return
        }
        MusicEvent.Previous -> "previous"
        MusicEvent.Next -> "next"
        MusicEvent.Toggle -> "playPause"
        is MusicEvent.Volume -> {
            require(event.percent in 0..100)
            body.put("value",event.percent)
            "volume"
        }
        is MusicEvent.Seek -> {
            body.put("value", event.positionMs.coerceAtLeast(0))
            "seek"
        }
        else -> error("Not a player action")
    }
    json("music/control", body.put("action", action))
}

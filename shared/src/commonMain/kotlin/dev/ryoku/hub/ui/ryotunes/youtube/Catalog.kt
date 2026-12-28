package dev.ryoku.hub.ui

class InvalidYouTubeLink : IllegalArgumentException()

enum class YouTubeSection { Home, All, Songs, Videos, Albums, Artists, Playlists, Collection, Radio }

data class YouTubeCard(val id: String, val title: String, val subtitle: String, val cover: String) {
    val artist get() = id.startsWith("UC")
    val album get() = id.startsWith("MPRE")
    val artwork get() = RyoTrack("cover:$id","",title,art = cover)
}

data class YouTubeShelf(val title: String, val cards: List<YouTubeCard>)

data class YouTubeLibrary(
    val songs: List<RyoTrack> = emptyList(),
    val playlists: List<YouTubeCard> = emptyList(),
    val next: String? = null
) {
    suspend fun allSongs(load: suspend (String) -> YouTubeLibrary): List<RyoTrack> {
        val items = songs.toMutableList()
        val seen = mutableSetOf<String>()
        var cursor = next
        while (cursor != null) {
            check(seen.add(cursor))
            val page = load(cursor)
            items.addAll(page.songs)
            cursor = page.next
        }
        return items.distinctBy { it.id }
    }
}
data class YouTubePage(
    val songs: List<RyoTrack> = emptyList(), val shelves: List<YouTubeShelf> = emptyList(),
    val heading: String = "", val top: YouTubeCard? = null,
    val continuation: String? = null
) {
    val empty get() = top == null && songs.isEmpty() && shelves.isEmpty()
}

private val youtubeIdPattern = Regex("[A-Za-z0-9_-]{11}")
val RyoTrack.youtubeId: String? get() = id.takeIf { it.startsWith("youtube:") }
    ?.removePrefix("youtube:")?.takeIf(youtubeIdPattern::matches)
val RyoTrack.youtubeUrl: String? get() = youtubeId?.let { "https://music.youtube.com/watch?v=$it" }

package dev.ryoku.hub.ui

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

class YouTubeLibraryDenied(val reason: String) : Exception(reason)

enum class GoogleAccess { Available, UpdateRequired, Missing, Unregistered }

interface YouTubeAccount {
    val channelTitle: String?
    val session: Int
    val signedIn get() = session != 0
    val authorizing: Boolean
    val message: String?
    val desktop: Computer?
    val google: GoogleAccess
    val canOpenDesktop: Boolean
    fun openDesktop(computer: Computer)
    fun restore()
    fun signIn()
    fun signOut()
    suspend fun library(computer: Computer?, shelf: Shelf, playlist: String?, cursor: String?): YouTubeLibrary
}

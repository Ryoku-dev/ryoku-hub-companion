package dev.ryoku.hub.ui

data class YouTubeLibrary(
    val songs: List<RyoTrack> = emptyList(),
    val playlists: List<YouTubeCard> = emptyList(),
    val next: String? = null
)

class YouTubeLibraryDenied : Exception()

interface YouTubeAccount {
    val signedIn: Boolean
    val authorizing: Boolean
    val message: String?
    val desktop: Computer?
    fun restore()
    fun signIn()
    fun signOut()
    suspend fun library(computer: Computer?, shelf: Shelf, playlist: String?, cursor: String?): YouTubeLibrary
}

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf

internal enum class RyoShelf {
    Songs, Downloads, Albums, Artists, Lists, Folders, Genres, Liked, Recent, Top, Added, Search, Explore;
    val label get() = when (this) {
        Songs -> tr("Songs")
        Downloads -> tr("Downloads")
        Albums -> tr("Albums")
        Artists -> tr("Artists")
        Lists -> tr("Playlists")
        Folders -> tr("Folders")
        Genres -> tr("Genres")
        Liked -> tr("Liked songs")
        Recent -> tr("Recently played")
        Top -> tr("Most played")
        Added -> tr("Recently added")
        Search -> tr("Search")
        Explore -> tr("Live radio")
    }
    val allLabel get() = when (this) {
        Songs -> tr("All songs")
        Downloads -> tr("All downloads")
        Albums -> tr("All albums")
        Artists -> tr("All artists")
        Lists -> tr("All playlists")
        Folders -> tr("All folders")
        Genres -> tr("All genres")
        Liked -> tr("All liked songs")
        Recent -> tr("All recently played")
        Top -> tr("All most played")
        Added -> tr("All recently added")
        Search -> tr("All search")
        Explore -> tr("All live radio")
    }
    val filterLabel get() = when (this) {
        Songs -> tr("Filter songs")
        Downloads -> tr("Filter downloads")
        Albums -> tr("Filter albums")
        Artists -> tr("Filter artists")
        Lists -> tr("Filter playlists")
        Folders -> tr("Filter folders")
        Genres -> tr("Filter genres")
        Liked -> tr("Filter liked songs")
        Recent -> tr("Filter recently played")
        Top -> tr("Filter most played")
        Added -> tr("Filter recently added")
        Search -> tr("Filter search")
        Explore -> tr("Filter live radio")
    }
}
internal enum class RyoOrder {
    Original, Title, Artist, Latest, Length;
    val label get() = when (this) {
        Original -> tr("Default order")
        Title -> tr("Song title")
        Artist -> tr("Artist")
        Latest -> tr("Recently added")
        Length -> tr("Longest first")
    }
}

internal fun songCount(n: Int) = if (n == 1) tr("1 song") else trf("%d songs",n)

internal fun RyoTrack.byline() = artist.ifBlank {
    album.ifBlank { if (radio) tr("Live radio") else if (youtubeId != null) "YouTube Music" else if (online) "Audius" else tr("Unknown artist") }
}

internal data class RyoGroup(val id: String, val title: String, val songs: List<RyoTrack>)

internal class RyoIndex(private val data: RyoLibrary) {
    fun matches(other: RyoLibrary) = data.tracks === other.tracks && data.likes === other.likes &&
        data.plays === other.plays && data.playlists === other.playlists && data.recent === other.recent

    private val all = data.tracks.associateBy { it.id }
    fun preferSaved(song: RyoTrack) = all[song.id]?.takeIf { it.downloaded } ?: song
    fun artTrack(song: RyoTrack) = all[song.id]?.takeIf { it.uri == song.uri } ?: song
    val local = data.tracks.filterNot { it.online }
    val newest = local.sortedByDescending { it.added }
    val liked = data.likes.mapNotNull(all::get).reversed()
    val recent = data.recent.mapNotNull(all::get)
    val top = data.plays.entries.sortedByDescending { it.value }.mapNotNull { all[it.key] }
    val playlists = data.playlists.map { RyoGroup(it.id,it.name,it.tracks.mapNotNull(all::get)) }
    val albums = groupsBy({ it.albumId.ifBlank { it.album } }, tr("Unknown album")).map { album ->
        album.copy(title = album.songs.first().album.ifBlank { tr("Unknown album") },
            songs = album.songs.sortedBy { it.trackNumber })
    }.sortedBy { it.title.lowercase() }
    val artists = groupsBy({ it.artist }, tr("Unknown artist"))
    val genres = groupsBy({ it.genre }, tr("Other"))
    val folders = groupsBy({ it.folder }, tr("Other files")) {
        it.substringAfter(':').substringAfterLast('/').ifBlank { it.substringBefore(':') }
    }

    private fun groupsBy(value: (RyoTrack) -> String, fallback: String, title: (String) -> String = { it }) =
        local.groupBy(value).map { (id,tracks) ->
        RyoGroup(id.ifBlank { "\u0000" },title(id).ifBlank { fallback },tracks)
    }.sortedBy { it.title.lowercase() }

    fun groups(shelf: RyoShelf) = when (shelf) {
        RyoShelf.Albums -> albums
        RyoShelf.Artists -> artists
        RyoShelf.Lists -> playlists
        RyoShelf.Genres -> genres
        RyoShelf.Folders -> folders
        else -> null
    }

    fun songs(shelf: RyoShelf) = when (shelf) {
        RyoShelf.Liked -> liked
        RyoShelf.Recent -> recent
        RyoShelf.Added -> newest
        RyoShelf.Downloads -> newest.filter { it.downloaded }
        RyoShelf.Top -> top
        RyoShelf.Search -> data.tracks
        else -> local
    }
}

internal fun List<RyoTrack>.results(query: String, order: RyoOrder): List<RyoTrack> {
    val terms = query.trim().split(' ').filter(String::isNotEmpty)
    val matches = if (terms.isEmpty()) this else filter { song ->
        terms.all { term -> song.title.contains(term,true) || song.artist.contains(term,true) ||
            song.album.contains(term,true) || song.genre.contains(term,true) || song.folder.contains(term,true) }
    }
    return when (order) {
        RyoOrder.Original -> matches
        RyoOrder.Title -> matches.sortedBy { it.title.lowercase() }
        RyoOrder.Artist -> matches.sortedBy { it.byline().lowercase() }
        RyoOrder.Latest -> matches.sortedByDescending { it.added }
        RyoOrder.Length -> matches.sortedByDescending { it.durationMs }
    }
}

internal fun keepFilter(query: String, count: Int, threshold: Int) = query.isNotEmpty() || count >= threshold

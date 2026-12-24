package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal data class MusicDestination(
    val query: String, val section: YouTubeSection = YouTubeSection.All, val card: YouTubeCard? = null,
    val local: RyoShelf? = null
)

internal fun RyoSession.browseArtist(song: RyoTrack) {
    val name = song.artist
    if (name.isBlank()) return
    val card = song.artistId.takeIf { it.startsWith("UC") }?.let { YouTubeCard(it,name,"","") }
    val local = sheets.index.artists.find { it.id == name }?.takeIf { song.youtubeId == null }
    sheets.destination = MusicDestination(name, YouTubeSection.Artists, card, local?.let { RyoShelf.Artists })
    closePlayer()
}

internal fun RyoSession.browseAlbum(song: RyoTrack) {
    val id = song.albumId.ifBlank { song.album }
    val local = sheets.index.albums.find { it.id == id }?.takeIf { song.youtubeId == null }
    val card = song.albumId.takeIf { it.startsWith("MPRE") || it.startsWith("VLOLAK") }?.let { YouTubeCard(it,song.album,song.artist,song.art) }
    sheets.destination = if (local != null) MusicDestination(id,local = RyoShelf.Albums)
        else MusicDestination("${song.album} ${song.artist}".trim(), YouTubeSection.Albums,card)
    closePlayer()
}

@Composable
internal fun PlaylistImport(a: RyoSession) {
    var link by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var tracks by remember { mutableStateOf(emptyList<RyoTrack>()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val id = a.playlistId(link)
    fun dismiss() { a.sheets.importing = false }
    AlertDialog(onDismissRequest = ::dismiss, shape = form.shape(form.dialog),
        title = { Text(tr("Add playlist by link")) },text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(link,{
                    link = it.take(2048)
                    error = null
                    tracks = emptyList()
                }, label = { Text(tr("YouTube playlist link")) },shape = form.action,enabled = !loading,
                    singleLine = true,isError = link.isNotBlank() && id == null)
                if (link.isNotBlank() && id == null) Text(tr("Use a YouTube or YouTube Music playlist link."),color = colors.error)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (tracks.isNotEmpty()) {
                    OutlinedTextField(name,{ name = it.take(100) },label = { Text(tr("Playlist name")) },
                        shape = form.action,singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PlaylistSleeve(name,tracks,a,Modifier.width(88.dp),record = true)
                        Text(songCount(tracks.size),color = colors.onSurfaceVariant)
                    }
                }
                error?.let { Text(it,color = colors.error) }
            }
        },dismissButton = { TextButton(::dismiss) { Text(tr("Cancel")) } },
        confirmButton = {
            Button({
                if (tracks.isNotEmpty()) {
                    a.create(name.trim(),tracks)
                    dismiss()
                    a.sheets.message = trf("Added %s to Playlists",name.trim())
                } else if (id != null) scope.launch {
                    loading = true
                    error = null
                    try {
                        val first = a.youtube(YouTubeSection.Collection,id)
                        val songs = if (first.continuation == null) first.songs else a.youtubeCollection(id)
                        ensureActive()
                        if (songs.isEmpty()) error = tr("No playable songs. Check that the playlist is public or unlisted.")
                        else {
                            name = first.heading.ifBlank { tr("YouTube playlist") }.take(100)
                            tracks = songs
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = tr("Couldn’t reach the playlist. Try again.") }
                    finally { loading = false }
                }
            }, enabled = !loading && id != null && (tracks.isEmpty() || name.isNotBlank()),
                shape = form.action) { Text(if (tracks.isEmpty()) tr("Preview") else tr("Add playlist")) }
        })
}

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class DesktopSong(val entry: MusicItem, val playable: RyoTrack?)
data class DesktopShelf(val items: List<DesktopSong>, val next: Int?)

internal fun DesktopShelf.asLibrary() = YouTubeLibrary(
    items.mapNotNull { it.playable },
    items.filter { it.entry.playlist }.map { row ->
        val entry = row.entry
        YouTubeCard(entry.id,entry.title,if (entry.count >= 0) songCount(entry.count) else "","")
    },
    next?.toString()
)

private class ShelfBrowser {
    var page by mutableStateOf(DesktopShelf(emptyList(),null))
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    suspend fun load(offset: Int, fetch: suspend () -> DesktopShelf) {
        if (loading) return
        loading = true
        failed = false
        try {
            val result = fetch()
            page = if (offset == 0) result else result.copy(items = (page.items + result.items).distinctBy { it.entry.id })
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopLibrarySection(a: RyoSession, data: RyoLibrary, active: String?) {
    val library = a.desktopLibrary
    val pc = library.computer
    val note = if (pc == null) tr("Browse your desktop music here")
        else libraryNote(pc.name,library.reachable,library.musicAccess,library.locked,library.removed)
    if (pc == null || note != null) {
        Panel { Item(icons.Computer,pc?.name ?: tr("Connect RyoTunes"),note.orEmpty(),a::connectDevices) }
        return
    }
    val likes = remember(pc) { ShelfBrowser() }
    val lists = remember(pc) { ShelfBrowser() }
    var revision by remember { mutableIntStateOf(0) }
    var selected by remember(pc) { mutableStateOf<Shelf?>(null) }
    var playlist by remember(pc) { mutableStateOf<MusicItem?>(null) }
    val songs = remember(playlist) { ShelfBrowser() }
    val scope = rememberCoroutineScope()
    suspend fun request(target: ShelfBrowser, offset: Int) {
        val kind = if (target == likes) Shelf.Liked else Shelf.Playlists
        val id = if (target == songs) playlist?.id else null
        target.load(offset) { library.shelf(pc,kind,id,offset) }
    }
    LaunchedEffect(pc,revision) {
        launch { request(likes,0) }
        launch { request(lists,0) }
    }
    LaunchedEffect(playlist) { if (playlist != null) request(songs,0) }
    Column {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Icon(icons.Computer,null,tint = colors.primary)
            Text(pc.name,Modifier.weight(1f).padding(horizontal=10.dp),style = type.titleLarge,
                maxLines = 1,overflow = TextOverflow.Ellipsis)
            if (likes.loading || lists.loading) CircularProgressIndicator(Modifier.padding(13.dp).size(22.dp),strokeWidth = 2.dp)
            else IconButton({ revision++ }) { Icon(icons.Refresh,tr("Sync desktop library")) }
        }
        if (likes.failed && lists.failed) {
            Text(tr("Couldn’t load your library. Check your connection and retry."),style = type.bodyMedium,color = colors.onSurfaceVariant)
            if (library.canOpenDesktop) TextButton({ library.openDesktop(pc) }) { Text(tr("Open RyoTunes on PC")) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (kind in listOf(Shelf.Liked,Shelf.Playlists)) {
                val source = if (kind == Shelf.Liked) likes else lists
                val icon = if (kind == Shelf.Liked) icons.Favorite else icons.LibraryMusic
                Surface({ selected = kind },Modifier.weight(1f),shape = form.panel,
                    color = if (kind==Shelf.Liked) colors.primaryContainer else colors.surfaceContainerHigh) {
                    Column(Modifier.padding(15.dp),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(icon,null,Modifier.size(25.dp))
                        Text(if (kind==Shelf.Liked) tr("Liked songs") else tr("Playlists"),style = type.titleMedium)
                        Text(source.page.items.firstOrNull()?.entry?.title ?: when {
                            source.failed -> tr("Tap to retry")
                            source.loading -> tr("Syncing…")
                            else -> tr("Empty on desktop")
                        },style = type.bodySmall,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    val kind = selected ?: return
    val current = if (playlist != null) songs else if (kind == Shelf.Liked) likes else lists
    val items = current.page.items
    val playable = remember(items) { items.mapNotNull { it.playable } }
    fun dismiss() { selected = null; playlist = null }
    LaunchedEffect(current) { if (current.failed) request(current,0) }
    ModalBottomSheet(onDismissRequest = ::dismiss,shape = form.shape(form.dialog),containerColor = colors.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment = Alignment.CenterVertically) {
            if (playlist != null) IconButton({ playlist = null }) { Icon(icons.ChevronLeft,tr("All playlists")) }
            Text(playlist?.title ?: if (kind == Shelf.Liked) tr("Liked songs") else tr("Playlists"),
                Modifier.weight(1f).padding(horizontal=6.dp),style=type.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (playable.isNotEmpty() || current.page.next != null) {
                val playlistId = playlist?.id
                val first = current.page
                IconButton({
                    a.sheets.downloads = DownloadRequest(playable) {
                        first.asLibrary().allSongs { offset ->
                            library.shelf(pc,kind,playlistId,offset.toInt()).asLibrary()
                        }
                    }
                    dismiss()
                }) { Icon(icons.CloudDownload,tr("Download playable songs on this phone")) }
            }
            if (playable.isNotEmpty()) FilledTonalIconButton({ a.listen(playable); dismiss() }) {
                Icon(icons.PlayArrow,tr("Play on phone"))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false),contentPadding = PaddingValues(vertical=14.dp)) {
            itemsIndexed(items) { _, row ->
                when {
                    row.entry.playlist -> {
                        val entry = row.entry
                        val detail = entry.artist.ifBlank { if (entry.count >= 0) songCount(entry.count) else "" }
                        ResultRow(YouTubeCard(entry.id,entry.title,detail,""),a) { playlist = entry }
                    }
                    row.playable != null -> SongRow(row.playable,data,a,active) {
                        a.listen(playable,playable.indexOf(row.playable))
                    }
                    else -> Item(icons.Computer,row.entry.title,trf("Play on %s",pc.name),{
                        library.playOnDesktop(pc,row.entry)
                        dismiss()
                    })
                }
            }
            item {
                val next = current.page.next
                when {
                    current.loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(18.dp))
                    current.failed -> Item(icons.Refresh,tr("Couldn’t sync"),trf("Check RyoTunes on %s. Tap to retry.",pc.name),{
                        scope.launch { request(current,0) }
                    })
                    next != null -> Item(icons.ExpandMore,tr("Load more"),action = { scope.launch { request(current,next) } })
                    items.isEmpty() -> Text(tr("Nothing here yet"),Modifier.padding(20.dp),style = type.bodyLarge)
                }
            }
        }
    }
}

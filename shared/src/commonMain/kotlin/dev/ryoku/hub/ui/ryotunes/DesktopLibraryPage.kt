package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import dev.ryoku.hub.Pc
import dev.ryoku.hub.trf

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopLibraryPage(a: RyoSession,data: RyoLibrary,active: String?,close: () -> Unit) {
    val library = a.desktopLibrary
    val desktop = library.computer?.takeIf { library.musicAccess }
    var playlist by remember(desktop) { mutableStateOf<YouTubeCard?>(null) }
    var shelf by remember(desktop) { mutableStateOf(Shelf.Liked) }
    fun back() {
        if (playlist != null) playlist = null else close()
    }
    BackHandler(!a.sheets.expanded,{ back() })
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Header(playlist?.title ?: desktop?.name ?: tr("Library on your computer"),::back)
        }
        if (desktop == null) {
            Panel {
                val pc = library.computer
                Item(icons.Computer,pc?.name ?: tr("Connect a desktop"),
                    if (pc == null) trf("Pair with Ryoku, then turn on %s.",Pc.music)
                    else libraryNote(pc.name,library.reachable,library.musicAccess,library.locked,library.removed).orEmpty(),a::connectDevices)
            }
            return@Column
        }
        if (playlist == null) Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically) {
            FilterChip(shelf == Shelf.Liked,{ shelf = Shelf.Liked },{ Text(tr("Liked")) },shape = form.action)
            FilterChip(shelf == Shelf.Playlists,{ shelf = Shelf.Playlists },{ Text(tr("Playlists")) },shape = form.action)
        }
        key(desktop,shelf) {
            LibraryRows(a,data,active,desktop,shelf,playlist) { playlist = it }
        }
    }
}

@Composable
private fun LibraryRows(a: RyoSession,data: RyoLibrary,active: String?,computer: Computer,
                        shelf: Shelf,playlist: YouTubeCard?,open: (YouTubeCard) -> Unit) {
    val pages = remember { mutableStateMapOf<String,YouTubeLibrary>() }
    val key = playlist?.let { "list-" + it.id } ?: shelf.name
    val page = pages[key]
    var cursor by remember(key) { mutableStateOf<String?>(null) }
    var retry by remember(key) { mutableIntStateOf(0) }
    var loading by remember(key) { mutableStateOf(page == null) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    LaunchedEffect(key,cursor,retry) {
        if (page != null && cursor == null) return@LaunchedEffect
        loading = true
        error = null
        try {
            val next = a.desktopLibrary.shelf(computer,shelf,playlist?.id,cursor?.toIntOrNull() ?: 0).asLibrary()
            ensureActive()
            pages[key] = if (page == null) next else YouTubeLibrary(
                (page.songs + next.songs).distinctBy { it.id },
                (page.playlists + next.playlists).distinctBy { it.id },next.next)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = tr("Couldn’t load your library. Check your connection and retry.") }
        loading = false
    }
    val state = key(key) { rememberLazyListState() }
    LazyColumn(Modifier.fillMaxSize(),state = state,contentPadding = PaddingValues(bottom = 18.dp)) {
        if (page != null) {
            if (playlist != null && page.songs.isNotEmpty()) item {
                CollectionHeader(playlist,page.songs,a,loadAll = {
                    page.allSongs { next ->
                        a.desktopLibrary.shelf(computer,shelf,playlist.id,next.toIntOrNull() ?: 0).asLibrary()
                    }
                })
            }
            itemsIndexed(page.songs,key = { i,s -> "$i-" + s.id }) { i,s ->
                SongRow(s,data,a,active) { a.listen(page.songs,i) }
            }
            items(page.playlists,key = { it.id }) { ResultRow(it,a,open) }
            if (page.songs.isEmpty() && page.playlists.isEmpty() && page.next == null) item {
                Text(if (shelf == Shelf.Playlists && playlist == null) tr("No playlists yet.") else tr("No YouTube tracks here yet."),
                    Modifier.padding(18.dp),color = colors.onSurfaceVariant)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(28.dp),strokeWidth = 3.dp)
                    error != null -> Column(Modifier.fillMaxWidth()) {
                        Text(error.orEmpty(),color = colors.onSurfaceVariant)
                        Row {
                            if (a.desktopLibrary.canOpenDesktop)
                                TextButton({ a.desktopLibrary.openDesktop(computer) }) { Text(tr("Open RyoTunes on PC")) }
                            TextButton({ retry++ }) { Text(tr("Retry")) }
                        }
                    }
                    page?.next != null -> TextButton({ cursor = page.next }) { Text(tr("Show more")) }
                }
            }
        }
    }
}

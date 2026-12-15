package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AccountPage(a: RyoSession,data: RyoLibrary,active: String?,close: () -> Unit) {
    val account = a.youtubeAccount
    LaunchedEffect(account) { account.restore() }
    val desktop = account.desktop
    val useDesktop = !account.signedIn && account.google in listOf(GoogleAccess.Missing,GoogleAccess.Unregistered)
    var computer by remember(desktop,useDesktop) { mutableStateOf(desktop.takeIf { useDesktop }) }
    var playlist by remember(computer,account.signedIn) { mutableStateOf<YouTubeCard?>(null) }
    var shelf by remember(computer,account.signedIn) { mutableStateOf(Shelf.Liked) }
    fun back() {
        if (playlist != null) playlist = null else if (computer != null) computer = null else close()
    }
    BackHandler(!a.sheets.expanded,::back)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Header(playlist?.title ?: computer?.name ?: "YouTube account",::back) {
                if (account.signedIn && playlist == null && computer == null) {
                    TextButton(account::signOut) { Text("Sign out") }
                }
            }
        }
        if (!account.signedIn && computer == null) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(icons.LibraryMusic,null,Modifier.size(50.dp),tint = colors.primary)
                Text("Your YouTube library",style = type.headlineMedium)
                Text("Listen to your likes and playlists on this phone. RyoTunes only requests read access.",
                    style = type.bodyLarge,color = colors.onSurfaceVariant)
                if (account.google != GoogleAccess.Missing) Button(account::signIn,Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    enabled = !account.authorizing,shape = form.action) {
                    if (account.authorizing) CircularProgressIndicator(Modifier.size(20.dp),strokeWidth = 2.dp)
                    else Text(when (account.google) {
                        GoogleAccess.UpdateRequired -> "Update Google Play services"
                        GoogleAccess.Unregistered -> "Retry Google sign-in"
                        else -> "Sign in to YouTube"
                    })
                }
                account.message?.let { Text(it,style = type.bodyMedium,color = colors.onSurfaceVariant) }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("From Ryoku",style = type.titleLarge)
                Text(if (desktop == null) "Connect a desktop with RyoTunes enabled in Super + K to listen to its YouTube tracks."
                    else "Play the YouTube tracks in your desktop likes and playlists without signing in here.",
                    style = type.bodyMedium,color = colors.onSurfaceVariant)
                OutlinedButton({ if (desktop != null) computer = desktop else a.connectDevices() },
                    Modifier.fillMaxWidth().heightIn(min = 50.dp),shape = form.action,enabled = !account.authorizing) {
                    Icon(icons.Computer,null)
                    Text(desktop?.let { "Use " + it.name } ?: "Connect a desktop",Modifier.padding(start = 9.dp),
                        maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
            }
            return@Column
        }
        if (playlist == null && computer != null && useDesktop) {
            Text("Using your desktop library. " + account.message.orEmpty(),
                Modifier.padding(horizontal = 18.dp,vertical = 6.dp),style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        if (playlist == null) Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically) {
            FilterChip(shelf == Shelf.Liked,{ shelf = Shelf.Liked },{ Text("Likes") },shape = form.action)
            FilterChip(shelf == Shelf.Playlists,{ shelf = Shelf.Playlists },{ Text("Playlists") },shape = form.action)
            if (desktop != null && computer == null) {
                Spacer(Modifier.weight(1f))
                IconButton({ computer = desktop }) { Icon(icons.Computer,"Use desktop library") }
            }
        }
        key(computer,account.signedIn) {
            LibraryRows(a,data,active,computer,shelf,playlist) { playlist = it }
        }
    }
}

@Composable
private fun LibraryRows(a: RyoSession,data: RyoLibrary,active: String?,computer: Computer?,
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
            val next = a.youtubeAccount.library(computer,shelf,playlist?.id,cursor)
            ensureActive()
            pages[key] = if (page == null) next else YouTubeLibrary(
                (page.songs + next.songs).distinctBy { it.id },
                (page.playlists + next.playlists).distinctBy { it.id },next.next)
        } catch (e: CancellationException) { throw e }
        catch (e: YouTubeLibraryDenied) { error = e.reason }
        catch (_: Exception) { error = if (computer != null) "Open RyoTunes on ${computer.name}, select YouTube Music and sign in there. Then retry."
            else "Couldn’t load your YouTube library." }
        loading = false
    }
    val state = key(key) { rememberLazyListState() }
    LazyColumn(Modifier.fillMaxSize(),state = state,contentPadding = PaddingValues(bottom = 18.dp)) {
        if (page != null) {
            if (playlist != null && page.songs.isNotEmpty()) item {
                CollectionHeader(playlist,page.songs,a,loadAll = {
                    page.allSongs { next -> a.youtubeAccount.library(computer,shelf,playlist.id,next) }
                })
            }
            itemsIndexed(page.songs,key = { i,s -> "$i-" + s.id }) { i,s ->
                SongRow(s,data,a,active) { a.listen(page.songs,i) }
            }
            items(page.playlists,key = { it.id }) { ResultRow(it,a,open) }
            if (page.songs.isEmpty() && page.playlists.isEmpty() && page.next == null) item {
                Text(if (shelf == Shelf.Playlists && playlist == null) "No playlists yet." else "No YouTube tracks here yet.",
                    Modifier.padding(18.dp),color = colors.onSurfaceVariant)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(28.dp),strokeWidth = 3.dp)
                    error != null -> {
                        Text(error.orEmpty(),color = colors.onSurfaceVariant)
                        Row {
                            if (computer != null && a.youtubeAccount.canOpenDesktop)
                                TextButton({ a.youtubeAccount.openDesktop(computer) }) { Text("Open RyoTunes on PC") }
                            TextButton({ retry++ }) { Text("Retry") }
                        }
                    }
                    page?.next != null -> TextButton({ cursor = page.next }) { Text("Show more") }
                }
            }
        }
    }
}

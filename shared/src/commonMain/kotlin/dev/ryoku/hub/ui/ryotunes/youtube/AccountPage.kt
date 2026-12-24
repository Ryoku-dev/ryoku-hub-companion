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
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AccountPage(a: RyoSession,data: RyoLibrary,active: String?,close: () -> Unit) {
    val account = a.youtubeAccount
    LaunchedEffect(account) { account.restore() }
    val desktop = account.desktop
    var computer by remember(desktop) { mutableStateOf<Computer?>(null) }
    var playlist by remember(computer,account.session) { mutableStateOf<YouTubeCard?>(null) }
    var shelf by remember(computer,account.session) { mutableStateOf(Shelf.Liked) }
    fun back() {
        if (playlist != null) playlist = null else if (computer != null) computer = null else close()
    }
    BackHandler(!a.sheets.expanded,::back)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Header(playlist?.title ?: computer?.name ?: tr("YouTube account"),::back) {
                if (account.signedIn && playlist == null && computer == null) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        if (account.authorizing) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp),strokeWidth = 2.dp)
                        else IconButton({ menu = true }) { Icon(icons.MoreVert,tr("Account options")) }
                        DropdownMenu(menu,{ menu = false }) {
                            DropdownMenuItem({ Text(tr("Switch account")) },{ menu = false; account.signIn() })
                            DropdownMenuItem({ Text(tr("Sign out")) },{ menu = false; account.signOut() })
                        }
                    }
                }
            }
        }
        if (!account.signedIn && computer == null) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp,vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Panel {
                    Item(icons.AccountCircle,tr("On this phone"),tr("Give RyoTunes read access to your YouTube likes and playlists."))
                    account.message?.let { Text(it,Modifier.padding(horizontal = 16.dp),style = type.bodyMedium,color = colors.onSurfaceVariant) }
                    Button(account::signIn,Modifier.padding(16.dp).fillMaxWidth().heightIn(min = 50.dp),
                        enabled = !account.authorizing,shape = form.action) {
                        if (account.authorizing) CircularProgressIndicator(Modifier.size(20.dp),strokeWidth = 2.dp)
                        else Text(when (account.google) {
                            GoogleAccess.Missing -> tr("Check Play services again")
                            GoogleAccess.UpdateRequired -> tr("Update Google Play services")
                            GoogleAccess.Unregistered -> tr("Retry Google sign-in")
                            GoogleAccess.Available -> tr("Sign in to YouTube")
                        })
                    }
                }
                Panel {
                    Item(icons.Computer,desktop?.name ?: tr("Connect a desktop"),
                        if (desktop == null) tr("Pair with Ryoku and enable RyoTunes in Super + K.")
                        else tr("Browse the desktop library without signing in on this phone."),
                        if (account.authorizing) null else { { if (desktop != null) computer = desktop else a.connectDevices() } })
                }
            }
            return@Column
        }
        if (computer == null && playlist == null) {
            Row(Modifier.padding(horizontal = 18.dp,vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(7.dp),verticalAlignment = Alignment.CenterVertically) {
                Icon(icons.CheckCircle,null,Modifier.size(18.dp),tint = colors.primary)
                Text(account.channelTitle?.let { trf("Signed in as %s",it) } ?: tr("Signed in to YouTube"),
                    style = type.labelLarge,color = colors.primary,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
        if (computer == null) account.message?.let {
            Text(it,Modifier.padding(horizontal = 18.dp,vertical = 6.dp),style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        if (playlist == null) Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically) {
            FilterChip(shelf == Shelf.Liked,{ shelf = Shelf.Liked },{ Text(tr("Likes")) },shape = form.action)
            FilterChip(shelf == Shelf.Playlists,{ shelf = Shelf.Playlists },{ Text(tr("Playlists")) },shape = form.action)
            if (desktop != null && computer == null) {
                Spacer(Modifier.weight(1f))
                IconButton({ computer = desktop }) { Icon(icons.Computer,tr("Use desktop library")) }
            }
        }
        key(computer,account.session) {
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
        catch (_: Exception) { error = if (computer != null) trf("Open RyoTunes on %s, select YouTube Music and sign in there. Then retry.",computer.name)
            else tr("Couldn’t load your library. Check your connection and retry.") }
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
                Text(if (shelf == Shelf.Playlists && playlist == null) tr("No playlists yet.") else tr("No YouTube tracks here yet."),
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
                                TextButton({ a.youtubeAccount.openDesktop(computer) }) { Text(tr("Open RyoTunes on PC")) }
                            if (computer == null)
                                TextButton(a.youtubeAccount::signIn,enabled = !a.youtubeAccount.authorizing) { Text(tr("Choose account")) }
                            TextButton({ retry++ }) { Text(tr("Retry")) }
                        }
                    }
                    page?.next != null -> TextButton({ cursor = page.next }) { Text(tr("Show more")) }
                }
            }
        }
    }
}

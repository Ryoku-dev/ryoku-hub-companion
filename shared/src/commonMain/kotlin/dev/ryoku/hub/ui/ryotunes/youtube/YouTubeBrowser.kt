package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private val historySaver = listSaver<List<YouTubeCard>, String>(
    save = { stack -> stack.flatMap { listOf(it.id,it.title,it.subtitle,it.cover) } },
    restore = { values -> values.chunked(4).map { YouTubeCard(it[0],it[1],it[2],it[3]) } }
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun YouTubeBrowser(a: RyoSession,data: RyoLibrary,index: RyoIndex,active: String?,
                            searching: Boolean,settled: Boolean,open: OpenShelf,search: () -> Unit) {
    var account by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable(stateSaver = historySaver) { mutableStateOf(emptyList()) }
    var text by rememberSaveable { mutableStateOf("") }
    var shared by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf(YouTubeSection.All) }
    var retry by remember { mutableIntStateOf(0) }
    val collection = history.lastOrNull()
    val home = !searching && collection == null
    if (home) LaunchedEffect(a.youtubeAccount) { a.youtubeAccount.restore() }
    val section = when {
        home -> YouTubeSection.Home
        collection != null -> YouTubeSection.Collection
        else -> category
    }
    val query = collection?.id ?: shared ?: text.trim()
    val needsQuery = searching && collection == null && query.isBlank()
    var page by remember(section,query,retry) {
        mutableStateOf(if (needsQuery) null else a.cachedYouTube(section,query))
    }
    var error by remember(section,query,retry) { mutableStateOf<Exception?>(null) }
    val focus = LocalFocusManager.current
    if (searching) LaunchedEffect(a.sheets.destination) {
        val target = a.sheets.destination ?: return@LaunchedEffect
        if (target.local != null) return@LaunchedEffect
        focus.clearFocus()
        shared = null
        category = target.section
        text = target.query
        history = listOfNotNull(target.card)
        a.sheets.destination = null
    }
    if (searching) LaunchedEffect(a.sheets.sharedLink) {
        val link = a.sheets.sharedLink ?: return@LaunchedEffect
        focus.clearFocus()
        history = emptyList()
        shared = link
        a.sheets.sharedLink = null
    }
    val scroll = rememberSaveableStateHolder()
    fun back() {
        scroll.removeState("collection-${history.size}")
        history = history.dropLast(1)
    }
    fun enter(card: YouTubeCard) {
        focus.clearFocus()
        if (history.size < 12) history = history + card
    }
    BackHandler((collection != null || shared != null) && !a.sheets.expanded) {
        if (collection != null) back() else shared = null
    }
    LaunchedEffect(section,query,retry) {
        if (needsQuery || page != null) return@LaunchedEffect
        if (collection == null && searching && shared == null) delay(340)
        try {
            val result = a.youtube(section,query)
            ensureActive()
            page = result
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e }
    }
    if (home && account) {
        AccountPage(a,data,active) { account = false }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (collection != null) {
            Box(Modifier.padding(horizontal = 14.dp)) {
                Header(if (collection.artist) tr("Artist") else if (collection.album) tr("Album") else tr("Playlist"),::back)
            }
        } else if (shared != null) {
            Box(Modifier.padding(horizontal = 14.dp)) {
                Header(tr("From YouTube"),{ shared = null })
            }
        } else if (searching) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Box(Modifier.padding(horizontal = 18.dp)) {
                    MusicSearch(text,tr("Songs, artists or a YouTube link"),{ text = it },focus = settled && text.isEmpty() && a.sheets.sharedLink == null)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp,vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (item in listOf(YouTubeSection.All,YouTubeSection.Artists,YouTubeSection.Songs,YouTubeSection.Videos,YouTubeSection.Albums,YouTubeSection.Playlists)) {
                        FilterChip(category == item,{ category = item; focus.clearFocus() },
                            label = { Text(sectionLabel(item)) },shape = form.action)
                    }
                }
            }
        }
        if (needsQuery) {
            val recent = index.recent.filter { it.youtubeId != null }
            if (recent.isEmpty()) Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Text("YouTube Music",style = type.headlineSmall)
                Text(tr("Find a song, artist, album or playlist."),style = type.bodyLarge,color = colors.onSurfaceVariant)
            } else LazyColumn {
                item { MusicHeading(tr("Played recently")) }
                itemsIndexed(recent,key = { _,t -> t.id }) { i,t -> SongRow(t,data,a,active) { a.listen(recent,i) } }
            }
            return@Column
        }
        val current = page
        val dial = if (home) rememberDial(index,current?.songs.orEmpty(),a) else emptyList()
        val stateKey = if (collection == null) "root" else "collection-${history.size}"
        scroll.SaveableStateProvider(stateKey) {
            val position = key(section,query) { rememberLazyListState() }
            LazyColumn(Modifier.fillMaxSize(),state = position,contentPadding = PaddingValues(bottom = 24.dp)) {
                if (home) item("brand") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp,vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("YouTube Music",Modifier.weight(1f),style = type.titleLarge,maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (a.youtubeAccount.authorizing) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp),strokeWidth = 2.dp)
                        } else if (a.youtubeAccount.signedIn) {
                            FilledTonalButton({ account = true },shape = form.action) { Text(tr("Account")) }
                        } else FilledTonalButton({ account = true },shape = form.action) { Text(tr("Sign in")) }
                        IconButton(search) { Icon(icons.Search,tr("Search YouTube Music")) }
                    }
                }
                if (collection != null) item("cover") {
                    val loader: (suspend () -> List<RyoTrack>)? = if (current?.continuation != null && !collection.artist)
                        suspend { a.youtubeCollection(collection.id) } else null
                    CollectionHeader(collection,current?.songs.orEmpty(),a,loader)
                }
                if (home && (dial.isNotEmpty() || current?.songs?.isNotEmpty() == true)) {
                    item("dial") { QuickDial(dial,a,active) }
                }
                when {
                    error is InvalidYouTubeLink -> item("invalid") {
                        Text(tr("Paste a YouTube song or playlist link, or search by name."),
                            Modifier.padding(18.dp),color = colors.onSurfaceVariant)
                    }
                    error != null -> item("retry") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp,vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (home) tr("Couldn’t load recommendations.") else tr("Can’t reach YouTube Music."),
                                Modifier.weight(1f),color = colors.onSurfaceVariant)
                            TextButton({ retry++ }) { Text(tr("Retry")) }
                        }
                    }
                    current == null -> item("loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp),contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(32.dp),strokeWidth = 3.dp)
                        }
                    }
                    current.empty -> item("empty") {
                        Text(if (collection == null) tr("No matches. Try a different search.") else tr("No tracks available."),
                            Modifier.padding(18.dp),color = colors.onSurfaceVariant)
                    }
                    home && current.songs.isNotEmpty() -> item("charts") {
                        Spacer(Modifier.height(18.dp))
                        ChartPager(current,a,active)
                    }
                }
                if (home && index.recent.isNotEmpty()) item("recent") {
                    ShelfTitle(RyoShelf.Recent) { open(RyoShelf.Recent,null) }
                    Covers(index.recent,a) { i -> a.listen(index.recent,i) }
                }
                if (current != null) {
                    val featured = shared != null && collection == null && current.songs.isNotEmpty()
                    if (featured) item("shared") {
                        ChartPager(current,a,active,featured = true)
                        val playlist = a.playlistId(query)
                        if (playlist != null) Row(Modifier.fillMaxWidth().padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { MusicHeading(current.heading.ifBlank { tr("Playlist") }) }
                            DownloadButton(a,current.songs) { a.youtubeCollection(playlist) }
                        } else if (current.songs.size > 1) MusicHeading(tr("Song radio"))
                    }
                    current.top?.let { card ->
                        item("top") {
                            MusicHeading(if (card.artist) tr("Artist") else if (card.album) tr("Album") else tr("Playlist"))
                            ResultRow(card,a,::enter)
                        }
                    }
                    if (!home) {
                        if (current.songs.isNotEmpty() && (current.top != null || collection?.artist == true)) {
                            item("songs") { MusicHeading(if (collection?.artist == true) tr("Top songs") else tr("Songs")) }
                        }
                        val start = if (featured) 1 else 0
                        items(current.songs.size - start,key = { i -> current.songs[i + start].id }) { i ->
                            SongRow(current.songs[i + start],data,a,active) { a.listen(current.songs,i + start) }
                        }
                    }
                    if (current.continuation != null && collection != null && !collection.artist) item("complete") {
                        var loadingAll by remember { mutableStateOf(false) }
                        val scope = rememberCoroutineScope()
                        TextButton({
                            loadingAll = true
                            scope.launch {
                                try {
                                    val all = a.youtubeCollection(collection.id)
                                    ensureActive()
                                    page = current.copy(songs = all,continuation = null)
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { a.sheets.message = tr("Couldn’t load more songs.") }
                                finally { loadingAll = false }
                            }
                        },enabled = !loadingAll,modifier = Modifier.fillMaxWidth()) {
                            Text(if (loadingAll) tr("Loading…") else tr("Show all songs"))
                        }
                    }
                    current.shelves.forEachIndexed { i,shelf ->
                        if (shelf.title.isBlank() && !home) {
                            items(shelf.cards,key = { "row-$i-${it.id}" }) { card -> ResultRow(card,a,::enter) }
                        } else item("row-$i") { CollectionShelf(shelf,a,::enter) }
                    }
                }
                if (home && index.newest.isNotEmpty()) item("local") {
                    ShelfTitle(RyoShelf.Added) { open(RyoShelf.Added,null) }
                    Covers(index.newest,a) { i -> a.listen(index.newest,i) }
                }
            }
        }
    }
}

@Composable
internal fun MusicHeading(title: String) {
    Text(title,Modifier.padding(start = 18.dp,end = 18.dp,top = 15.dp,bottom = 12.dp),
        style = type.headlineSmall,maxLines = 2,overflow = TextOverflow.Ellipsis)
}

private fun sectionLabel(section: YouTubeSection) = when (section) {
    YouTubeSection.All -> tr("All")
    YouTubeSection.Artists -> tr("Artists")
    YouTubeSection.Songs -> tr("Songs")
    YouTubeSection.Videos -> tr("Videos")
    YouTubeSection.Albums -> tr("Albums")
    else -> tr("Playlists")
}

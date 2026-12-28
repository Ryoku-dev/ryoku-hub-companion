package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal enum class MusicTab { Listen, Search, Library, Downloads }

internal typealias OpenShelf = (RyoShelf,String?) -> Unit

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RyoBrowser(a: RyoSession, openPage: (Page) -> Unit, offers: Int, handoff: (@Composable () -> Unit)?) {
    val data by a.library.collectAsState()
    val active by remember(a) { a.playback.map { it.current?.id }.distinctUntilChanged() }.collectAsState(null)
    val index by produceState(a.sheets.index,data.tracks,data.likes,data.plays,data.playlists,data.recent) {
        if (!value.matches(data)) {
            val next = withContext(Dispatchers.Default) { RyoIndex(data) }
            a.sheets.index = next
            value = next
        }
    }
    LaunchedEffect(a) { a.loadLibrary() }
    var tab by rememberSaveable { mutableStateOf(MusicTab.Listen) }
    var shelf by rememberSaveable { mutableStateOf<RyoShelf?>(null) }
    var key by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(a.sheets.sharedLink) {
        if (a.sheets.sharedLink != null) {
            shelf = null
            key = null
            tab = MusicTab.Search
        }
    }
    LaunchedEffect(a.sheets.destination) {
        val target = a.sheets.destination ?: return@LaunchedEffect
        if (target.local != null) {
            tab = MusicTab.Library
            shelf = target.local
            key = target.query
            a.sheets.destination = null
        } else {
            shelf = null
            key = null
            tab = MusicTab.Search
        }
    }
    val state = rememberSaveableStateHolder()
    val open: OpenShelf = { section, item -> key = item; shelf = section }
    fun back() {
        if (key != null && tab == MusicTab.Library) key = null
        else { shelf = null; key = null }
    }
    BackHandler(!a.sheets.expanded && (shelf != null || tab != MusicTab.Listen)) {
        if (shelf != null) back() else tab = MusicTab.Listen
    }
    val target = shelf
    // With the keyboard up the player and the tabs would leave room for one result, so they step aside.
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val typing by remember(keyboard,density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    Column(Modifier.fillMaxSize()) {
        BrowserHeader(a,openPage,offers,{ open(RyoShelf.Explore,null) }) { open(RyoShelf.Search,null) }
        Box(Modifier.weight(1f)) {
            if (target == null) {
                val destination = tab
                val pager = rememberPagerState(initialPage = destination.ordinal) { MusicTab.entries.size }
                LaunchedEffect(pager,destination) {
                    // A drag can interrupt the animation; keep observing the page that actually settles.
                    if (pager.settledPage != destination.ordinal || pager.isScrollInProgress) {
                        launch { pager.animateScrollToPage(destination.ordinal) }.join()
                    }
                    snapshotFlow { pager.settledPage.takeUnless { pager.isScrollInProgress } }
                        .filterNotNull().collect { position ->
                            if (tab == destination && shelf == null) tab = MusicTab.entries[position]
                        }
                }
                HorizontalPager(pager,Modifier.fillMaxSize(),
                    userScrollEnabled = !a.sheets.expanded && a.sheets.menu == null,
                    key = { MusicTab.entries[it].name }) { position ->
                    val page = MusicTab.entries[position]
                    state.SaveableStateProvider("root$page") {
                        when (page) {
                            MusicTab.Listen, MusicTab.Search -> YouTubeBrowser(a,data,index,active,
                                page == MusicTab.Search,pager.settledPage == position,open) { tab = MusicTab.Search }
                            MusicTab.Library -> Library(index,a,data,active,open)
                            MusicTab.Downloads -> SongList(RyoShelf.Downloads,null,null,index.songs(RyoShelf.Downloads),
                                data,a,active,null)
                        }
                    }
                }
            } else {
                state.SaveableStateProvider("shelf-${target.name}/${key.orEmpty()}") {
                    val groups = index.groups(target)
                    if (target == RyoShelf.Explore) {
                        Explore(data,a,active,::back)
                    } else if (target == RyoShelf.Lists && key == null)
                        Playlists(index.playlists,data.folders,a,::back) { key = it }
                    else if (groups != null && key == null)
                        Collections(target,groups,a,::back) { key = it }
                    else {
                        val group = groups?.firstOrNull { it.id == key }
                        val list = data.playlists.find { it.id == key && target == RyoShelf.Lists }
                        SongList(target,group,list,if (groups == null) index.songs(target) else group?.songs.orEmpty(),
                            data,a,active,::back)
                    }
                }
            }
        }
        if (!typing) {
            if (handoff != null) handoff() else RyoBar(a)
            BottomNavigation(tab,listOf(
                Destination(MusicTab.Listen,tr("Listen"),icons.Headphones),
                Destination(MusicTab.Search,tr("Search"),icons.Search),
                Destination(MusicTab.Library,tr("Library"),icons.LibraryMusic),
                Destination(MusicTab.Downloads,tr("Downloads"),icons.Download,data.pending.size)
            )) { destination ->
                shelf = null
                key = null
                tab = destination
            }
        }
    }
}

@Composable
private fun BrowserHeader(a: RyoSession, openPage: (Page) -> Unit, offers: Int, more: () -> Unit, search: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 380.dp
        WorkspaceHeader(Page.RyoTunes,openPage) {
            IconButton(a::connectDevices) {
                BadgedBox(badge = { if (offers > 0) Badge { Text(offers.toString()) } }) {
                    Icon(icons.SpeakerGroup,tr("Connect devices"))
                }
            }
            if (!compact) IconButton(more) { Icon(icons.Radio,tr("Live radio"),Modifier.size(25.dp)) }
            Box {
                Glyph(icons.Add,tr("Add music")) { menu = true }
                DropdownMenu(menu,{ menu = false },shape = form.panel) {
                    fun pick(action: () -> Unit) { menu = false; action() }
                    DropdownMenuItem({ Text(tr("Add playlist by link")) },{ pick { a.sheets.importing = true } },
                        leadingIcon = { Icon(icons.Link,null) })
                    if (compact) DropdownMenuItem({ Text(tr("Live radio")) },{ pick(more) },
                        leadingIcon = { Icon(icons.Radio,null) })
                    DropdownMenuItem({ Text(tr("Search library")) },{ pick(search) },
                        leadingIcon = { Icon(icons.Search,null) })
                    DropdownMenuItem({ Text(tr("Pick audio files")) },{ pick(a::pickMusic) },leadingIcon = { Icon(icons.FolderOpen,null) })
                    DropdownMenuItem({ Text(tr("Scan folder")) },{ pick(a::pickFolder) },leadingIcon = { Icon(icons.Folder,null) })
                    DropdownMenuItem({ Text(tr("Import M3U")) },{ pick(a::pickPlaylist) },leadingIcon = { Icon(icons.LibraryMusic,null) })
                    if (!a.access) DropdownMenuItem({ Text(tr("Scan this phone")) },{ pick(a::allowMusic) },
                        leadingIcon = { Icon(icons.PhoneAndroid,null) })
                    DropdownMenuItem({ Text(tr("New playlist")) },{ pick { a.sheets.naming = true } },leadingIcon = { Icon(icons.LibraryAdd,null) })
                    DropdownMenuItem({ Text(tr("Refresh library")) },{ pick(a::refresh) },leadingIcon = { Icon(icons.Refresh,null) })
                }
            }
        }
    }
}

@Composable
private fun Library(index: RyoIndex,a: RyoSession,data: RyoLibrary,active: String?,open: OpenShelf) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(18.dp,12.dp,18.dp,26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("desktop") { DesktopLibrarySection(a,data,active) }
        item {
            @Composable fun Entry(shelf: RyoShelf, icon: ImageVector) {
                val n = index.groups(shelf)?.size ?: index.songs(shelf).size
                Item(icon,shelf.label,action = { open(shelf,null) }) {
                    Text(n.toString(),color = colors.onSurfaceVariant,style = type.bodyMedium)
                    Icon(icons.ChevronRight,null,tint = colors.onSurfaceVariant)
                }
            }
            Section(tr("On this phone"))
            Panel {
                Item(icons.Search,tr("Search library"),action = { open(RyoShelf.Search,null) }) {}
                Entry(RyoShelf.Liked,Icons.Filled.Favorite)
                Entry(RyoShelf.Lists,icons.LibraryMusic)
                Entry(RyoShelf.Recent,icons.History)
                Entry(RyoShelf.Top,Icons.AutoMirrored.Outlined.TrendingUp)
            }
            Panel(Modifier.padding(top = 12.dp)) {
                Entry(RyoShelf.Songs,icons.MusicNote)
                Entry(RyoShelf.Albums,icons.Album)
                Entry(RyoShelf.Artists,icons.Mic)
                Entry(RyoShelf.Folders,icons.Folder)
                Entry(RyoShelf.Genres,icons.Piano)
                Entry(RyoShelf.Added,icons.Schedule)
            }
        }
        item { if (!a.access) Action(tr("Scan this phone"), icons.PhoneAndroid, onClick = a::allowMusic)
            else Action(tr("Pick audio files"),icons.FolderOpen,filled = false,onClick = a::pickMusic) }
        item { Action(tr("Scan folder"),icons.Folder,filled = false,onClick = a::pickFolder) }
    }
}

@Composable
internal fun MusicSearch(query: String, hint: String, set: (String) -> Unit, focus: Boolean = false,
                         focusEnabled: Boolean = true, submit: (() -> Unit)? = null) {
    val requester = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    OutlinedTextField(query,{ set(it.take(256)) },singleLine = true,shape = form.action,
        modifier = Modifier.fillMaxWidth().focusRequester(requester).focusProperties { canFocus = focusEnabled },
        placeholder = { Text(hint,maxLines = 1) },
        leadingIcon = { Icon(icons.Search,null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton({ set("") }) { Icon(icons.Clear,tr("Clear search")) }
        },keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { manager.clearFocus(); submit?.invoke() }))
    if (focus) LaunchedEffect(Unit) { requester.requestFocus() }
}

@Composable
private fun Collections(shelf: RyoShelf,groups: List<RyoGroup>,a: RyoSession,back: () -> Unit,pick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(groups,query) { groups.filter { it.title.contains(query,true) } }
    Column(Modifier.padding(horizontal = 18.dp)) {
        Header(shelf.label,back)
        if (keepFilter(query,groups.size,6)) MusicSearch(query,shelf.filterLabel,{ query = it })
        LazyColumn(contentPadding = PaddingValues(vertical = 10.dp)) {
            items(matches,key = { it.id }) { item ->
                Row(Modifier.fillMaxWidth().clip(form.panel).clickable { pick(item.id) }.padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val cover = item.songs.firstOrNull()
                    val shape = if (shelf == RyoShelf.Artists) form.action else form.panel
                    Box(Modifier.size(66.dp).clip(shape).background(colors.surfaceVariant),contentAlignment = Alignment.Center) {
                        if (cover != null) RyoCover(cover,a,Modifier.fillMaxSize()) else Icon(icons.LibraryMusic,null)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(item.title,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        val detail = if (shelf == RyoShelf.Albums && cover != null) "${cover.byline()} · " else ""
                        Text(detail + songCount(item.songs.size),style = type.bodyMedium,color = colors.onSurfaceVariant)
                    }
                    Icon(icons.ChevronRight,null,tint = colors.onSurfaceVariant)
                }
            }
            if (matches.isEmpty()) item { EmptySongs(a,query.isNotEmpty()) }
        }
    }
}

@Composable
internal fun EmptySongs(a: RyoSession,searching: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp),horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (searching) icons.SearchOff else icons.MusicNote,null,Modifier.size(42.dp),tint = colors.primary)
        Text(if (searching) tr("No matches") else tr("No songs here yet"),Modifier.padding(14.dp),style = type.titleMedium)
        if (!searching) OutlinedButton(a::pickMusic,shape = form.action) { Text(tr("Pick audio files")) }
    }
}

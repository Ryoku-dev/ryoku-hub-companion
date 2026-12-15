package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal typealias OpenShelf = (RyoShelf,String?) -> Unit

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RyoBrowser(a: RyoSession) {
    val data by a.library.collectAsState()
    val active by remember(a) { a.playback.map { it.current?.id }.distinctUntilChanged() }.collectAsState(null)
    val index by produceState(RyoIndex(RyoLibrary()),data.tracks,data.likes,data.plays,data.playlists,data.recent) {
        value = withContext(Dispatchers.Default) { RyoIndex(data) }
    }
    LaunchedEffect(a) { a.refresh() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var shelf by rememberSaveable { mutableStateOf<RyoShelf?>(null) }
    var key by rememberSaveable { mutableStateOf<String?>(null) }
    val state = rememberSaveableStateHolder()
    val open: OpenShelf = { section, item -> key = item; shelf = section }
    fun back() {
        if (key != null && tab == 1) key = null
        else { shelf = null; key = null }
    }
    BackHandler(!a.sheets.expanded && (shelf != null || tab != 0)) {
        if (shelf != null) back() else tab = 0
    }
    val target = shelf
    Column(Modifier.fillMaxSize()) {
        if (target == null) {
            BrowserHeader(a,tab,{ tab = it }) { open(RyoShelf.Search,null) }
            AnimatedContent(tab, Modifier.weight(1f),transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                (fadeIn() + slideInHorizontally { direction * it / 6 }) togetherWith fadeOut(tween(120))
            }) { page ->
                state.SaveableStateProvider("root$page") {
                    when (page) {
                        0 -> Listen(index,data,a,active,open) { tab = 2 }
                        1 -> Library(index,a,open)
                        2 -> Explore(data,a,active)
                    }
                }
            }
        } else {
            state.SaveableStateProvider("shelf-${target.name}/${key.orEmpty()}") {
                val groups = index.groups(target)
                if (groups != null && key == null)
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
}

@Composable
private fun BrowserHeader(a: RyoSession, tab: Int, change: (Int) -> Unit, search: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 18.dp).padding(top = 6.dp,bottom = 4.dp)) {
        Row(Modifier.padding(vertical = 7.dp),verticalAlignment = Alignment.CenterVertically) {
            Text("RyoTunes",Modifier.weight(1f),style = type.headlineLarge)
            IconButton(search) { Icon(icons.Search,"Search library",Modifier.size(27.dp)) }
            Box {
                Glyph(icons.Add,"Add music") { menu = true }
                DropdownMenu(menu,{ menu = false },shape = form.panel) {
                    fun pick(action: () -> Unit) { menu = false; action() }
                    DropdownMenuItem({ Text("Pick audio files") },{ pick(a::pickMusic) },leadingIcon = { Icon(icons.FolderOpen,null) })
                    if (!a.access) DropdownMenuItem({ Text("Scan this phone") },{ pick(a::allowMusic) },
                        leadingIcon = { Icon(icons.PhoneAndroid,null) })
                    DropdownMenuItem({ Text("New playlist") },{ pick { a.sheets.naming = true } },leadingIcon = { Icon(icons.LibraryAdd,null) })
                    DropdownMenuItem({ Text("Refresh library") },{ pick(a::refresh) },leadingIcon = { Icon(icons.Refresh,null) })
                }
            }
        }
        Sections(listOf("Listen","Library","Explore"),tab,change)
    }
}

@Composable
private fun Library(index: RyoIndex,a: RyoSession,open: OpenShelf) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(18.dp,12.dp,18.dp,26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            @Composable fun Entry(shelf: RyoShelf, icon: ImageVector) {
                val n = index.groups(shelf)?.size ?: index.songs(shelf).size
                Item(icon,shelf.label,action = { open(shelf,null) }) {
                    Text(n.toString(),color = colors.onSurfaceVariant,style = type.bodyMedium)
                    Icon(icons.ChevronRight,null,tint = colors.onSurfaceVariant)
                }
            }
            Panel {
                Entry(RyoShelf.Liked,Icons.Filled.Favorite)
                Entry(RyoShelf.Lists,icons.LibraryMusic)
                Entry(RyoShelf.Recent,icons.History)
                Entry(RyoShelf.Top,Icons.AutoMirrored.Outlined.TrendingUp)
            }
            Section("On this phone")
            Panel {
                Entry(RyoShelf.Songs,icons.MusicNote)
                Entry(RyoShelf.Downloads,icons.Download)
                Entry(RyoShelf.Albums,icons.Album)
                Entry(RyoShelf.Artists,icons.Mic)
                Entry(RyoShelf.Folders,icons.Folder)
                Entry(RyoShelf.Genres,icons.Piano)
                Entry(RyoShelf.Added,icons.Schedule)
            }
        }
        item { if (!a.access) Action("Scan this phone", icons.PhoneAndroid, onClick = a::allowMusic)
            else Action("Pick audio files",icons.FolderOpen,filled = false,onClick = a::pickMusic) }
    }
}

@Composable
internal fun MusicSearch(query: String, hint: String, set: (String) -> Unit, focus: Boolean = false,
                         submit: (() -> Unit)? = null) {
    val requester = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    OutlinedTextField(query,{ set(it.take(128)) },singleLine = true,shape = form.action,
        modifier = Modifier.fillMaxWidth().focusRequester(requester),placeholder = { Text(hint,maxLines = 1) },
        leadingIcon = { Icon(icons.Search,null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton({ set("") }) { Icon(icons.Clear,"Clear search") }
        },keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { manager.clearFocus(); submit?.invoke() }))
    if (focus) LaunchedEffect(Unit) { requester.requestFocus() }
}

@Composable
private fun Collections(shelf: RyoShelf,groups: List<RyoGroup>,a: RyoSession,back: () -> Unit,pick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(groups,query) { groups.filter { it.title.contains(query,true) } }
    Column(Modifier.padding(horizontal = 18.dp)) {
        Header(shelf.label,back) {
            if (shelf == RyoShelf.Lists) Glyph(icons.Add,"New playlist") { a.sheets.naming = true }
        }
        if (keepFilter(query,groups.size,6)) MusicSearch(query,"Filter ${shelf.label.lowercase()}",{ query = it })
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
            if (matches.isEmpty()) item {
                if (shelf == RyoShelf.Lists && groups.isEmpty()) Action("Create a playlist",icons.Add) { a.sheets.naming = true }
                else EmptySongs(a,query.isNotEmpty())
            }
        }
    }
}

@Composable
internal fun EmptySongs(a: RyoSession,searching: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp),horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (searching) icons.SearchOff else icons.MusicNote,null,Modifier.size(42.dp),tint = colors.primary)
        Text(if (searching) "No matches" else "No songs here yet",Modifier.padding(14.dp),style = type.titleMedium)
        if (!searching) OutlinedButton(a::pickMusic,shape = form.action) { Text("Pick audio files") }
    }
}

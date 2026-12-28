package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun RyoSession.listen(songs: List<RyoTrack>, index: Int = 0, mixed: Boolean = false) {
    if (index !in songs.indices) return
    play(songs.map(sheets.index::preferSaved),index,mixed)
}

@Composable
internal fun SongRow(song: RyoTrack, data: RyoLibrary, a: RyoSession, active: String?,
                     list: RyoPlaylist? = null, play: () -> Unit) {
    val selected = active == song.id
    val saved = a.sheets.index.preferSaved(song)
    fun menu() {
        a.options(saved)
        a.sheets.playlist = list?.takeUnless { it.id.startsWith("m3u:") }
    }
    Row(Modifier.fillMaxWidth().clip(form.panel).combinedClickable(onLongClick = ::menu,onClick = play)
        .padding(start = 18.dp,end = 4.dp,top = 6.dp,bottom = 6.dp),verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(53.dp).clip(form.panel),contentAlignment = Alignment.Center) {
            RyoCover(song,a,Modifier.fillMaxSize())
            if (selected) {
                Box(Modifier.matchParentSize().background(Ink.copy(.58f)))
                Icon(icons.GraphicEq,tr("Current song"),tint = Ivory)
            }
        }
        val fault = data.failed[song.id]?.takeUnless { saved.downloaded }
        val album = a.sheets.credits[song.id]?.album ?: song.album
        val line = if (song.youtubeId != null && song.artist.isNotBlank() && album.isNotBlank())
            "${song.artist} · $album" else song.byline()
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title,style = type.titleMedium,color = if (selected) colors.primary else colors.onSurface,
                maxLines = 1,overflow = TextOverflow.Ellipsis)
            // A failed song keeps who sings it, then gives the reason the whole column and the way to try again.
            if (fault != null) {
                Text(line,style = type.bodyMedium,color = colors.onSurfaceVariant,maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text(fault,style = type.bodyMedium,color = colors.primary)
                TextButton({ a.download(saved) },Modifier.heightIn(min = 48.dp),shape = form.action,
                    contentPadding = PaddingValues(end = 12.dp)) { Text(tr("Try again")) }
            } else Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (song.id in data.likes) Icon(Icons.Filled.Favorite,tr("Liked"),Modifier.size(13.dp),tint = colors.primary)
                if (saved.downloaded) Icon(icons.DownloadDone,tr("On this phone"),Modifier.size(15.dp),tint = colors.primary)
                if (saved.online) Icon(if (song.radio) icons.Radio else if (song.video) icons.Videocam else if (song.youtubeId != null) icons.PlayCircle else icons.Cloud,tr("Streaming"),Modifier.size(15.dp),
                    tint = colors.onSurfaceVariant)
                Text(line,style = type.bodyMedium,color = colors.onSurfaceVariant,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
        val progress = data.downloading[song.id]
        if (fault != null) Unit
        else if (progress != null) Text(if (progress < 0) tr("Saving…") else "$progress%",style = type.labelMedium,color = colors.primary)
        else if (song.radio || song.durationMs > 0)
            Text(if (song.radio) "LIVE" else ryoTime(song.durationMs),style = type.labelMedium,
                color = if (song.radio) colors.primary else colors.onSurfaceVariant)
        IconButton(::menu) { Icon(icons.MoreVert,trf("Options for %s","${song.title}, ${song.byline()}"),tint = colors.onSurfaceVariant) }
    }
}

@Composable
internal fun SongList(shelf: RyoShelf,group: RyoGroup?,list: RyoPlaylist?,songs: List<RyoTrack>,
                      data: RyoLibrary,a: RyoSession,active: String?,back: (() -> Unit)?) {
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(RyoOrder.Original) }
    var options by remember { mutableStateOf(false) }
    var deleting by remember(list?.id) { mutableStateOf(false) }
    var exporting by remember(list?.id) { mutableStateOf(false) }
    var excluding by remember(group?.id) { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    val entries = remember(songs,query,order) { songs.results(query,order) }
    val search = shelf == RyoShelf.Search
    val managed = list?.id?.startsWith("m3u:") == true
    val folder = group?.takeIf { shelf == RyoShelf.Folders && it.id != "\u0000" }
    val scroll = rememberLazyListState()
    val desktop = if (shelf == RyoShelf.Downloads) desktopDownloads(a,songs,query,order) else null
    val scope = rememberCoroutineScope()
    var finding by remember { mutableStateOf(false) }
    Column {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Header(if (list == null) group?.title ?: shelf.label else tr("Playlist"),back) {
                if (list != null && (filtering || songs.isNotEmpty())) IconButton({
                    filtering = !filtering
                    query = ""
                }) { Icon(if (filtering) icons.Close else icons.Search, if (filtering) tr("Close filter") else tr("Filter songs")) }
                if (shelf == RyoShelf.Albums) DownloadButton(a,songs)
                Box {
                    IconButton({ options = true }) { Icon(icons.MoreVert,tr("List options")) }
                    DropdownMenu(options,{ options = false },shape = form.panel) {
                        if (shelf == RyoShelf.Downloads && songs.any { it.youtubeId != null && it.album.isBlank() }) {
                            DropdownMenuItem({ Text(if (finding) tr("Finding albums…") else tr("Find missing albums")) },{
                                options = false
                                finding = true
                                scope.launch {
                                    try {
                                        val count = a.findAlbums()
                                        a.sheets.message = when (count) {
                                            0 -> tr("No albums found. Check your connection and try again.")
                                            1 -> tr("Updated one song.")
                                            else -> trf("Updated %d songs.",count)
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { a.sheets.message = tr("Couldn’t update albums.") }
                                    finally { finding = false }
                                }
                            },enabled = !finding,leadingIcon = { Icon(icons.Album,null) })
                        }
                        if (list != null) {
                            if (!managed) DropdownMenuItem({ Text(tr("Add songs")) },{ options = false; adding = true })
                            DropdownMenuItem({ Text(tr("Rename playlist")) },{
                                options = false
                                a.sheets.editing = list
                                a.sheets.naming = true
                            })
                            DropdownMenuItem({ Text(tr("Export M3U8")) },{ options = false; exporting = true },
                                enabled = songs.isNotEmpty() && songs.none { it.online })
                            DropdownMenuItem({ Text(tr("Delete playlist")) },{ options = false; deleting = true })
                            HorizontalDivider()
                        }
                        if (folder != null) DropdownMenuItem({ Text(tr("Exclude folder")) },
                            { options = false; excluding = true })
                        if (entries.isNotEmpty()) {
                            DropdownMenuItem({ Text(if (list == null) tr("Share song list") else tr("Share playlist")) },{
                                options = false
                                a.shareList(group?.title ?: shelf.label,entries)
                            },leadingIcon = { Icon(icons.Share,null) })
                            DropdownMenuItem({ Text(tr("Add to queue")) },{
                                options = false
                                a.enqueue(entries)
                                a.sheets.message = tr("Added to queue")
                            })
                            DropdownMenuItem({ Text(tr("Add to playlist")) },{ options = false; a.sheets.adding = entries })
                        }
                        Text(tr("Sort by"),Modifier.padding(horizontal = 12.dp,vertical = 6.dp),style = type.labelMedium)
                        RyoOrder.entries.forEach { sort ->
                            DropdownMenuItem({ Text(sort.label) },{ order = sort; options = false },
                                trailingIcon = { if (order == sort) Icon(icons.Check,null) })
                        }
                    }
                }
            }
            val showFilter = if (list != null) filtering else search || desktop != null || keepFilter(query,songs.size,9)
            if (showFilter) MusicSearch(query,if (search) tr("Song, artist, album or genre") else tr("Filter songs"),
                    { query = it },focus = search || filtering)
        }
        LazyColumn(Modifier.fillMaxSize(),state = scroll,contentPadding = PaddingValues(bottom = 24.dp)) {
            if (desktop != null) {
                desktop()
                if (entries.isNotEmpty() || data.pending.isNotEmpty()) item { MusicHeading(tr("On this phone")) }
            }
            if (shelf == RyoShelf.Downloads && data.pending.isNotEmpty()) {
                items(data.pending,key = { "pending/${it.id}" }) { track ->
                    SongRow(track,data,a,active) { a.options(track) }
                }
            }
            val album = shelf == RyoShelf.Albums && entries.isNotEmpty() && query.isBlank()
            if (album) item { AlbumSleeve(entries,a) }
            if (list != null && !filtering) {
                item {
                    PlaylistHero(list.name,entries,a) {
                        if (!managed && entries.isEmpty()) Action(tr("Add songs"),icons.Add) { adding = true }
                        if (entries.isNotEmpty()) {
                            if (!managed) FilledTonalIconButton({ adding = true },Modifier.size(48.dp),shape = form.action) {
                                Icon(Icons.AutoMirrored.Outlined.PlaylistAdd,tr("Add songs"))
                            }
                            DownloadButton(a,songs)
                        }
                    }
                }
            } else if (entries.isEmpty()) item {
                when {
                    desktop != null -> Unit
                    query.isNotBlank() || filtering -> EmptySongs(a,true)
                    shelf == RyoShelf.Liked || shelf == RyoShelf.Top || shelf == RyoShelf.Recent -> {
                        Text(if (shelf == RyoShelf.Liked) tr("Tap the heart on a song to save it here.")
                            else tr("Songs you play will appear here."),Modifier.padding(20.dp),color = colors.onSurfaceVariant)
                    }
                    else -> EmptySongs(a,false)
                }
            } else if (!search || query.isBlank()) item {
                Row(Modifier.padding(horizontal = 18.dp,vertical = 12.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!album && (group != null || shelf == RyoShelf.Liked))
                        RyoCover(entries.first(),a,Modifier.size(78.dp).clip(form.panel))
                    Column(Modifier.weight(1f)) {
                        if (shelf == RyoShelf.Albums) Text(entries.first().byline(),style = type.titleMedium,
                            maxLines = 2,overflow = TextOverflow.Ellipsis)
                        val length = remember(entries) { entries.sumOf { it.durationMs } / 60000 }
                        val detail = if (album && length > 0) trf(" · %d min",length) else ""
                        Text(songCount(entries.size) + detail,style = type.bodyMedium,color = colors.onSurfaceVariant)
                    }
                    FilledTonalIconButton({ a.listen(entries,mixed = true) },Modifier.size(48.dp),shape = form.action) {
                        Icon(icons.Shuffle,tr("Shuffle all"))
                    }
                    FilledIconButton({ a.listen(entries) },Modifier.size(54.dp),shape = form.action) {
                        Icon(icons.PlayArrow,tr("Play all"),Modifier.size(32.dp))
                    }
                }
            }
            itemsIndexed(entries,key = { _, track -> track.id }) { i,track ->
                SongRow(track,data,a,active,list) { a.listen(entries,i) }
            }
        }
    }
    if (list != null && deleting) Confirm(trf("Delete %s?",list.name),
        tr("Your music files stay on this phone."),tr("Delete"),{ deleting = false }) {
        deleting = false
        a.delete(list.id)
        back?.invoke()
    }
    if (list != null && !managed && adding) AddSongs(list,data,a) { adding = false }
    if (list != null && exporting) Confirm(tr("Export M3U8"), tr("Save beside your music. The playlist doesn’t copy audio."),
        tr("Choose location"), { exporting = false }, enabled = songs.isNotEmpty() && songs.none { it.online }) {
        exporting = false
        a.exportPlaylist(songs)
    }
    if (folder != null && excluding) Confirm(trf("Exclude %s?",folder.title), tr("Hide this folder and subfolders? Files stay on disk."),
        tr("Exclude"), { excluding = false }) {
        excluding = false
        a.excludeFolder(folder.id)
        back?.invoke()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSongs(list: RyoPlaylist,data: RyoLibrary,a: RyoSession,close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateMapOf<String,RyoTrack>() }
    val songs = remember(data.tracks,list) { val ids = list.tracks.toSet(); data.tracks.filterNot { it.id in ids } }
    val results = remember(songs,query) { songs.results(query,RyoOrder.Title) }
    ModalBottomSheet(close,sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = form.shape(form.dialog),containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).padding(horizontal = 18.dp)) {
            Text(trf("Add to %s",list.name),style = type.headlineSmall,modifier = Modifier.padding(bottom = 12.dp))
            MusicSearch(query,tr("Filter songs"),{ query = it })
            LazyColumn(Modifier.weight(1f)) {
                if (results.isEmpty()) item { Text(tr("No more matching songs"), Modifier.padding(18.dp)) }
                items(results,key = { it.id }) { song ->
                    Row(Modifier.fillMaxWidth().clickable {
                        if (selected.remove(song.id) == null) selected[song.id] = song
                    }.padding(vertical = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                        RyoCover(song,a,Modifier.size(46.dp).clip(form.panel))
                        Column(Modifier.weight(1f).padding(12.dp)) {
                            Text(song.title,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                            Text(song.byline(),style = type.bodyMedium,color = colors.onSurfaceVariant,
                                maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                        Checkbox(song.id in selected,null)
                    }
                }
            }
            Action(if (selected.size == 1) tr("Add 1 song") else trf("Add %d songs",selected.size),icons.Add,enabled = selected.isNotEmpty()) {
                a.add(list.id,selected.values.toList())
                close()
            }
        }
    }
}

@Composable
private fun AlbumSleeve(songs: List<RyoTrack>, a: RyoSession) {
    val track = songs.first()
    val art = rememberRyoArt(track,a,large = true)
    val tint = ryoAccent(art)
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,
        lerp(colors.background,tint,.15f),Color.Transparent))).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        RyoCover(track,a,Modifier.widthIn(max = 296.dp).fillMaxWidth(.72f).aspectRatio(1f)
            .clip(form.shape(form.dialog)).clickable(onClickLabel = tr("Play album")) { a.listen(songs) },true,art)
    }
}

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@Composable
internal fun RyoBar(a: RyoSession) {
    val player by a.playback.collectAsState()
    val song = player.current
    LaunchedEffect(song?.id) { if (song != null) a.refreshCredits(song) }
    RyoMiniPlayer(player,a)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RyoOverlays(state: HubState, hub: Actions) {
    val a = hub.tunes
    val ui = a.sheets
    val data by a.library.collectAsState()
    val focus = LocalFocusManager.current
    // A field left focused under the player brings the keyboard up over it after the next dialog.
    LaunchedEffect(ui.expanded) { if (ui.expanded) { focus.clearFocus(); a.loadLibrary() } }
    BackHandler(ui.expanded,a::closePlayer)
    AnimatedVisibility(ui.expanded,
        enter = slideInVertically(spring(.88f,420f)) { it } + fadeIn(),
        exit = slideOutVertically(tween(form.duration,easing = form.curve)) { it } + fadeOut()) {
        val player by a.playback.collectAsState()
        val empty = player.current == null
        LaunchedEffect(empty) {
            if (empty) {
                delay(1600)
                if (a.playback.value.current == null) a.closePlayer()
            }
        }
        Surface(Modifier.fillMaxSize(),color = colors.background) {
            Box(contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 820.dp).fillMaxSize()) {
                    RyoNowPlaying(player,data,a,a.levels)
                }
            }
        }
    }
    if (ui.connecting) PlaybackDevices(state,hub)
    ui.menu?.let { TrackMenu(it,data,a,state.selected) }
    if (ui.importing) PlaylistImport(a)
    ui.downloads?.let { ConfirmDownloads(a,data,it) }
    if (ui.naming) NameList(a)
    else ui.adding?.let { PickList(it,data,a) }
    val message = data.error ?: ui.message
    if (message != null) {
        fun dismiss() { if (data.error != null) a.dismissError() else ui.message = null }
        LaunchedEffect(message) { delay(3500); dismiss() }
        Snackbar(Modifier.statusBarsPadding().padding(16.dp).widthIn(max = 540.dp),shape = form.panel,
            dismissAction = { IconButton(::dismiss) { Icon(icons.Close,tr("Dismiss")) } }) { Text(message) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicSheet(dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = form.shape(form.dialog), containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),content = content)
    }
}

@Composable
private fun TrackMenu(track: RyoTrack, data: RyoLibrary, a: RyoSession, peer: Computer?) {
    val ui = a.sheets
    var info by remember { mutableStateOf(false) }
    val liked = track.id in data.likes
    val scope = rememberCoroutineScope()
    var makingRadio by remember(track) { mutableStateOf(false) }
    val saved = data.tracks.firstOrNull { it.id == track.id && it.downloaded }
    var removing by remember(saved?.uri) { mutableStateOf(false) }
    if (removing && saved != null) {
        AlertDialog(onDismissRequest = { removing = false },shape = form.shape(form.dialog),
            title = { Text(tr("Remove download?")) },
            text = { Text(trf("Delete “%s” from Music/RyoTunes on this phone?",saved.title)) },
            dismissButton = { TextButton({ removing = false }) { Text(tr("Cancel")) } },
            confirmButton = { TextButton({
                ui.menu = null
                a.removeDownload(saved)
            }) { Text(tr("Remove"),color = colors.error) } })
        return
    }
    MusicSheet({ ui.menu = null }) {
        Row(Modifier.padding(start = 16.dp,end = 8.dp,bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            RyoCover(track,a,Modifier.size(64.dp).clip(form.panel))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(track.title, style = type.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.byline(),style = type.bodyMedium,color = colors.onSurfaceVariant)
            }
            IconButton({ a.like(track) }) {
                Icon(if (liked) androidx.compose.material.icons.Icons.Filled.Favorite else icons.FavoriteBorder,
                    if (liked) tr("Unlike") else tr("Like"),tint = if (liked) colors.primary else colors.onSurface)
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        val progress = data.downloading[track.id]
        val fault = data.failed[track.id]?.takeIf { saved == null }
        when {
            fault != null -> {
                Item(icons.Refresh,tr("Try again"),fault,{
                    a.download(track)
                    ui.menu = null
                }) {}
                Item(icons.Close,tr("Remove"),"",{
                    a.cancelDownload(track)
                    ui.menu = null
                }) {}
            }
            progress != null || data.pending.any { it.id == track.id } -> Item(icons.Close,tr("Cancel download"),
                if (progress == null || progress < 0) tr("Waiting to download") else trf("%d%% downloaded",progress),{
                    a.cancelDownload(track)
                    ui.menu = null
                }) {}
            saved != null -> Item(icons.DeleteOutline,tr("Remove download"),"Music/RyoTunes",{ removing = true }) {}
            track.canDownload() -> Item(icons.Download,tr("Download song"),action = {
                ui.menu = null
                ui.downloads = DownloadRequest(listOf(track))
            }) {}
        }
        track.youtubeId?.let { id ->
            Item(icons.Radio,if (makingRadio) tr("Starting radio…") else tr("Start song radio"),action = {
                if (!makingRadio) scope.launch {
                    makingRadio = true
                    try {
                        val mix = a.youtube(YouTubeSection.Radio,id).songs
                        if (mix.size > 1) a.listen(mix) else ui.message = tr("No mix available for this song.")
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { ui.message = tr("Couldn’t load song radio.") }
                    finally { makingRadio = false }
                    ui.menu = null
                }
            }) {}
        }
        if (!ui.currentMenu) {
            Item(icons.QueuePlayNext,tr("Play next"),action = {
                a.enqueue(listOf(track),true)
                ui.message = tr("Playing next")
                ui.menu = null
            }) {}
            Item(Icons.AutoMirrored.Outlined.QueueMusic,tr("Add to queue"),action = {
                a.enqueue(listOf(track))
                ui.message = tr("Added to queue")
                ui.menu = null
            }) {}
        }
        Item(icons.LibraryAdd,tr("Add to playlist"),action = { ui.menu = null; ui.adding = listOf(track) }) {}
        if (!track.isDesktopPreview) Item(icons.Share,if (track.online) tr("Share song") else tr("Share audio file"),action = {
            ui.menu = null
            a.share(track)
        }) {}
        if (track.canContinue || !track.online) {
            val action = when {
                !track.canContinue -> tr("Send file to computer")
                a.playback.value.current?.id == track.id -> tr("Continue on desktop")
                else -> tr("Open in RyoTunes on desktop")
            }
            Item(icons.Computer,action,peer?.name ?: tr("Pair a Ryoku desktop"), { a.sendToDesktop(track) })
        }
        ui.playlist?.let { list ->
            Item(icons.RemoveCircleOutline,trf("Remove from %s",list.name),action = {
                a.remove(list.id,track.id)
                ui.menu = null
            }) {}
        }
        if (track.youtubeId != null) Item(Icons.AutoMirrored.Outlined.OpenInNew,tr("Open in YouTube Music"),action = {
            ui.menu = null
            a.openYouTube(track)
        }) {}
        Item(icons.Info,tr("Track details"),action = { info = !info }) {
            Icon(if (info) icons.ExpandLess else icons.ExpandMore,null)
        }
        AnimatedVisibility(info) {
            val source = when { track.radio -> "Radio Browser"; track.youtubeId != null -> "YouTube Music"; track.online -> "Audius"; else -> tr("This phone") }
            Text(listOf(source,track.album,track.genre,track.year.takeIf { it > 0 }?.toString().orEmpty(),
                if (track.durationMs > 0) ryoTime(track.durationMs) else "",track.folder,
                data.plays[track.id]?.let { if (it == 1) tr("Played 1 times") else trf("Played %d times",it) }.orEmpty()).filter { it.isNotBlank() }.joinToString("  ·  "),
                Modifier.padding(horizontal = 24.dp),style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun NameList(a: RyoSession) {
    val ui = a.sheets
    val list = ui.editing
    var name by remember { mutableStateOf(list?.name.orEmpty()) }
    val focus = remember { FocusRequester() }
    fun close() {
        ui.naming = false
        ui.editing = null
        ui.adding = null
    }
    AlertDialog(onDismissRequest = ::close,shape = form.shape(form.dialog),
        title = { Text(if (list == null) tr("New playlist") else tr("Rename playlist")) },
        text = {
            LaunchedEffect(Unit) { focus.requestFocus() }
            val songs = ui.adding ?: ui.index.playlists.find { it.id == list?.id }?.songs.orEmpty()
            Column(horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PlaylistSleeve(name,songs,a,Modifier.width(132.dp),record = true)
                OutlinedTextField(name,{ name = it.take(90) },Modifier.focusRequester(focus),singleLine = true,
                    shape = form.panel,label = { Text(tr("Playlist name")) })
            }
        },
        confirmButton = { Button({
            if (list == null) a.create(name.trim(),ui.adding.orEmpty()) else a.rename(list.id,name.trim())
            ui.message = if (list == null) trf("Created %s",name.trim()) else tr("Playlist renamed")
            close()
        },enabled = name.isNotBlank(),shape = form.action) { Text(if (list == null) tr("Create") else tr("Save")) } },
        dismissButton = { TextButton(::close) { Text(tr("Cancel")) } })
}

@Composable
private fun PickList(tracks: List<RyoTrack>, data: RyoLibrary, a: RyoSession) {
    val ui = a.sheets
    MusicSheet({ ui.adding = null }) {
        Text(tr("Add to playlist"),Modifier.padding(horizontal = 20.dp),style = type.headlineSmall)
        Text(tracks.singleOrNull()?.title ?: songCount(tracks.size),Modifier.padding(horizontal = 20.dp,vertical = 4.dp),
            style = type.bodyMedium,color = colors.onSurfaceVariant,maxLines = 2,overflow = TextOverflow.Ellipsis)
        tracks.singleOrNull()?.let { Text(it.byline(),Modifier.padding(horizontal = 20.dp),style = type.bodyMedium,
            color = colors.onSurfaceVariant,maxLines = 1,overflow = TextOverflow.Ellipsis) }
        Item(icons.Add,tr("New playlist"),action = { ui.naming = true })
        data.playlists.filterNot { it.id.startsWith("m3u:") }.forEach { list ->
            val already = tracks.all { it.id in list.tracks }
            Item(icons.LibraryMusic,list.name,if (already) tr("Already added") else songCount(list.tracks.size),
                if (already) null else ({
                    a.add(list.id,tracks)
                    ui.message = trf("Added to %s",list.name)
                    ui.adding = null
                }))
        }
    }
}

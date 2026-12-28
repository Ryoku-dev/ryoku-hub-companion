package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import dev.ryoku.hub.Pc

@Composable
internal fun DesktopMusic(s: HubState, a: Actions) {
    Column(Modifier.fillMaxSize()) {
        // The switch hangs where Hub, Ryoni and RyoTunes have it, so Back goes on the line under it.
        WorkspaceHeader(Page.RyoTunes,a::open)
        Box(Modifier.weight(1f)) { ComputerMusic(s,a) }
    }
}

@Composable
private fun ComputerMusic(s: HubState, a: Actions) {
    val d = s.desktop
    val m = s.music
    val list = rememberLazyListState()
    val available = d?.music == true
    val current = m.items.indexOfNow(m.now)
    var follow by remember { mutableStateOf(true) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) follow = false }
    LaunchedEffect(m.now?.id, m.shelf, m.playlist?.id) { follow = true }
    LaunchedEffect(follow, current, m.now?.id, m.more, m.loading, m.error, m.items.size) {
        if (m.shouldLoadMoreForFollow(follow, current)) a.music(MusicEvent.More)
        else if (follow && current >= 0) list.animateScrollToItem(current)
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                Glyph(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back")) { a.back() }
                Row(Modifier.weight(1f).padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
                    if (d != null) {
                        Icon(icons.Computer,null,Modifier.size(18.dp),tint = colors.onSurfaceVariant)
                        Text(trf("Plays on %s",d.name), Modifier.padding(start = 8.dp),style = type.titleMedium,
                            maxLines = 2,overflow = TextOverflow.Ellipsis)
                    }
                }
                if (available) Glyph(icons.Refresh, tr("Refresh library")) { a.music(MusicEvent.Refresh) }
            }
            if (d == null || !available) {
                MusicAccess(s, a)
            } else {
                val failure = m.playerError
                when {
                    m.now != null -> {
                        val album = m.now.art.ifEmpty { m.items.firstOrNull(m.now::matches)?.art.orEmpty() }
                        key(s.selected?.id) { PlayingField(m, m.now.copy(art = album), d.controls, a, d.locked) }
                    }
                    failure != null -> OfflinePlayer(d, failure, a)
                    else -> IdlePlayer(d, m.loading)
                }
                if (!d.controls) Text(trf("To control playback, turn on %s.",Pc.controls),
                    Modifier.padding(top = 10.dp), color = colors.onSurfaceVariant, style = type.bodyMedium)
                if (m.playerError == null || m.error == null || m.items.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        if (m.playlist == null) {
                            val visible = Shelf.entries.filterNot { d.locked && it == Shelf.Downloads }
                            Sections(visible.map { shelfName(it) },visible.indexOf(m.shelf).coerceAtLeast(0)) { index ->
                                a.music(MusicEvent.Browse(visible[index]))
                            }
                        } else Row(verticalAlignment = Alignment.CenterVertically) {
                            Glyph(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back to playlists")) { a.music(MusicEvent.Back) }
                            Text(m.playlist.title, Modifier.padding(start = 12.dp).semantics { heading() },
                                style = type.titleLarge, overflow = TextOverflow.Ellipsis, maxLines = 2)
                        }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                        contentPadding = PaddingValues(bottom = 28.dp)) {
                        itemsIndexed(m.items, key = { i, item -> "${m.shelf}/${m.playlist?.id}/$i/${item.id}" }) { i, item ->
                            val current = m.now?.matches(item) == true
                            val pending = (m.pending as? MusicEvent.Choose)?.item == item
                            MusicRow(item, m.media, current, pending, item.playlist || (d.controls && m.pending == null),
                                Modifier.animateItem(), i == 0, i == m.items.lastIndex && !m.more) {
                                a.music(MusicEvent.Choose(item))
                                follow = true
                            }
                        }
                        item("footer") {
                            when {
                                m.loading -> Row(Modifier.fillMaxWidth().padding(vertical = 25.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text(trf("Loading %s…",m.playlist?.title ?: shelfName(m.shelf)), Modifier.padding(start = 12.dp),
                                        maxLines = 1, style = type.bodyMedium, overflow = TextOverflow.Ellipsis)
                                }
                                m.error != null -> Column {
                                    Text(m.error, Modifier.padding(vertical = 12.dp), style = type.bodyMedium)
                                    Action(tr("Retry"), icons.Refresh, filled = false) {
                                        a.music(if (m.more) MusicEvent.More else MusicEvent.Refresh)
                                    }
                                }
                                m.more -> LaunchedEffect(m.items.size) { a.music(MusicEvent.More) }
                                m.items.isEmpty() && m.playerError == null -> EmptyShelf(m)
                            }
                        }
                    }
                }
            }
        }
        m.controlError?.let { message ->
            LaunchedEffect(message) { delay(4000); a.music(MusicEvent.DismissError) }
            Snackbar(Modifier.align(Alignment.BottomCenter).padding(16.dp), shape = form.panel,
                dismissAction = { IconButton({ a.music(MusicEvent.DismissError) }) { Icon(icons.Close, tr("Dismiss")) } }) {
                Text(message)
            }
        }
    }
}

@Composable
private fun EmptyShelf(m: MusicState) {
    val (glyph, label) = when {
        m.playlist != null -> Icons.AutoMirrored.Outlined.QueueMusic to tr("This playlist is empty")
        m.shelf == Shelf.Liked -> icons.FavoriteBorder to tr("No liked songs yet")
        m.shelf == Shelf.Downloads -> icons.Download to tr("No downloads on this computer")
        else -> Icons.AutoMirrored.Outlined.QueueMusic to tr("No playlists yet")
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(glyph, null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
        Text(label, Modifier.padding(top = 8.dp), style = type.titleMedium, textAlign = TextAlign.Center)
    }
}

// Why a computer that answers shows no library, as title and detail. A locked one holds the right back
// itself, so then no switch is named as the fault.
internal fun libraryOff(d: Desktop): Pair<String,String> =
    if (d.locked) trf("%s is locked",d.name) to ""
    else tr("Share your music library") to trf("Turn on %s.",Pc.music)

@Composable
private fun MusicAccess(s: HubState, a: Actions) {
    val unpaired = s.selected == null
    val off = s.desktop?.let(::libraryOff)
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RecordSleeve(Modifier.fillMaxWidth().height(212.dp))
        Text(when {
            unpaired -> tr("Control music on your PC")
            off != null -> off.first
            else -> trf("Waiting for %s",s.selected?.name)
        }, Modifier.padding(top = 22.dp), style = type.headlineSmall, textAlign = TextAlign.Center)
        Text(when {
            unpaired -> tr("Pair a computer to control RyoTunes and browse its library.")
            off != null -> off.second
            else -> s.offlineReason ?: tr("Looking for your computer on LAN or Tailscale…")
        }, Modifier.padding(top = 8.dp, bottom = 22.dp), style = type.bodyLarge, color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center)
        when {
            unpaired -> Action(tr("Pair a computer"), icons.QrCodeScanner) { a.open(Page.Pair) }
            off == null && s.offlineReason != null -> Action(tr("Try again"), icons.Refresh) { a.refresh() }
        }
    }
}

@Composable
private fun IdlePlayer(d: Desktop, loading: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RecordSleeve(Modifier.size(108.dp, 92.dp))
        Text(if (loading) tr("Opening RyoTunes…") else if (d.controls) trf("Choose a song to play on %s.",d.name)
            else tr("Your music library"), style = type.titleLarge)
    }
}

@Composable
private fun OfflinePlayer(d: Desktop, message: String, a: Actions) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RecordSleeve(Modifier.fillMaxWidth().height(160.dp))
        Text(message, Modifier.padding(vertical = 14.dp), style = type.bodyLarge, textAlign = TextAlign.Center)
        if (d.canLaunchTunes && d.controls) {
            Action(trf("Open RyoTunes on %s",d.name), Icons.AutoMirrored.Outlined.OpenInNew) { a.control("openTunes") }
        } else Action(tr("Try again"), icons.Refresh, filled = false) { a.music(MusicEvent.Refresh) }
    }
}

private fun shelfName(shelf: Shelf) = when (shelf) {
    Shelf.Liked -> tr("Liked")
    Shelf.Downloads -> tr("Downloads")
    Shelf.Playlists -> tr("Playlists")
}

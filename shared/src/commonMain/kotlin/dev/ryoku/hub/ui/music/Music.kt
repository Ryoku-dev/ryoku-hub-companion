package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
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
import kotlinx.coroutines.launch

@Composable
internal fun DesktopMusic(s: HubState, a: Actions) {
    val d = s.desktop
    val m = s.music
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val available = d?.music == true
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 28.dp)) {
            item("masthead") {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Glyph(Icons.AutoMirrored.Outlined.ArrowBack, "Back to Control", a::back)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Desktop music", Modifier.semantics { heading() }, style = type.titleLarge)
                        if (d != null) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(icons.Computer, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                            Text("Plays on ${d.name}", Modifier.padding(start = 6.dp), style = type.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                        }
                    }
                    if (available) Glyph(icons.Refresh, "Refresh library") { a.music(MusicEvent.Refresh) }
                }
            }
            d?.inbox?.filter { it.tune != null }?.let { offers ->
                items(offers, key = { "handoff/${it.id}" }) { offer ->
                    Panel(Modifier.padding(bottom = 8.dp)) { TuneOffer(offer, a) }
                }
            }
            if (d == null || !available) {
                item("connect") { MusicAccess(s, a) }
                return@LazyColumn
            }
            item("player") {
                val failure = m.playerError
                when {
                    m.now != null -> {
                        val album = m.now.art.ifEmpty { m.items.firstOrNull(m.now::matches)?.art.orEmpty() }
                        PlayingField(m, m.now.copy(art = album), d.controls, a)
                    }
                    failure != null -> OfflinePlayer(d, failure, a)
                    else -> IdlePlayer(d, m.loading)
                }
                if (!d.controls) Text("To control playback, turn on Desktop controls in Super + K → Phone.",
                    Modifier.padding(top = 10.dp), color = colors.onSurfaceVariant, style = type.bodyMedium)
            }
            if (m.playerError != null && m.error != null && m.items.isEmpty()) return@LazyColumn
            stickyHeader("shelf") {
                Box(Modifier.fillParentMaxWidth().background(colors.background).padding(vertical = 12.dp)) {
                    if (m.playlist == null) {
                        Sections(Shelf.entries.map { it.name }, m.shelf.ordinal) { index ->
                            a.music(MusicEvent.Browse(Shelf.entries[index]))
                        }
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(Icons.AutoMirrored.Outlined.ArrowBack, "Back to playlists") { a.music(MusicEvent.Back) }
                        Text(m.playlist.title, Modifier.padding(start = 12.dp).semantics { heading() },
                            style = type.titleLarge, overflow = TextOverflow.Ellipsis, maxLines = 2)
                    }
                }
            }
            itemsIndexed(m.items, key = { i, item -> "${m.shelf}/${m.playlist?.id}/$i/${item.id}" }) { i, item ->
                val current = m.now?.matches(item) == true
                val pending = (m.pending as? MusicEvent.Choose)?.item == item
                MusicRow(item, m.media, current, pending, item.playlist || (d.controls && m.pending == null),
                    Modifier.animateItem(), i == 0, i == m.items.lastIndex && !m.more) {
                    a.music(MusicEvent.Choose(item))
                    scope.launch { list.animateScrollToItem(if (item.playlist) 2 + d.inbox.count { it.tune != null } else 0) }
                }
            }
            item("footer") {
                when {
                    m.loading -> Row(Modifier.fillMaxWidth().padding(vertical = 25.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Loading ${m.playlist?.title ?: m.shelf.name}…", Modifier.padding(start = 12.dp),
                            maxLines = 1, style = type.bodyMedium, overflow = TextOverflow.Ellipsis)
                    }
                    m.error != null -> Column {
                        Text(m.error, Modifier.padding(vertical = 12.dp), style = type.bodyMedium)
                        Action("Retry", icons.Refresh, filled = false) {
                            a.music(if (m.more) MusicEvent.More else MusicEvent.Refresh)
                        }
                    }
                    m.more -> LaunchedEffect(m.items.size) { a.music(MusicEvent.More) }
                    m.items.isEmpty() && m.playerError == null -> EmptyShelf(m)
                }
            }
        }
        m.controlError?.let { message ->
            LaunchedEffect(message) { delay(4000); a.music(MusicEvent.DismissError) }
            Snackbar(Modifier.align(Alignment.BottomCenter).padding(16.dp), shape = form.panel,
                dismissAction = { IconButton({ a.music(MusicEvent.DismissError) }) { Icon(icons.Close, "Dismiss") } }) {
                Text(message)
            }
        }
    }
}

@Composable
private fun EmptyShelf(m: MusicState) {
    val (glyph, label) = when {
        m.playlist != null -> Icons.AutoMirrored.Outlined.QueueMusic to "This playlist is empty"
        m.shelf == Shelf.Liked -> icons.FavoriteBorder to "No liked songs yet"
        m.shelf == Shelf.Downloads -> icons.Download to "No downloads on this computer"
        else -> Icons.AutoMirrored.Outlined.QueueMusic to "No playlists yet"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(glyph, null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
        Text(label, Modifier.padding(top = 8.dp), style = type.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MusicAccess(s: HubState, a: Actions) {
    val unpaired = s.selected == null
    val disabled = s.desktop != null
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RecordSleeve(Modifier.fillMaxWidth().height(212.dp))
        Text(when {
            unpaired -> "Bring your library along"
            disabled -> "Share your music library"
            else -> "Waiting for ${s.selected?.name}"
        }, Modifier.padding(top = 22.dp), style = type.headlineSmall, textAlign = TextAlign.Center)
        Text(when {
            unpaired -> "Pair your computer to browse liked songs, downloads and playlists."
            disabled -> "On ${s.desktop?.name}, press Super+K, open Phone and turn on RyoTunes library."
            else -> s.offlineReason ?: "Looking for your computer on LAN or Tailscale…"
        }, Modifier.padding(top = 8.dp, bottom = 22.dp), style = type.bodyLarge, color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center)
        when {
            unpaired -> Action("Pair a computer", icons.QrCodeScanner) { a.open(Page.Pair) }
            !disabled && s.offlineReason != null -> Action("Try again", icons.Refresh) { a.refresh() }
        }
    }
}

@Composable
private fun IdlePlayer(d: Desktop, loading: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RecordSleeve(Modifier.size(108.dp, 92.dp))
        Text(if (loading) "Opening RyoTunes…" else if (d.controls) "Choose a song to play on ${d.name}."
            else "Your music library", style = type.titleLarge)
    }
}

@Composable
private fun OfflinePlayer(d: Desktop, message: String, a: Actions) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RecordSleeve(Modifier.fillMaxWidth().height(160.dp))
        Text(message, Modifier.padding(vertical = 14.dp), style = type.bodyLarge, textAlign = TextAlign.Center)
        if (d.canLaunchTunes && d.controls) {
            Action("Open RyoTunes on ${d.name}", Icons.AutoMirrored.Outlined.OpenInNew) { a.control("openTunes") }
        } else Action("Try again", icons.Refresh, filled = false) { a.music(MusicEvent.Refresh) }
    }
}

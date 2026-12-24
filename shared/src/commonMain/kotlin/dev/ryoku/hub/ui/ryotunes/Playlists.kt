package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal fun playlistCovers(songs: List<RyoTrack>) = songs.asSequence()
    .distinctBy { it.albumId.ifBlank { it.art.ifBlank { it.id } } }.take(4).toList()

private fun playlistSummary(songs: List<RyoTrack>): String {
    val minutes = songs.sumOf { it.durationMs } / 60_000
    return songCount(songs.size) + if (minutes > 0 && songs.all { it.durationMs > 0 }) trf(" · %d min",minutes) else ""
}

@Composable
internal fun PlaylistSleeve(name: String, songs: List<RyoTrack>, a: RyoSession, modifier: Modifier,
                            record: Boolean = false) {
    val covers = remember(songs) { playlistCovers(songs) }
    val image = covers.firstOrNull()?.let { rememberRyoArt(it,a) }
    val shape = form.panel
    Box(modifier.aspectRatio(if (record) 1.38f else 1f),contentAlignment = Alignment.CenterStart) {
        if (record) {
            var reveal by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { reveal = true }
            val slide by animateFloatAsState(if (reveal) 1f else 0f,
                if (form.style == Design.Material) spring(.8f,380f) else tween(form.duration,easing = form.curve))
            val accent by animateColorAsState(ryoAccent(image),tween(form.duration,easing = form.curve))
            Canvas(Modifier.align(Alignment.CenterEnd).fillMaxHeight(.96f).aspectRatio(1f).graphicsLayer {
                translationX = size.width * (slide - 1f) * .38f
                rotationZ = (slide - 1f) * 32f
            }) {
                val radius = size.minDimension / 2
                val sheen = lerp(Ink,accent,.32f)
                drawCircle(Brush.sweepGradient(listOf(Ink,sheen,Ink,Ink,sheen,Ink,Ink)))
                repeat(18) { i ->
                    drawCircle(Ivory.copy(if (i % 6 == 0) .25f else .10f),radius * (.4f + i * .034f),
                        style = Stroke(radius * .007f))
                }
                drawCircle(accent,radius * .33f)
                drawCircle(Ink,radius * .055f)
            }
        }
        @Composable fun Cell(i: Int, tile: Modifier) {
            val track = covers[i]
            val bitmap = if (i == 0) image else rememberRyoArt(track,a)
            val url = a.sheets.credits[track.id]?.art ?: track.art
            val framed = bitmap != null && bitmap.width * 3 == bitmap.height * 4 &&
                "ytimg.com/vi/" in url && url.endsWith("/hqdefault.jpg")
            RyoCover(track,a,if (framed) tile.clipToBounds().scale(4f/3f) else tile,bitmap = bitmap)
        }
        Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(shape)) {
            when (covers.size) {
                0 -> RyoPrint(name.trim().hashCode(),Modifier.fillMaxSize())
                1 -> Cell(0,Modifier.fillMaxSize())
                else -> Row(Modifier.fillMaxSize()) {
                    for (x in 0..1) Column(Modifier.weight(1f)) {
                        for (i in x until covers.size step 2) {
                            Cell(i,Modifier.fillMaxWidth().weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Playlists(groups: List<RyoGroup>, folders: List<RyoFolder>, a: RyoSession, back: () -> Unit,
                       open: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var folderSheet by remember { mutableStateOf(false) }
    val matches = remember(groups,query) { groups.asReversed().filter { it.title.contains(query.trim(),true) } }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Header(tr("Playlists"),back)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(a::pickFolder) { Text(tr("Scan folder")) }
            TextButton(a::pickPlaylist) { Text(tr("Import M3U")) }
            if (folders.isNotEmpty()) TextButton({ folderSheet = true }) { Text(tr("Scanned folders")) }
            TextButton({ a.excludeFolder(null) }) { Text(tr("Restore excluded folders")) }
        }
        if (groups.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp,Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                PlaylistSleeve("RyoTunes",emptyList(),a,Modifier.widthIn(max = 220.dp).fillMaxWidth(.72f),record = true)
                Text(tr("Your first playlist"),Modifier.padding(vertical = 10.dp),style = type.headlineSmall)
                Action(tr("New playlist"),icons.Add) { a.sheets.naming = true }
                Action(tr("Add by link"),icons.Link,filled = false) { a.sheets.importing = true }
            }
            return@Column
        }
        if (keepFilter(query,groups.size,6)) MusicSearch(query,tr("Filter playlists"),{ query = it })
        LazyVerticalGrid(GridCells.Adaptive(128.dp),Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp,bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { Action(tr("New"),icons.Add) { a.sheets.naming = true } }
                    Box(Modifier.weight(1f)) { Action(tr("By link"),icons.Link,filled = false) { a.sheets.importing = true } }
                }
            }
            items(matches,key = { it.id }) { list ->
                Column(Modifier.animateItem().clip(form.panel).clickable { open(list.id) }.padding(bottom = 4.dp)) {
                    Box {
                        PlaylistSleeve(list.title,list.songs,a,Modifier.fillMaxWidth())
                        if (list.songs.isNotEmpty()) IconButton({ a.listen(list.songs) },
                            Modifier.align(Alignment.BottomEnd).padding(6.dp).size(48.dp).background(Ink.copy(.80f),form.action)) {
                            Icon(icons.PlayArrow,trf("Play %s",list.title),Modifier.size(28.dp),tint = Ivory)
                        }
                    }
                    Text(list.title,Modifier.padding(top = 9.dp),style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                    Text((if (list.id.startsWith("m3u:")) tr("From folder") else tr("On this phone")) +
                        " · " + playlistSummary(list.songs),color = colors.onSurfaceVariant,style = type.bodyMedium)
                }
            }
            if (matches.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptySongs(a,true) }
        }
    }
    if (folderSheet) MusicSheet({ folderSheet = false }) {
        Text(tr("Scanned folders"),Modifier.padding(horizontal = 20.dp),style = type.headlineSmall)
        folders.forEach { folder ->
            Item(icons.Folder,folder.name,tr("Updates when this folder changes")) {
                TextButton({
                    folderSheet = false
                    a.forgetFolder(folder.uri)
                }) { Text(tr("Stop")) }
            }
        }
    }
}

@Composable
internal fun PlaylistHero(name: String, songs: List<RyoTrack>, a: RyoSession, card: YouTubeCard? = null,
                          actions: @Composable RowScope.() -> Unit) {
    val artwork = if (card != null && card.cover.isNotBlank()) listOf(card.artwork) else songs
    val detail = card?.subtitle?.takeIf { it.isNotBlank() }
        ?: if (card != null && songs.isEmpty()) "" else remember(songs) { playlistSummary(songs) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp,vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        PlaylistSleeve(name,artwork,a,Modifier.widthIn(max = 236.dp).fillMaxWidth(.72f),record = true)
        Text(name,Modifier.padding(top = 14.dp),style = type.headlineSmall,textAlign = TextAlign.Center,
            maxLines = 2,overflow = TextOverflow.Ellipsis)
        if (detail.isNotBlank()) Text(detail,style = type.bodyMedium,color = colors.onSurfaceVariant,maxLines = 2,
            overflow = TextOverflow.Ellipsis,textAlign = TextAlign.Center)
        Row(Modifier.padding(top = 12.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)) {
            if (songs.isNotEmpty()) {
                FilledIconButton({ a.listen(songs) },Modifier.size(56.dp),shape = form.action) {
                    Icon(icons.PlayArrow,tr("Play all"),Modifier.size(32.dp))
                }
                FilledTonalIconButton({ a.listen(songs,mixed = true) },Modifier.size(48.dp),shape = form.action) {
                    Icon(icons.Shuffle,tr("Shuffle all"))
                }
            }
            actions()
        }
    }
}

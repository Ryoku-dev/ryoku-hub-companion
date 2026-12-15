package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
internal fun Listen(index: RyoIndex,data: RyoLibrary,a: RyoSession,active: String?,open: OpenShelf,explore: () -> Unit) {
    val local = index.newest
    val recent = index.recent
    val featured = recent.firstOrNull() ?: local.firstOrNull()
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(top = 12.dp,bottom = 20.dp)) {
        if (featured == null) {
            item("start") { FirstRecord(a,data.loading,explore) }
            return@LazyColumn
        }
        item("spotlight") {
            Spotlight(featured,a,active == featured.id,recent.isNotEmpty()) {
                if (active == featured.id) a.showPlayer()
                else a.listen(recent.ifEmpty { local })
            }
        }
        item("saved") {
            Row(Modifier.padding(horizontal = 18.dp,vertical = 12.dp),horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                @Composable fun RowScope.Shortcut(liked: Boolean) {
                    val shelf = if (liked) RyoShelf.Liked else RyoShelf.Lists
                    Row(Modifier.weight(1f).clip(form.panel).background(colors.surfaceContainer)
                        .clickable { open(shelf,null) }.padding(horizontal = 14.dp,vertical = 17.dp),
                        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Icon(if (liked) Icons.Filled.Favorite else icons.LibraryMusic,null,Modifier.size(21.dp),tint = colors.primary)
                        Text(if (liked) "Liked" else "Playlists",Modifier.weight(1f),style = type.titleMedium,maxLines = 1)
                        Text((if (liked) index.liked.size else index.playlists.size).toString(),
                            style = type.bodyMedium,color = colors.onSurfaceVariant)
                    }
                }
                Shortcut(true)
                Shortcut(false)
            }
        }
        if (recent.size > 2) item("recent") {
            ShelfTitle(RyoShelf.Recent) { open(RyoShelf.Recent,null) }
            Covers(recent.drop(1),a) { i -> a.listen(recent,i+1) }
        }
        if (index.albums.isNotEmpty()) item("albums") {
            ShelfTitle(RyoShelf.Albums) { open(RyoShelf.Albums,null) }
            val groups = index.albums.take(12)
            Covers(groups.map { it.songs.first() },a,albums = true) { i -> open(RyoShelf.Albums,groups[i].id) }
        }
        if (local.isNotEmpty()) {
            item("added") { ShelfTitle(RyoShelf.Added) { open(RyoShelf.Added,null) } }
            itemsIndexed(local.take(8),key = { _,item -> "added/${item.id}" }) { i,item ->
                SongRow(item,data,a,active) { a.listen(local,i) }
            }
        } else item("add") {
            Box(Modifier.padding(18.dp)) {
                Action(if (a.access) "Pick audio files" else "Find music on this phone",icons.FolderOpen) {
                    if (a.access) a.pickMusic() else a.allowMusic()
                }
            }
        }
    }
}

@Composable
private fun ShelfTitle(shelf: RyoShelf,open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(start = 18.dp,end = 14.dp,top = 9.dp,bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(shelf.label,Modifier.weight(1f).semantics { heading() },style = type.headlineSmall)
        Icon(icons.ChevronRight,"All ${shelf.label.lowercase()}",tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun Covers(tracks: List<RyoTrack>,a: RyoSession,albums: Boolean = false,choose: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(tracks.take(12),key = { _,t -> t.id }) { i,track ->
            Column(Modifier.width(136.dp).clip(form.panel).clickable { choose(i) }.padding(bottom = 8.dp)) {
                RyoCover(track,a,Modifier.size(136.dp).clip(form.panel))
                Text(if (albums) track.album.ifBlank { "Unknown album" } else track.title,Modifier.padding(top = 8.dp),
                    style = type.titleMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text(track.byline(),style = type.bodyMedium,color = colors.onSurfaceVariant,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Spotlight(track: RyoTrack,a: RyoSession,current: Boolean,history: Boolean,open: () -> Unit) {
    val image = rememberRyoArt(track,a)
    val accent by animateColorAsState(ryoAccent(image),tween(form.duration))
    val base = lerp(colors.surface,accent,.18f)
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(form.shape(form.dialog)).background(base)
        .clickable(onClick = open)) {
        Box(Modifier.align(Alignment.CenterEnd).size(222.dp).offset(x = 58.dp).rotate(12f)) {
            RyoCover(track,a,Modifier.matchParentSize().clip(form.panel),bitmap = image)
        }
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to base,.34f to base,.78f to base.copy(.22f),1f to base.copy(.05f))))
        Column(Modifier.padding(20.dp).fillMaxWidth(.66f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(when { current -> "IN YOUR PLAYER"; history -> "PLAY AGAIN"; else -> "JUST ADDED" },
                style = type.labelSmall,color = accent)
            Text(track.title,style = type.headlineLarge.copy(fontSize = 29.sp,lineHeight = 32.sp),
                maxLines = 2,overflow = TextOverflow.Ellipsis)
            Text(track.byline(),style = type.bodyMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.background(colors.onSurface,form.action).padding(horizontal = 16.dp,vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (current) icons.GraphicEq else icons.PlayArrow,null,Modifier.size(20.dp),tint = colors.background)
                Text(if (current) "Open player" else "Play",Modifier.padding(start = 6.dp),style = type.labelLarge,
                    color = colors.background)
            }
        }
    }
}

@Composable
private fun FirstRecord(a: RyoSession,loading: Boolean,explore: () -> Unit) {
    val tint = colors.primary
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f,spring(.76f,145f)) }
    Column(Modifier.padding(horizontal = 18.dp),horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().heightIn(max = 282.dp).aspectRatio(1.42f)
            .clip(form.shape(form.dialog)).background(Brush.linearGradient(listOf(colors.surfaceContainer,colors.primaryContainer))),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val edge = size.minDimension
                repeat(16) { i -> drawCircle(tint.copy(.12f),edge*(.55f+i*.046f),center,style = Stroke(1.dp.toPx())) }
            }
            Canvas(Modifier.fillMaxHeight(.73f).aspectRatio(1f).graphicsLayer {
                translationX = size.width * .31f * entrance.value
                rotationZ = 125f * entrance.value
            }) {
                val r = size.width / 2
                drawCircle(Brush.sweepGradient(listOf(Ink,Color(0xff434048),Ink,Ink,Color(0xff413f45),Ink)))
                repeat(22) { i -> drawCircle(Ivory.copy(.13f),r*(.4f+.025f*i),style = Stroke(r*.005f)) }
                drawCircle(Sun,r*.36f)
                drawCircle(Ink,r*.06f)
            }
            RyoPrint(18,Modifier.fillMaxHeight(.76f).aspectRatio(1f).graphicsLayer {
                translationX = -size.width * .24f * entrance.value
                rotationZ = -9f * entrance.value
            }.shadow(10.dp,form.shape(4)))
        }
        Text("Your music, here.",Modifier.padding(top = 22.dp),style = type.headlineLarge)
        Text(if (a.access) "Add an audio file or find a live station."
            else "Play music stored on this phone, even offline.",
            Modifier.padding(top = 5.dp,bottom = 22.dp),style = type.bodyMedium,color = colors.onSurfaceVariant)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            Action(if (a.access) "Pick audio files" else "Find music on this phone",icons.LibraryMusic) {
                if (a.access) a.pickMusic() else a.allowMusic()
            }
            if (!a.access) {
                Spacer(Modifier.height(9.dp))
                Action("Pick audio files",icons.FolderOpen,filled = false,onClick = a::pickMusic)
            }
        }
        TextButton(explore,Modifier.padding(top = 9.dp)) {
            Icon(icons.Radio,null,Modifier.size(19.dp))
            Text("Explore music and radio",Modifier.padding(start = 9.dp))
        }
    }
}

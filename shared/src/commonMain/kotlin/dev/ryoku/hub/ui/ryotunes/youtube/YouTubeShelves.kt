package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ChartPager(page: YouTubePage,a: RyoSession,active: String?,featured: Boolean = false) {
    val songs = page.songs
    val pager = rememberPagerState { if (featured) 1 else songs.size }
    HorizontalPager(pager,contentPadding = PaddingValues(start = 18.dp,end = if (featured) 18.dp else 30.dp),pageSpacing = 10.dp) { i ->
        val song = songs[i]
        val art = rememberRyoArt(song,a,true)
        val tint by animateColorAsState(ryoAccent(art))
        Box(Modifier.fillMaxWidth().heightIn(min = 194.dp).clip(form.shape(form.dialog))
            .background(lerp(Ink,tint,.34f)).combinedClickable(onLongClick = { a.options(song) },onClick = {
                if (active == song.id) a.toggle() else a.listen(songs,i)
            })) {
            if (art != null) Image(art,null,Modifier.matchParentSize(),contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                listOf(Ink.copy(.50f),Color.Transparent,Ink.copy(.64f),Ink.copy(.94f)))))
            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (featured) "YouTube Music" else "#${i+1}   ${page.heading}",color = Ivory,style = type.labelLarge,maxLines = 1,overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(49.dp))
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(song.title,style = type.headlineSmall,color = Ivory,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        Text(song.byline(),color = Ivory.copy(.88f),style = type.bodyMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                    Icon(if (active == song.id) icons.GraphicEq else icons.PlayArrow,trf("Play %s",song.title),
                        Modifier.background(Ivory,form.action).padding(10.dp).size(27.dp),tint = Ink)
                }
            }
        }
    }
}

@Composable
internal fun CollectionShelf(shelf: YouTubeShelf,a: RyoSession,enter: (YouTubeCard) -> Unit) {
    MusicHeading(shelf.title.ifBlank { tr("On YouTube Music") })
    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp),horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        items(shelf.cards,key = { it.id }) { card ->
            Column(Modifier.width(132.dp).clip(form.panel).clickable { enter(card) }.padding(bottom = 4.dp)) {
                Cover(card,a,Modifier.size(132.dp))
                Spacer(Modifier.height(8.dp))
                CardName(card)
            }
        }
    }
}

@Composable
private fun Cover(card: YouTubeCard,a: RyoSession,modifier: Modifier) {
    RyoCover(card.artwork,a,modifier.clip(if (card.artist) form.action else form.panel))
}

@Composable
private fun CardName(card: YouTubeCard) {
    Text(card.title,style = type.titleMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
    if (card.subtitle.isNotBlank()) Text(card.subtitle,style = type.bodyMedium,color = colors.onSurfaceVariant,
        maxLines = 1,overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun ResultRow(card: YouTubeCard,a: RyoSession,enter: (YouTubeCard) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { enter(card) }.padding(horizontal = 18.dp,vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        if (card.artist || card.album) Cover(card,a,Modifier.size(58.dp))
        else PlaylistSleeve(card.title,listOf(card.artwork),a,Modifier.width(86.dp),record = true)
        Column(Modifier.weight(1f)) { CardName(card) }
        Icon(icons.ChevronRight,null,tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun CollectionHeader(card: YouTubeCard,songs: List<RyoTrack>,a: RyoSession,
    loadAll: (suspend () -> List<RyoTrack>)? = null) {
    if (!card.artist && !card.album) {
        PlaylistHero(card.title,songs,a,card) {
            if (songs.isNotEmpty()) {
                DownloadButton(a,songs,loadAll)
                IconButton({ a.sheets.adding = songs }) { Icon(icons.LibraryAdd,tr("Add to playlist")) }
                IconButton({ a.shareList(card.title,songs) }) { Icon(icons.Share,tr("Share songs")) }
            }
        }
        return
    }
    Column(Modifier.padding(horizontal = 18.dp,vertical = 10.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(card,a,Modifier.size(108.dp))
            Column(Modifier.weight(1f)) {
                Text(card.title,style = type.headlineSmall,maxLines = 3,overflow = TextOverflow.Ellipsis)
                if (card.subtitle.isNotBlank()) Text(card.subtitle,style = type.bodyMedium,color = colors.onSurfaceVariant,maxLines = 2,overflow = TextOverflow.Ellipsis)
            }
            if (!card.artist && songs.isNotEmpty()) IconButton({ a.shareList(card.title,songs) }) {
                Icon(icons.Share,tr("Share songs"))
            }
        }
        if (songs.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button({ a.listen(songs) },Modifier.weight(1f),shape = form.action) {
                Icon(icons.PlayArrow,null)
                Text(if (card.artist) tr("Top songs") else tr("Play"),Modifier.padding(start = 5.dp))
            }
            IconButton({ a.listen(songs,mixed = true) }) { Icon(icons.Shuffle,tr("Shuffle")) }
            if (!card.artist) DownloadButton(a,songs,loadAll)
            IconButton({ a.sheets.adding = songs }) { Icon(icons.LibraryAdd,tr("Add to playlist")) }
            if (card.artist) IconButton({ a.shareList(card.title,songs) }) { Icon(icons.Share,tr("Share songs")) }
        }
    }
}

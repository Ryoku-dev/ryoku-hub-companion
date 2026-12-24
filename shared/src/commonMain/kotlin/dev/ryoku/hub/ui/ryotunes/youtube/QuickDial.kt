package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal fun quickDial(index: RyoIndex, feed: List<RyoTrack>): List<RyoTrack> {
    val sources = listOf(index.recent, index.top, index.liked, feed, index.newest)
        .map { it.asSequence().filterNot { song -> song.isDesktopPreview }.iterator() }
    val picks = linkedMapOf<String,RyoTrack>()
    val order = intArrayOf(0,1,2,3,0,1,3,2,4)
    while (picks.size < 27 && sources.any { it.hasNext() }) {
        for (slot in order) {
            val source = sources[slot]
            while (source.hasNext()) {
                val track = source.next()
                if (track.id in picks) continue
                picks[track.id] = track
                break
            }
            if (picks.size == 27) break
        }
    }
    return picks.values.toList()
}

internal fun fillDial(visible: List<RyoTrack>, picks: List<RyoTrack>) =
    (visible + picks).distinctBy { it.id }.take(27)

internal fun dialSeed(index: RyoIndex,feed: List<RyoTrack>) =
    sequenceOf(index.top,index.liked,index.recent,index.newest,feed).flatMap { it.asSequence() }
        .firstOrNull { !it.isDesktopPreview && it.youtubeId != null }

@Composable
internal fun rememberDial(index: RyoIndex,feed: List<RyoTrack>,a: RyoSession): List<RyoTrack> {
    var visible by remember { mutableStateOf(quickDial(index,emptyList())) }
    val library by rememberUpdatedState(index)
    fun fill(mix: List<RyoTrack>) {
        if (visible.size == 27) return
        val picks = quickDial(library,mix.filterNot { it.video } + feed + mix)
        visible = fillDial(visible,picks)
    }
    LaunchedEffect(index) { if (feed.isEmpty()) fill(emptyList()) }
    LaunchedEffect(feed) {
        if (feed.isEmpty() || visible.size == 27) return@LaunchedEffect
        delay(1400)
        fill(emptyList())
    }
    val seed = remember(index,feed) { dialSeed(index,feed) }
    LaunchedEffect(seed) {
        if (seed == null || visible.size == 27) return@LaunchedEffect
        val mix = try {
            val audio = if (seed.video || "ytimg.com/" in seed.art) {
                val songs = a.recordings(seed)
                songs.find { it.sameRecording(seed) } ?: songs.firstOrNull() ?: seed
            } else seed
            audio.youtubeId?.let { a.youtube(YouTubeSection.Radio,it).songs }.orEmpty()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
        fill(mix)
    }
    return visible
}

@Composable
internal fun QuickDial(tracks: List<RyoTrack>, a: RyoSession, active: String?) {
    val pager = rememberPagerState { maxOf(1,(tracks.size + 8) / 9) }
    Column {
        Row(Modifier.padding(horizontal = 18.dp,vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Quick dial"),Modifier.weight(1f),style = type.headlineSmall)
            if (pager.pageCount > 1) Row(Modifier.semantics {
                stateDescription = trf("Page %d of %d",pager.currentPage + 1,pager.pageCount)
            },horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(pager.pageCount) { i ->
                    val selected = i == pager.currentPage
                    val width by animateDpAsState(if (selected) 22.dp else 7.dp, tween(form.press,easing = form.curve))
                    Box(Modifier.size(width,6.dp).background(if (selected) colors.primary else colors.outlineVariant, form.action))
                }
            }
        }
        HorizontalPager(pager,contentPadding = PaddingValues(horizontal = 16.dp),pageSpacing = 14.dp,
            verticalAlignment = Alignment.Top) { page ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in 0..2) {
                    val start = page * 9 + row * 3
                    if (tracks.isNotEmpty() && start >= tracks.size) break
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) { col ->
                            val i = start + col
                            val song = tracks.getOrNull(i)
                            if (tracks.isEmpty()) Box(Modifier.weight(1f).aspectRatio(1f)
                                .background(colors.surfaceContainerHigh,form.panel))
                            else if (song == null) Spacer(Modifier.weight(1f))
                            else key(song.id) {
                                val source = remember { MutableInteractionSource() }
                                val pressed by source.collectIsPressedAsState()
                                val scale by animateFloatAsState(if (pressed) .95f else 1f,
                                    if (form.style == Design.Material) spring(.65f,760f) else tween(form.press,easing = form.curve))
                                Box(Modifier.weight(1f).aspectRatio(1f).scale(scale).clip(form.panel)
                                    .combinedClickable(source,LocalIndication.current,role = Role.Button,onLongClickLabel = tr("Track options"),
                                        onLongClick = { a.options(song) }, onClickLabel = tr("Play"),
                                        onClick = { a.listen(tracks,i) })) {
                                    RyoCover(song,a,Modifier.matchParentSize())
                                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                                        0f to Color.Transparent,.4f to Color.Transparent,1f to Ink.copy(.95f))))
                                    if (song.id == active) Icon(icons.GraphicEq,tr("Current track"),
                                        Modifier.padding(6.dp).background(colors.primary,form.action).padding(4.dp).size(17.dp),
                                        tint = colors.onPrimary)
                                    Column(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                                        Text(song.title,style = type.labelLarge,color = Ivory,maxLines = 1,overflow = TextOverflow.Ellipsis)
                                        Text(song.byline(),style = type.bodySmall,color = Ivory.copy(.84f),
                                            maxLines = 1,overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

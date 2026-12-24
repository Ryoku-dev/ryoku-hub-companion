package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

internal fun List<RyoLine>.lyricAt(positionMs: Long) =
    indexOfLast { it.timeMs != null && it.timeMs <= positionMs }

internal fun RyoPlayback.playNextSlot(from: Int): Int? = when {
    current == null || from !in queue.indices || from == index || from == index + 1 -> null
    from < index -> index
    else -> index + 1
}

@Composable
internal fun RyoLyrics(track: RyoTrack, positionMs: Long, actions: RyoActions) {
    val loaded by produceState<List<RyoLine>?>(null) {
        value = try {
            actions.lyrics(track)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    val lines = loaded
    if (lines.isNullOrEmpty()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            if (lines == null) CircularProgressIndicator()
            else {
                Icon(icons.Lyrics, null, Modifier.size(40.dp), tint = colors.onSurfaceVariant)
                Text(tr("No lyrics for this track"), style = type.titleMedium)
            }
        }
        return
    }
    val synced = lines.first().timeMs != null
    val active = if (synced) lines.lyricAt(positionMs) else -1
    val state = rememberLazyListState(initialFirstVisibleItemIndex = active.coerceAtLeast(0))
    FollowingList(state, active, synced) { follow ->
        itemsIndexed(lines) { index, line ->
            val current = synced && active == index
            val ink by animateColorAsState(when {
                current -> colors.primary
                !synced -> colors.onSurface
                else -> colors.onSurfaceVariant
            }, tween(form.duration, easing = form.curve))
            val tap = if (line.timeMs == null) Modifier else Modifier
                .semantics { selected = current }
                .clickable(role = Role.Button, onClickLabel = trf("Seek to %s",ryoTime(line.timeMs))) {
                    actions.seek(line.timeMs)
                    follow()
                }
            Text(line.text, Modifier.fillMaxWidth().clip(form.panel).then(tap).padding(horizontal = 12.dp, vertical = 10.dp),
                style = if (synced) type.headlineSmall else type.titleLarge,
                fontWeight = if (synced) FontWeight.Bold else FontWeight.Medium, color = ink)
        }
    }
}

@Composable
private fun FollowingList(
    state: LazyListState, active: Int, syncedLyrics: Boolean = false,
    content: LazyListScope.(follow: () -> Unit) -> Unit
) {
    var follow by remember { mutableStateOf(true) }
    val scrolling by state.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(scrolling) { if (scrolling) follow = false }
    LaunchedEffect(follow, active) {
        if (follow && active >= 0) state.animateScrollToItem(active)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val top = if (syncedLyrics) maxHeight * .29f else 8.dp
        val bottom = if (syncedLyrics) maxHeight * .60f else if (follow || active < 0) 8.dp else 60.dp
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = top, bottom = bottom)) {
            content { follow = true }
        }
        if (!follow && active >= 0) {
            Button({ follow = true }, Modifier.align(Alignment.BottomEnd).padding(6.dp), shape = form.action) {
                Icon(icons.MyLocation, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (syncedLyrics) tr("Follow lyrics") else tr("Current track"))
            }
        }
    }
}

@Composable
internal fun RyoQueue(player: RyoPlayback, actions: RyoActions) {
    val queue = player.queue
    val state = rememberLazyListState(initialFirstVisibleItemIndex = player.index)
    var from by remember(queue) { mutableIntStateOf(-1) }
    var to by remember(queue) { mutableIntStateOf(-1) }
    var offset by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(0) }
    FollowingList(state, player.index) { follow ->
        itemsIndexed(queue) { index, track ->
            if (index == player.radioStart) Text(tr("Radio"), Modifier.padding(8.dp).semantics { heading() },
                style = type.titleMedium)
            val dragging = index == from
            val current = index == player.index
            val shift by animateFloatAsState(when {
                from < 0 -> 0f
                index in (from + 1)..to -> -height.toFloat()
                index in to until from -> height.toFloat()
                else -> 0f
            }, if (from < 0) snap() else tween(form.press, easing = form.curve))
            val surface = when {
                dragging -> colors.surfaceContainerHighest
                current -> colors.primaryContainer
                else -> Color.Transparent
            }
            Row(Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f)
                .graphicsLayer { translationY = if (dragging) offset else shift }
                .clip(form.panel).background(surface).padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).semantics { selected = current }
                    .clickable(role = Role.Button) {
                        if (current) actions.toggle() else actions.jump(index)
                        follow()
                    }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(44.dp).clip(form.panel), contentAlignment = Alignment.Center) {
                        RyoCover(track, actions, Modifier.fillMaxSize())
                        if (current) {
                            Box(Modifier.matchParentSize().background(Ink.copy(.58f)))
                            Icon(if (player.playing) icons.GraphicEq else icons.Pause, tr("Current song"), tint = Ivory)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(track.title, style = type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val length = if (track.durationMs > 0) ryoTime(track.durationMs) else ""
                        val detail = if (length.isBlank()) track.byline() else "${track.byline()} · $length"
                        Text(detail, style = type.bodyMedium, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                QueueMenu(player, index, track, actions)
                if (queue.size > 1) Icon(icons.DragHandle, tr("Drag to reorder"),
                    Modifier.size(48.dp).pointerInput(index, queue) {
                        var center = 0f
                        detectVerticalDragGestures(onDragStart = start@{
                            val row = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return@start
                            center = row.offset + row.size / 2f
                            height = row.size
                            offset = 0f
                            from = index
                            to = index
                        }, onDragCancel = { from = -1 }, onDragEnd = {
                            if (from >= 0 && from != to) actions.move(from, to)
                            from = -1
                        }) { change, amount ->
                            change.consume()
                            offset += amount
                            to = state.layoutInfo.visibleItemsInfo.minByOrNull {
                                abs(it.offset + it.size / 2f - (center + offset))
                            }?.index ?: index
                        }
                    }.padding(12.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun QueueMenu(player: RyoPlayback, index: Int, track: RyoTrack, actions: RyoActions) {
    var open by remember(track.id) { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(icons.MoreVert, trf("Queue options for %s",track.title)) }
        DropdownMenu(open, { open = false }, shape = form.panel) {
            val next = player.playNextSlot(index)
            if (index >= player.radioStart) DropdownMenuItem({ Text(tr("Add to queue")) }, {
                open = false
                actions.promote(index)
            }, leadingIcon = { Icon(icons.Add, null) })
            if (index != player.index && next != null) DropdownMenuItem({ Text(tr("Play next")) }, {
                if (next == player.radioStart) actions.promote(index) else actions.move(index, next)
                open = false
            }, leadingIcon = { Icon(icons.QueuePlayNext, null) })
            if (index > 0) DropdownMenuItem({ Text(tr("Move up")) }, {
                actions.move(index, index - 1)
                open = false
            }, leadingIcon = { Icon(icons.ArrowUpward, null) })
            if (index < player.queue.lastIndex && index + 1 != player.radioStart) DropdownMenuItem({ Text(tr("Move down")) }, {
                actions.move(index, index + 1)
                open = false
            }, leadingIcon = { Icon(icons.ArrowDownward, null) })
            DropdownMenuItem({ Text(tr("Track options")) }, {
                open = false
                actions.options(track)
            }, leadingIcon = { Icon(icons.MoreHoriz, null) })
            DropdownMenuItem({ Text(tr("Remove from queue")) }, {
                open = false
                actions.remove(index)
                if (player.queue.size == 1) actions.closePlayer()
            }, leadingIcon = { Icon(icons.RemoveCircleOutline, null) })
        }
    }
}

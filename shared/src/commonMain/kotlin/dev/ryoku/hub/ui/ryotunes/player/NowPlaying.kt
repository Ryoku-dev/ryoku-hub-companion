package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

internal enum class RyoPanel { Cover, Lyrics, Queue }
internal val RyoPlayback.canSkip get() = current != null && (index < queue.lastIndex || repeat == RyoRepeat.All)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RyoNowPlaying(
    player: RyoPlayback, library: RyoLibrary, actions: RyoActions,
    levels: StateFlow<FloatArray>
) {
    val current = player.current
    val credits = current?.let { (actions as? RyoSession)?.sheets?.credits?.get(it.id) }
    val track = remember(current,credits) {
        if (credits == null) current else current?.withCredits(listOf(credits))
    }
    if (track == null) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            IconButton(actions::closePlayer) { Icon(icons.KeyboardArrowDown, tr("Minimize player")) }
            if (player.error != null) Text(player.error, Modifier.align(Alignment.Center).padding(24.dp))
            else CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        return
    }
    var watching by remember(track.id) { mutableStateOf(false) }
    val videoContent = remember(actions,track.id) {
        movableContentOf<RyoPlayback> { active ->
            (actions as? RyoSession)?.Video(active,Modifier.fillMaxSize()) { watching = false }
        }
    }
    var panel by rememberSaveable { mutableStateOf(RyoPanel.Cover) }
    BackHandler(panel != RyoPanel.Cover) { panel = RyoPanel.Cover }
    LaunchedEffect(track.radio) {
        if (track.radio && panel == RyoPanel.Lyrics) panel = RyoPanel.Cover
    }
    val image = rememberRyoArt(track, actions, large = true)
    val accent by animateColorAsState(ryoAccent(image), tween(form.duration, easing = form.curve))
    val ground = colors.background
    val wash = if (form.style == Design.Lithic) .10f else .27f
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
        lerp(ground, accent, wash), lerp(ground, accent, wash / 3), ground
    ))).safeDrawingPadding().padding(horizontal = 16.dp)) {
        val wide = maxWidth >= 500.dp && maxWidth > maxHeight
        val compact = if (wide) maxHeight < 404.dp else maxHeight < 640.dp
        val details = wide || panel == RyoPanel.Cover
        val controlLimit = maxHeight * .62f
        val middle: @Composable (Modifier) -> Unit = { modifier ->
            Crossfade(panel, modifier, animationSpec = tween(form.duration / 2)) { page ->
                when (page) {
                    RyoPanel.Cover -> if (watching && actions is RyoSession) {
                        videoContent(player)
                    } else PlayerCover(track, player.playing || player.loading, actions, image)
                    RyoPanel.Queue -> RyoQueue(player, actions)
                    RyoPanel.Lyrics -> key(track.id) { RyoLyrics(track, player.positionMs, actions) }
                }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = if (compact) 4.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 12.dp, Alignment.CenterVertically)) {
                if (details) PlayerTitle(track, track.id in library.likes, actions, compact)
                RyoTimeline(player, track, levels, accent, actions)
                RyoTransport(player, actions, accent, compact)
                RyoTools(player, actions, panel) { panel = if (panel == it) RyoPanel.Cover else it }
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 60.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton({
                    if (panel == RyoPanel.Cover) actions.closePlayer() else panel = RyoPanel.Cover
                }) {
                    if (panel == RyoPanel.Cover) Icon(icons.KeyboardArrowDown, tr("Minimize player"), Modifier.size(30.dp))
                    else Icon(icons.Close, tr("Back to artwork"))
                }
                if (panel == RyoPanel.Cover && track.youtubeId != null && actions is RyoSession &&
                    (watching || maxOf(track.durationMs,player.durationMs) <= 1_800_000L)) {
                    SongVideoToggle(watching) { watching = !watching }
                } else Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val heading = when (panel) {
                        RyoPanel.Cover -> if (track.radio) tr("Live radio") else if (track.youtubeId != null) "YouTube Music" else tr("Now playing")
                        RyoPanel.Queue -> trf("Queue  ·  %d / %d",player.index + 1,player.queue.size)
                        RyoPanel.Lyrics -> tr("Lyrics")
                    }
                    val lithic = form.style == Design.Lithic
                    Text(if (lithic) heading.uppercase() else heading, style = if (lithic) type.labelSmall else type.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = if (!details) track.title else ""
                    if (subtitle.isNotBlank()) Text(subtitle, style = type.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ actions.options(track, nowPlaying = true) }) { Icon(icons.MoreVert, tr("Track options")) }
            }
            if (wide) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                middle(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.weight(1.15f).fillMaxHeight())
            } else {
                middle(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.widthIn(max = 520.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
                    .heightIn(max = controlLimit))
            }
        }
        if (!watching || panel != RyoPanel.Cover) player.error?.let { message ->
            Snackbar(Modifier.align(Alignment.TopCenter).padding(top = 54.dp), shape = form.panel, actionOnNewLine = true, action = {
                Row {
                    if (track.youtubeId != null && actions is RyoSession) TextButton({ actions.openYouTube(track) }) { Text(tr("Open YouTube")) }
                    if (player.canSkip) TextButton(actions::next) { Text(tr("Next song")) }
                }
            }, dismissAction = {
                IconButton(actions::clearError) { Icon(icons.Close, tr("Dismiss")) }
            }) { Text(message) }
        }
    }
}

@Composable
private fun PlayerCover(track: RyoTrack, playing: Boolean, actions: RyoActions, image: ImageBitmap?) {
    val scale by animateFloatAsState(if (playing) 1f else .91f,
        if (form.style == Design.Material) spring(.8f, 380f) else tween(form.duration, easing = form.curve))
    val shape = form.shape(form.dialog)
    Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
        Crossfade(track to image, Modifier.sizeIn(maxWidth = 510.dp, maxHeight = 510.dp).aspectRatio(1f).scale(scale)
            .playerGestures(track, actions, expanded = true)
            .shadow(when (form.style) {
                Design.Material -> 10.dp
                Design.Adwaita -> 4.dp
                else -> 0.dp
            }, shape)
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = if (playing) tr("Pause") else tr("Play"), onClick = actions::toggle),
            animationSpec = tween(form.duration, easing = form.curve)) {
            RyoCover(it.first, actions, Modifier.fillMaxSize(), large = true, bitmap = it.second)
        }
    }
}

@Composable
private fun Modifier.playerGestures(track: RyoTrack, actions: RyoActions, expanded: Boolean): Modifier {
    var drag by remember(track.id) { mutableStateOf(Offset.Zero) }
    val shift by animateOffsetAsState(drag, when {
        drag != Offset.Zero -> snap()
        form.style == Design.Material -> spring(.8f, 380f)
        else -> tween(form.press, easing = form.curve)
    })
    return graphicsLayer {
        translationX = shift.x
        translationY = shift.y
    }.pointerInput(track.id, actions, expanded) {
        var offset = Offset.Zero
        val threshold = 38.dp.toPx()
        val motion = coroutineContext[MotionDurationScale]
        detectDragGestures(onDragStart = { offset = Offset.Zero }, onDragCancel = { drag = Offset.Zero }, onDragEnd = {
            drag = Offset.Zero
            if (abs(offset.x) > abs(offset.y)) {
                if (offset.x < -threshold) actions.next()
                else if (offset.x > threshold) actions.previous()
            } else if (expanded && offset.y > threshold) actions.closePlayer()
            else if (!expanded && offset.y < -threshold) actions.showPlayer()
        }) { change, delta ->
            change.consume()
            offset += delta
            if (motion?.scaleFactor != 0f) {
                val limit = if (expanded) 40.dp.toPx() else 14.dp.toPx()
                val x = (offset.x * .3f).coerceIn(-limit, limit)
                val y = (offset.y * .3f).coerceIn(-limit, limit)
                drag = if (abs(offset.x) > abs(offset.y)) Offset(x, 0f) else Offset(0f, y)
            }
        }
    }
}

@Composable
internal fun RyoMiniPlayer(player: RyoPlayback, actions: RyoActions) {
    val track = player.current ?: return
    val image = rememberRyoArt(track, actions)
    val accent by animateColorAsState(ryoAccent(image), tween(form.duration))
    val duration = player.durationMs.takeIf { it > 0 } ?: track.durationMs
    val edged = form.style == Design.Lithic || form.style == Design.Fluent
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .playerGestures(track, actions, expanded = false),
        shape = form.panel, color = lerp(colors.surface, accent, .13f),
        border = if (edged) BorderStroke(1.dp, colors.outlineVariant) else null) {
        BoxWithConstraints(Modifier.clickable(role = Role.Button, onClickLabel = tr("Open player"), onClick = actions::showPlayer)) {
            val previous = maxWidth >= 360.dp
            Column {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RyoCover(track, actions, Modifier.size(44.dp).clip(form.panel), bitmap = image)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(track.title, style = type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (player.error == null) Text(if (player.loading) tr("Buffering…") else track.byline(),
                        style = type.bodyMedium, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // A song that will not play offers the one after it in place of the two arrows.
                val skip = player.error != null && player.canSkip
                if (previous && !skip) IconButton(actions::previous) { Icon(icons.SkipPrevious, tr("Previous track")) }
                IconButton(actions::toggle) {
                    Crossfade(player.playing || player.loading, animationSpec = tween(form.press, easing = form.curve)) {
                        Icon(if (it) icons.Pause else icons.PlayArrow, if (it) tr("Pause") else tr("Play"), Modifier.size(30.dp))
                    }
                }
                if (skip) TextButton(actions::next, Modifier.heightIn(min = 48.dp), shape = form.action) { Text(tr("Next song")) }
                else IconButton(actions::next, enabled = player.canSkip) { Icon(icons.SkipNext, tr("Next track")) }
            }
            // Under the whole row, where no button can cut the reason short, and clear of the tabs' fade.
            player.error?.let { Text(it, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                style = type.bodyMedium, color = colors.onSurfaceVariant) }
            }
            if (!track.radio && duration > 0) {
                val progress = playbackFraction(player, duration, playbackMotion(player.playing && !player.loading))
                Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp)) {
                    val width = size.width * progress.floatValue
                    val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - width else 0f
                    drawRect(accent, Offset(left, 0f), size.copy(width = width))
                }
            }
        }
    }
}

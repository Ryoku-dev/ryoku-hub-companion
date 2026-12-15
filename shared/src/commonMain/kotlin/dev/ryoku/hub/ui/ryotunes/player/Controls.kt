package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun PlayerTitle(track: RyoTrack, liked: Boolean, actions: RyoActions, compact: Boolean) {
    val material = form.style == Design.Material
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(track.title, style = if (compact) type.titleLarge else type.headlineSmall,
                fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            Text(track.byline(), color = colors.onSurfaceVariant, style = type.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconToggleButton(liked, { actions.like(track) }) {
            AnimatedContent(liked, transitionSpec = {
                val rise = if (material) scaleIn(spring(.6f, 800f), .5f) else EnterTransition.None
                (rise + fadeIn(tween(120))) togetherWith fadeOut(tween(80))
            }) {
                Icon(if (it) Icons.Filled.Favorite else icons.FavoriteBorder,
                    if (it) "Remove from liked" else "Like", Modifier.size(28.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RyoTimeline(
    player: RyoPlayback, track: RyoTrack, levels: StateFlow<FloatArray>, accent: Color, actions: RyoActions
) {
    val duration = player.durationMs.takeIf { it > 0 } ?: track.durationMs
    val playing = player.playing && !player.loading
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        if (track.radio || duration <= 0) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LiveBars(levels, playing, accent, 1f, Modifier.weight(1f))
                Text(when {
                    player.loading -> "Buffering…"
                    track.radio -> "Live"
                    else -> ryoTime(player.positionMs)
                }, style = type.labelMedium, color = colors.onSurfaceVariant)
            }
        } else {
            var scrub by remember(track.id) { mutableStateOf<Float?>(null) }
            val value = scrub ?: (player.positionMs / duration.toFloat()).coerceIn(0f, 1f)
            val elapsed = ryoTime(scrub?.let { (duration * it).toLong() } ?: player.positionMs)
            val total = ryoTime(duration)
            Slider(value, { scrub = it }, Modifier.fillMaxWidth().semantics {
                contentDescription = "Seek"
                stateDescription = "$elapsed of $total"
            }, onValueChangeFinished = {
                scrub?.let { actions.seek((duration * it).toLong()) }
                scrub = null
            }, thumb = {
                Box(Modifier.size(5.dp, 36.dp).background(accent, form.action))
            }, track = {
                LiveBars(levels, playing && scrub == null, accent, it.value, Modifier.fillMaxWidth())
            })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(elapsed, style = type.labelMedium, color = if (scrub == null) colors.onSurfaceVariant else accent)
                if (player.loading) Text("Buffering…", style = type.labelMedium, color = colors.onSurfaceVariant)
                Text(total, style = type.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LiveBars(
    levels: StateFlow<FloatArray>, playing: Boolean, accent: Color, fraction: Float, modifier: Modifier
) {
    val reduced by produceState(false) {
        val scale = coroutineContext[MotionDurationScale]
        snapshotFlow { scale?.scaleFactor == 0f }.collect { value = it }
    }
    val audio = if (playing && !reduced && LocalWindowInfo.current.isWindowFocused) levels.collectAsState() else null
    val cap = if (form.style == Design.Lithic) StrokeCap.Butt else StrokeCap.Round
    val muted = colors.onSurface.copy(alpha = .23f)
    Canvas(modifier.height(32.dp)) {
        val bands = audio?.value
        val count = bands?.size?.takeIf { it > 0 } ?: 36
        val pitch = size.width / count
        val width = (pitch * .56f).coerceAtMost(5.dp.toPx())
        val progress = size.width * fraction
        repeat(count) { i ->
            val x = (i + .5f) * pitch
            if (fraction < 1f && kotlin.math.abs(x - progress) < width) return@repeat
            val peak = bands?.getOrNull(i)?.coerceIn(0f, 1f) ?: 0f
            val height = 1.dp.toPx() + (size.height / 2 - width) * peak
            drawLine(if (x < progress) accent else muted,
                Offset(x, center.y - height), Offset(x, center.y + height), width, cap)
        }
    }
}

@Composable
internal fun RyoTransport(player: RyoPlayback, actions: RyoActions, accent: Color, compact: Boolean) {
    val repeat = player.repeat
    val pause = player.playing || player.loading
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        IconToggleButton(player.shuffle, { actions.shuffle() }) {
            Icon(icons.Shuffle, "Shuffle", tint = if (player.shuffle) accent else colors.onSurfaceVariant)
        }
        IconButton(actions::previous) { Icon(icons.SkipPrevious, "Previous track", Modifier.size(34.dp)) }
        val source = remember { MutableInteractionSource() }
        val down by source.collectIsPressedAsState()
        val material = form.style == Design.Material
        val cut = form.style == Design.Lithic
        val radius by animateDpAsState(when {
            down -> form.pressed.dp
            pause && material -> form.tile.dp
            else -> form.button.coerceAtMost(36).dp
        }, if (material) spring(.6f, 800f) else tween(form.press, easing = form.curve))
        val shape = if (cut) CutCornerShape(radius) else RoundedCornerShape(radius)
        val sink by animateDpAsState(if (cut && down) 1.dp else 0.dp, tween(form.press))
        val ink = if (accent.luminance() > .18f) Color.Black else Color.White
        Box(Modifier.weight(1f, fill = false).widthIn(max = if (compact) 84.dp else 100.dp)
            .fillMaxWidth().height(if (compact) 56.dp else 72.dp)
            .clip(shape).background(accent).clickable(source, LocalIndication.current,
                role = Role.Button, onClick = actions::toggle), contentAlignment = Alignment.Center) {
            Crossfade(pause, Modifier.offset(y = sink), animationSpec = tween(form.press)) {
                Icon(if (it) icons.Pause else icons.PlayArrow, if (it) "Pause" else "Play",
                    Modifier.size(if (compact) 34.dp else 40.dp), tint = ink)
            }
        }
        IconButton(actions::next, enabled = player.canSkip) { Icon(icons.SkipNext, "Next track", Modifier.size(34.dp)) }
        IconButton(actions::repeat, Modifier.semantics {
            stateDescription = when (repeat) {
                RyoRepeat.Off -> "Off"
                RyoRepeat.All -> "All tracks"
                RyoRepeat.One -> "One track"
            }
        }) {
            Icon(if (repeat == RyoRepeat.One) icons.RepeatOne else icons.Repeat, "Repeat",
                tint = if (repeat == RyoRepeat.Off) colors.onSurfaceVariant else accent)
        }
    }
}

@Composable
internal fun RyoTools(player: RyoPlayback, actions: RyoActions, panel: RyoPanel, select: (RyoPanel) -> Unit) {
    val radio = player.current?.radio == true
    val timer = player.sleepMinutes
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labels = maxWidth >= 248.dp + 120.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            if (!radio) {
                PlayerTab(icons.Lyrics, "Lyrics", panel == RyoPanel.Lyrics, labels) { select(RyoPanel.Lyrics) }
                var speedMenu by remember { mutableStateOf(false) }
                Box {
                    TextButton({ speedMenu = true }, shape = form.action, modifier = Modifier.semantics {
                        contentDescription = "Playback speed"
                        stateDescription = speedLabel(player.speed)
                    }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(speedLabel(player.speed), color = colors.onSurface, style = type.labelLarge)
                    }
                    DropdownMenu(speedMenu, { speedMenu = false }, shape = form.panel) {
                        for (speed in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) {
                            DropdownMenuItem({ Text(if (speed == 1f) "Normal" else speedLabel(speed)) }, {
                                speedMenu = false
                                actions.speed(speed)
                            }, trailingIcon = { if (player.speed == speed) Icon(icons.Check, null) })
                        }
                    }
                }
            }
            IconButton(actions::connectDevices) { Icon(icons.SpeakerGroup,"Connect devices") }
            Box {
                var sleepMenu by remember { mutableStateOf(false) }
                IconButton({ sleepMenu = true }, Modifier.semantics {
                    contentDescription = "Sleep timer"
                    stateDescription = sleepLabel(timer)
                }) {
                    if (timer > 0) Text("${timer}m", style = type.labelMedium, color = colors.primary)
                    else Icon(icons.Bedtime, null, tint = if (timer == 0) colors.onSurface else colors.primary)
                }
                DropdownMenu(sleepMenu, { sleepMenu = false }, shape = form.panel) {
                    for (minutes in listOf(0, -1, 5, 10, 15, 30, 45, 60, 90)) {
                        if (radio && minutes == -1) continue
                        DropdownMenuItem({ Text(sleepLabel(minutes)) }, {
                            sleepMenu = false
                            actions.sleep(minutes)
                        }, trailingIcon = { if (timer == minutes) Icon(icons.Check, null) })
                    }
                }
            }
            PlayerTab(Icons.AutoMirrored.Outlined.QueueMusic, "Queue", panel == RyoPanel.Queue, labels) {
                select(RyoPanel.Queue)
            }
        }
    }
}

@Composable
private fun PlayerTab(icon: ImageVector, title: String, active: Boolean, labels: Boolean, open: () -> Unit) {
    val tint by animateColorAsState(if (active) colors.onPrimaryContainer else colors.onSurface, tween(form.press))
    val fill by animateColorAsState(if (active) colors.primaryContainer else Color.Transparent, tween(form.press))
    Row(Modifier.heightIn(min = 48.dp).clip(form.action).background(fill)
        .semantics { selected = active }
        .clickable(role = Role.Tab, onClick = open).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, title.takeUnless { labels }, tint = tint)
        if (labels) Text(title, style = type.labelLarge, color = tint)
    }
}

private fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"
private fun sleepLabel(minutes: Int) = when (minutes) {
    0 -> "Off"
    -1 -> "End of track"
    1 -> "1 minute"
    else -> "$minutes minutes"
}

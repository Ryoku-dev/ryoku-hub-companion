package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun PlayerTitle(track: RyoTrack, liked: Boolean, actions: RyoActions, compact: Boolean) {
    val material = form.style == Design.Material
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val link = track.youtubeUrl
            val related = if (link != null && actions is RyoSession) Modifier
                .clickable(onClickLabel = tr("Show related songs")) {
                    actions.sheets.sharedLink = link
                    actions.closePlayer()
                }.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically) else Modifier
            Text(track.title, related,style = if (compact) type.titleLarge else type.headlineSmall,
                fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (actions is RyoSession && !track.radio && (track.artist.isNotBlank() || track.album.isNotBlank())) {
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
                    if (track.artist.isNotBlank()) Text(track.artist,Modifier.clip(form.action)
                        .clickable(onClickLabel = tr("View artist")) { actions.browseArtist(track) }
                        .padding(vertical = 12.dp),color = colors.primary, style = type.bodyLarge)
                    if (track.album.isNotBlank()) {
                        if (track.artist.isNotBlank()) Text("  ·  ",color = colors.onSurfaceVariant)
                        Text(track.album,Modifier.clip(form.action)
                            .clickable(onClickLabel = tr("View album")) { actions.browseAlbum(track) }
                            .padding(vertical = 12.dp), color = colors.onSurfaceVariant,style = type.bodyLarge)
                    }
                }
            } else Text(track.byline(), color = colors.onSurfaceVariant, style = type.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconToggleButton(liked, { actions.like(track) }) {
            AnimatedContent(liked, transitionSpec = {
                val rise = if (material) scaleIn(spring(.6f, 800f), .5f) else EnterTransition.None
                (rise + fadeIn(tween(120))) togetherWith fadeOut(tween(80))
            }) {
                Icon(if (it) Icons.Filled.Favorite else icons.FavoriteBorder,
                    if (it) tr("Remove from liked") else tr("Like"), Modifier.size(28.dp))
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
    val playing = playbackMotion(player.playing && !player.loading)
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        if (track.radio || duration <= 0) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LiveBars(levels, playing, accent, Modifier.weight(1f))
                Text(when {
                    player.loading -> tr("Buffering…")
                    track.radio -> tr("Live")
                    else -> ryoTime(player.positionMs)
                }, style = type.labelMedium, color = colors.onSurfaceVariant)
            }
        } else {
            var scrub by remember(track.id) { mutableStateOf<Float?>(null) }
            val progress = playbackFraction(player, duration, playing && scrub == null)
            val value = scrub ?: (player.positionMs / duration.toFloat()).coerceIn(0f, 1f)
            val elapsed = ryoTime(scrub?.let { (duration * it).toLong() } ?: player.positionMs)
            val total = ryoTime(duration)
            Slider(value, { scrub = it }, Modifier.fillMaxWidth().semantics {
                contentDescription = tr("Seek")
                stateDescription = trf("%s of %s",elapsed,total)
            }, onValueChangeFinished = {
                scrub?.let { actions.seek((duration * it).toLong()) }
                scrub = null
            }, thumb = {
                Spacer(Modifier.size(5.dp, 36.dp))
            }, track = {
                LiveBars(levels, playing && scrub == null, accent, Modifier.fillMaxWidth()) { scrub ?: progress.floatValue }
            })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(elapsed, style = type.labelMedium, color = if (scrub == null) colors.onSurfaceVariant else accent)
                if (player.loading) Text(tr("Buffering…"), style = type.labelMedium, color = colors.onSurfaceVariant)
                Text(total, style = type.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LiveBars(
    levels: StateFlow<FloatArray>, playing: Boolean, accent: Color, modifier: Modifier,
    progress: (() -> Float)? = null
) {
    val audio = if (playing) levels.collectAsState() else null
    val smooth = remember(audio) { mutableStateOf(FloatArray(0), neverEqualPolicy()) }
    if (audio != null) LaunchedEffect(audio) {
        var last = 0L
        while (true) withFrameMillis { now ->
            smooth.value = smooth.value.followLevels(audio.value, now - last)
            last = now
        }
    }
    val cap = if (form.style == Design.Lithic) StrokeCap.Butt else StrokeCap.Round
    val muted = colors.onSurface.copy(alpha = .23f)
    val shape = form.action
    Canvas(modifier.height(36.dp)) {
        val bands = smooth.value
        val count = bands.size.takeIf { it > 0 } ?: 36
        val pitch = size.width / count
        val width = (pitch * .56f).coerceAtMost(5.dp.toPx())
        val rtl = layoutDirection == LayoutDirection.Rtl
        val fraction = progress?.invoke() ?: 1f
        val edge = size.width * if (rtl) 1f - fraction else fraction
        repeat(count) { i ->
            val x = (i + .5f) * pitch
            if (progress != null && kotlin.math.abs(x - edge) < width + 3.dp.toPx()) return@repeat
            val peak = bands.getOrNull(i)?.coerceIn(0f, 1f) ?: 0f
            val height = 1.dp.toPx() + (size.height / 2 - width) * peak
            drawLine(if ((x < edge) != rtl) accent else muted,
                Offset(x, center.y - height), Offset(x, center.y + height), width, cap)
        }
        if (progress != null) {
            val thumb = 5.dp.toPx()
            translate(left = edge - thumb / 2) {
                drawOutline(shape.createOutline(size.copy(width = thumb), layoutDirection, this), accent)
            }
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
            Icon(icons.Shuffle, tr("Shuffle"), tint = if (player.shuffle) accent else colors.onSurfaceVariant)
        }
        IconButton(actions::previous) { Icon(icons.SkipPrevious, tr("Previous track"), Modifier.size(34.dp)) }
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
                Icon(if (it) icons.Pause else icons.PlayArrow, if (it) tr("Pause") else tr("Play"),
                    Modifier.size(if (compact) 34.dp else 40.dp), tint = ink)
            }
        }
        IconButton(actions::next, enabled = player.canSkip) { Icon(icons.SkipNext, tr("Next track"), Modifier.size(34.dp)) }
        IconButton(actions::repeat, Modifier.semantics {
            stateDescription = when (repeat) {
                RyoRepeat.Off -> tr("Off")
                RyoRepeat.All -> tr("All tracks")
                RyoRepeat.One -> tr("One track")
            }
        }) {
            Icon(if (repeat == RyoRepeat.One) icons.RepeatOne else icons.Repeat, tr("Repeat"),
                tint = if (repeat == RyoRepeat.Off) colors.onSurfaceVariant else accent)
        }
    }
}

@Composable
internal fun RyoTools(player: RyoPlayback, actions: RyoActions, panel: RyoPanel, select: (RyoPanel) -> Unit) {
    val radio = player.current?.radio == true
    val timer = player.sleepMinutes
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 11 letters is "Lyrics" plus "Queue": longer translations need that much more room
        val room = ((tr("Lyrics").length + tr("Queue\u0004tab").length) / 11f).coerceAtLeast(1f)
        val labels = maxWidth >= 248.dp + 120.dp * LocalDensity.current.fontScale * room
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            if (!radio) {
                PlayerTab(icons.Lyrics, tr("Lyrics"), panel == RyoPanel.Lyrics, labels) { select(RyoPanel.Lyrics) }
                var speedMenu by remember { mutableStateOf(false) }
                Box {
                    TextButton({ speedMenu = true }, shape = form.action, modifier = Modifier.semantics {
                        contentDescription = tr("Playback speed")
                        stateDescription = speedLabel(player.speed)
                    }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(speedLabel(player.speed), color = colors.onSurface, style = type.labelLarge)
                    }
                    DropdownMenu(speedMenu, { speedMenu = false }, shape = form.panel) {
                        for (speed in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) {
                            DropdownMenuItem({ Text(if (speed == 1f) tr("Normal") else speedLabel(speed)) }, {
                                speedMenu = false
                                actions.speed(speed)
                            }, trailingIcon = { if (player.speed == speed) Icon(icons.Check, null) })
                        }
                    }
                }
            }
            IconButton(actions::connectDevices) { Icon(icons.SpeakerGroup,tr("Connect devices")) }
            Box {
                var sleepMenu by remember { mutableStateOf(false) }
                IconButton({ sleepMenu = true }, Modifier.semantics {
                    contentDescription = tr("Sleep timer")
                    stateDescription = sleepLabel(timer)
                }) {
                    if (timer > 0) Text(trf("%dm",timer), style = type.labelMedium, color = colors.primary)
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
            PlayerTab(Icons.AutoMirrored.Outlined.QueueMusic, tr("Queue\u0004tab"), panel == RyoPanel.Queue, labels) {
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
    0 -> tr("Off")
    -1 -> tr("End of track")
    1 -> tr("1 minute")
    else -> trf("%d minutes",minutes)
}

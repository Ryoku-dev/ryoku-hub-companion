package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable
internal fun PlayingField(m: MusicState, now: NowPlaying, controls: Boolean, a: Actions, locked: Boolean) {
    val image = albumArt(m.media, now.art)
    val shape = when (form.style) {
        Design.Material -> form.shape(form.dialog)
        Design.Lithic -> CutCornerShape(form.tile.dp, 0.dp, form.tile.dp, 0.dp)
        else -> form.panel
    }
    val edged = form.style == Design.Lithic || form.style == Design.Fluent
    Surface(Modifier.fillMaxWidth(), shape = shape, color = colors.surface,
        border = if (edged) BorderStroke(1.dp, colors.outlineVariant) else null) {
        Box {
            Crossfade(image, Modifier.matchParentSize(), animationSpec = tween(form.duration)) { art ->
                if (art != null) Image(art, null, Modifier.fillMaxSize().blur(36.dp).alpha(.22f),
                    contentScale = ContentScale.Crop)
            }
            Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
                colors.primary.copy(.12f), colors.surface.copy(.65f), colors.surface.copy(.35f)))))
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                TrackIdentity(now, image)
                if (!locked) Spectrum(m.media, now.playing)
                if (now.durationMs > 0L) key(now.id) { SeekBar(now, m.pending, controls, a) }
                if (controls) Transport(now.playing, m.pending == null, a)
                if (controls) now.volume?.let { level ->
                    key(now.id) {
                        var drag by remember { mutableStateOf<Float?>(null) }
                        val shown = drag ?: (m.pending as? MusicEvent.Volume)?.percent?.toFloat() ?: level.toFloat()
                        Text(trf("Computer volume %d%%",shown.toInt()))
                        Slider(value = shown, onValueChange = { drag = it }, valueRange = 0f..100f,
                            modifier = Modifier.semantics { contentDescription = tr("Computer volume") },
                            enabled = m.pending == null, onValueChangeFinished = {
                                drag?.toInt()?.takeIf { it != level }?.let { a.music(MusicEvent.Volume(it)) }
                                drag = null
                            })
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackIdentity(now: NowPlaying, image: ImageBitmap?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val duration = form.duration
    val curve = form.curve
    val engraved = form.style == Design.Lithic
    val accent = musicAccent()
    val label = if (expanded) tr("Collapse artwork") else tr("Expand artwork")
    AnimatedContent(expanded, Modifier.fillMaxWidth().clip(form.panel)
        .clickable(role = Role.Button, onClickLabel = label) { expanded = !expanded },
        transitionSpec = {
            (fadeIn(tween(duration / 2, duration / 3)) + scaleIn(tween(duration, easing = curve), .95f))
                .togetherWith(fadeOut(tween(duration / 3))).using(SizeTransform(clip = true) { _, _ ->
                    tween(duration, easing = curve)
                })
        }) { large ->
        if (large) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                val title = if (now.playing) tr("Now playing") else tr("Paused")
                Text(if (engraved) title.uppercase() else title,
                    Modifier.weight(1f), style = if (engraved) type.labelSmall else type.labelLarge)
                Icon(icons.CloseFullscreen, null, Modifier.size(20.dp))
            }
            val breathing by animateFloatAsState(if (now.playing) 1f else .92f, tween(duration, easing = curve))
            Album(Modifier.widthIn(max = 300.dp).fillMaxWidth(.84f).aspectRatio(1f).scale(breathing)
                .shadow(6.dp, form.panel), image)
            Text(now.title, Modifier.padding(top = 18.dp), style = type.headlineSmall,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (now.artist.isNotBlank()) Text(now.artist, style = type.bodyLarge, textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Album(Modifier.fillMaxWidth(.37f).aspectRatio(1f), image)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(if (now.playing) accent else colors.outline, form.action))
                    Text(if (now.playing) tr("Playing") else tr("Paused"), Modifier.weight(1f).padding(start = 7.dp),
                        color = colors.onSurfaceVariant, style = type.labelMedium)
                    Icon(icons.OpenInFull, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                }
                Crossfade(now.title to now.artist, Modifier.padding(top = 6.dp), animationSpec = tween(form.press)) {
                    Column {
                        Text(it.first, style = type.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (it.second.isNotBlank()) Text(it.second, style = type.bodyMedium,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun Transport(playing: Boolean, enabled: Boolean, a: Actions) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val cut = form.style == Design.Lithic
    val material = form.style == Design.Material
    val corner by animateDpAsState(when {
        pressed -> form.pressed.dp
        playing && material -> form.tile.dp
        else -> form.button.coerceAtMost(28).dp
    }, if (material) spring(.6f, 800f) else tween(form.press, easing = form.curve))
    val shape = if (cut) CutCornerShape(corner) else RoundedCornerShape(corner)
    val sink by animateDpAsState(if (cut && pressed) 1.dp else 0.dp, tween(form.press))
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
        IconButton({ a.music(MusicEvent.Previous) }, enabled = enabled) {
            Icon(icons.SkipPrevious, tr("Previous song"), Modifier.size(32.dp))
        }
        Box(Modifier.size(86.dp, 56.dp).clip(shape).background(colors.primary)
            .clickable(interaction, LocalIndication.current, enabled, role = Role.Button) {
                a.music(MusicEvent.Toggle)
            }, contentAlignment = Alignment.Center) {
            Crossfade(playing, Modifier.offset(y = sink), animationSpec = tween(form.press)) {
                Icon(if (it) icons.Pause else icons.PlayArrow, if (it) tr("Pause") else tr("Play"),
                    Modifier.size(32.dp), tint = colors.onPrimary)
            }
        }
        IconButton({ a.music(MusicEvent.Next) }, enabled = enabled) {
            Icon(icons.SkipNext, tr("Next song"), Modifier.size(32.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(now: NowPlaying, pending: MusicEvent?, controls: Boolean, a: Actions) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    val position = (pending as? MusicEvent.Seek)?.positionMs ?: now.positionMs
    val value = scrub ?: (position / now.durationMs.toFloat()).coerceIn(0f, 1f)
    val interaction = remember { MutableInteractionSource() }
    val accent = musicAccent()
    val dim = colors.outline
    val wavy = form.style == Design.Material && now.playing && value in 0.10f..0.95f && scrub == null
    val wave = if (wavy) rememberInfiniteTransition().animateFloat(0f, 1f,
        infiniteRepeatable(tween(1000, easing = LinearEasing))) else null
    val stroke = if (form.style == Design.Lithic) StrokeCap.Butt else StrokeCap.Round
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(trackTime(scrub?.let { (it * now.durationMs).toLong() } ?: position), style = type.labelMedium)
        Slider(value, { scrub = it }, Modifier.weight(1f).semantics { contentDescription = tr("Seek on computer") },
            enabled = controls && pending == null, interactionSource = interaction, onValueChangeFinished = {
                scrub?.let { a.music(MusicEvent.Seek((it * now.durationMs).toLong())) }
                scrub = null
            }, thumb = {
                Box(Modifier.size(5.dp, 24.dp).background(accent, form.action))
            }, track = { slider ->
                Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                    val x = size.width * slider.value
                    val width = 4.dp.toPx()
                    val gap = 7.dp.toPx()
                    val y = size.height / 2
                    if (x + gap < size.width) drawLine(dim, Offset(x + gap, y), Offset(size.width, y), width, stroke)
                    if (x <= gap) return@Canvas
                    if (wave == null) drawLine(accent, Offset(0f, y), Offset(x - gap, y), width, stroke)
                    else {
                        val phase = wave.value
                        val path = Path()
                        val steps = ceil((x - gap) / 2.dp.toPx()).toInt()
                        for (i in 0..steps) {
                            val u = (x - gap) * i / steps
                            val v = y + 3.dp.toPx() * sin((u / 40.dp.toPx() - phase) * (2f * PI.toFloat()))
                            if (i == 0) path.moveTo(u, v) else path.lineTo(u, v)
                        }
                        drawPath(path, accent, style = Stroke(width, cap = stroke))
                    }
                }
            })
        Text(trackTime(now.durationMs), style = type.labelMedium)
    }
}

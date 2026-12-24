package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.time.TimeSource

@Composable
internal fun Spectrum(media: MusicMedia?, playing: Boolean) {
    var curve by rememberSaveable { mutableStateOf(false) }
    var bands by remember(media) { mutableStateOf(floatArrayOf()) }
    LaunchedEffect(media, playing) {
        if (!playing || media == null) {
            bands = floatArrayOf()
            return@LaunchedEffect
        }
        val scale = coroutineContext[MotionDurationScale]
        var misses = 0
        while (isActive) {
            if (scale?.scaleFactor == 0f) {
                bands = floatArrayOf()
                delay(2000)
                continue
            }
            val sample = media.levels()
            misses = if (sample.isEmpty()) misses + 1 else 0
            if (misses == 0 || misses >= 4) bands = sample
            delay(when {
                misses == 0 -> 95L
                misses < 5 -> 125L
                else -> { misses = 0; 3000L }
            })
        }
    }
    AnimatedVisibility(bands.isNotEmpty()) {
        val live = bands
        val mix = remember { Animatable(1f) }
        var previous by remember { mutableStateOf(floatArrayOf()) }
        var target by remember { mutableStateOf(floatArrayOf()) }
        LaunchedEffect(live) {
            previous = FloatArray(live.size) { i ->
                val start = previous.getOrNull(i) ?: 0f
                start + ((target.getOrNull(i) ?: 0f) - start) * mix.value
            }
            target = FloatArray(live.size) { i -> ((live[i] - .03f).coerceAtLeast(0f) / .97f).pow(1.35f) }
            mix.snapTo(0f)
            mix.animateTo(1f, tween(110, easing = LinearOutSlowInEasing))
        }
        val ink = musicAccent()
        val path = remember { Path() }
        val peaks = remember { PeakCaps() }
        Row(Modifier.fillMaxWidth().height(62.dp).padding(top = 6.dp).clip(form.panel)
            .semantics { stateDescription = if (curve) tr("Spectrum curve") else tr("Spectrum bars") }
            .clickable(role = Role.Button, onClickLabel = tr("Switch visualizer")) { curve = !curve },
            verticalAlignment = Alignment.CenterVertically) {
            Crossfade(curve, Modifier.weight(1f).fillMaxHeight().padding(vertical = 5.dp),
                animationSpec = tween(form.press)) { smooth ->
                Canvas(Modifier.fillMaxSize()) {
                    val amount = mix.value
                    val start = previous
                    val end = target
                    if (end.isEmpty() || start.size != end.size) return@Canvas
                    val count = (size.width / 9.dp.toPx()).roundToInt().coerceIn(2, 128)
                    val elapsed = peaks.clock.elapsedNow().inWholeMilliseconds
                    val step = size.width / count
                    val width = step * .67f
                    val floor = 2.dp.toPx()
                    path.reset()
                    var lastY = size.height
                    repeat(count) { i ->
                        val pos = i * (end.size - 1f) / (count - 1)
                        val lo = pos.toInt()
                        val hi = min(lo + 1, end.lastIndex)
                        val a = start[lo] + (end[lo] - start[lo]) * amount
                        val b = start[hi] + (end[hi] - start[hi]) * amount
                        val level = a + (b - a) * (pos - lo)
                        val y = (size.height - floor) * (1f - level)
                        if (smooth) {
                            val x = size.width * i / (count - 1)
                            val mid = x - size.width * .5f / (count - 1)
                            if (i == 0) path.moveTo(0f, y) else path.cubicTo(mid, lastY, mid, y, x, y)
                            lastY = y
                        } else {
                            val x = step * i
                            val cut = min(width, size.height - y)
                            path.reset()
                            path.moveTo(x, size.height)
                            path.lineTo(x, y)
                            path.lineTo(x + width - cut, y)
                            path.lineTo(x + width, y + cut)
                            path.lineTo(x + width, size.height)
                            path.close()
                            drawPath(path, ink.copy(.55f + .45f * level))
                            val peak = peaks.at(i, level, elapsed)
                            if (peak > .025f) {
                                val cap = ((size.height - floor) * (1f - peak) - floor * 1.5f).coerceAtLeast(0f)
                                drawRect(ink, Offset(x, cap), Size(width, floor))
                            }
                        }
                    }
                    if (smooth) {
                        drawPath(path, ink, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
                        path.lineTo(size.width, size.height)
                        path.lineTo(0f, size.height)
                        path.close()
                        drawPath(path, Brush.verticalGradient(listOf(ink.copy(.55f), ink.copy(.03f))))
                    }
                }
            }
            Icon(if (curve) icons.Equalizer else icons.GraphicEq, tr("Switch visualizer"),
                Modifier.padding(start = 14.dp, end = 4.dp).size(21.dp), tint = colors.onSurfaceVariant)
        }
    }
}

private class PeakCaps {
    val clock = TimeSource.Monotonic.markNow()
    private val heights = FloatArray(128)
    private val times = LongArray(128)

    fun at(index: Int, level: Float, time: Long): Float {
        val fall = (time - times[index] - 140L).coerceAtLeast(0L) / 550f
        val cap = heights[index] - fall * fall
        if (cap > level) return cap
        heights[index] = level
        times[index] = time
        return level
    }
}

package dev.ryoku.hub.ui

import androidx.compose.runtime.*
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalWindowInfo
import kotlin.math.abs

internal class PlaybackHead {
    private var anchor = -1L
    private var anchorFrame = 0L
    private var lastFrame = 0L
    private var position = 0.0

    fun frame(sample: Long, nowMs: Long, speed: Float): Double {
        if (sample != anchor) {
            anchor = sample
            anchorFrame = nowMs
        }
        val target = anchor + (nowMs - anchorFrame).coerceIn(0, 600) * speed.toDouble()
        val delta = (nowMs - lastFrame).coerceAtLeast(0)
        val next = position + delta * speed.toDouble()
        position = when {
            lastFrame == 0L || abs(next - target) > 450 -> target
            nowMs - anchorFrame >= 600 -> target
            else -> next + (target - next) * (delta / 120.0).coerceAtMost(1.0)
        }
        lastFrame = nowMs
        return position
    }
}

@Composable
internal fun playbackMotion(playing: Boolean): Boolean {
    if (!playing || !LocalWindowInfo.current.isWindowFocused) return false
    val reduced by produceState(false) {
        val scale = coroutineContext[MotionDurationScale]
        snapshotFlow { scale?.scaleFactor == 0f }.collect { value = it }
    }
    return !reduced
}

@Composable
internal fun playbackFraction(player: RyoPlayback, duration: Long, animate: Boolean): FloatState {
    val sample by rememberUpdatedState(player.positionMs)
    fun fraction(ms: Double) = (ms / duration).toFloat().coerceIn(0f, 1f)
    val progress = remember(player.current?.id, duration, animate, player.speed, if (animate) null else sample) {
        mutableFloatStateOf(fraction(sample.toDouble()))
    }
    if (animate) LaunchedEffect(progress) {
        val head = PlaybackHead()
        while (true) withFrameMillis { progress.floatValue = fraction(head.frame(sample, it, player.speed)) }
    }
    return progress
}

internal fun FloatArray.followLevels(target: FloatArray, elapsedMs: Long): FloatArray {
    if (size != target.size) return target.copyOf()
    val delta = elapsedMs.coerceIn(1,60)
    for (i in indices) {
        val tau = if (target[i] > this[i]) 32f else 96f
        this[i] += (target[i] - this[i]) * (delta / tau).coerceAtMost(1f)
    }
    return this
}

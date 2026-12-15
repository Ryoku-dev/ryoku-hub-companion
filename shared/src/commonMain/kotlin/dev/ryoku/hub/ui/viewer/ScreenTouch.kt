package dev.ryoku.hub.ui

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlin.math.*

internal data class Viewport(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun transform(area: IntSize, picture: Size, center: Offset, pan: Offset, factor: Float): Viewport {
        val next = (scale * factor).coerceIn(1f,5f)
        if (next == 1f) return Viewport()
        val anchor = center - Offset(area.width/2f,area.height/2f)
        val move = anchor - (anchor - offset) * (next/scale) + pan
        val x = max(0f,(picture.width * next - area.width)/2)
        val y = max(0f,(picture.height * next - area.height)/2)
        return Viewport(next, Offset(move.x.coerceIn(-x,x),move.y.coerceIn(-y,y)))
    }

    fun point(area: IntSize, picture: Size, finger: Offset, gesture: PointGesture, clamp: Boolean = false): PadEvent.Point? {
        if (picture.isEmpty()) return null
        val local = (finger - Offset(area.width/2f,area.height/2f) - offset) / scale
        val x = local.x / picture.width + .5f
        val y = local.y / picture.height + .5f
        if (!clamp && (x !in 0f..1f || y !in 0f..1f)) return null
        return PadEvent.Point((x.coerceIn(0f,1f)*65535).roundToInt(),(y.coerceIn(0f,1f)*65535).roundToInt(),gesture)
    }
}

internal fun fit(area: IntSize, ratio: Float): Size {
    val width = min(area.width.toFloat(),area.height * ratio)
    return Size(width,width / ratio)
}

internal enum class ScreenMode { Touch, Mouse, View }
internal enum class MultiAction { Undecided, Scroll, Zoom }

internal fun decideTwo(span: Float, pan: Float, slop: Float) = when {
    abs(span) > slop && abs(span) > pan -> MultiAction.Zoom
    pan > slop -> MultiAction.Scroll
    else -> MultiAction.Undecided
}

@Composable
internal fun Modifier.screenTouch(
    mode: ScreenMode, ratio: Float, viewport: MutableState<Viewport>, send: (PadEvent) -> Unit,
    keyboard: () -> Unit, controls: () -> Unit, feedback: (Offset) -> Unit
): Modifier {
    val haptic = LocalHapticFeedback.current
    val dispatch by rememberUpdatedState(send)
    val keys by rememberUpdatedState(keyboard)
    val tools by rememberUpdatedState(controls)
    val ripple by rememberUpdatedState(feedback)
    var hold by remember { mutableStateOf<PadEvent?>(null) }
    LaunchedEffect(hold != null) {
        while (hold != null) {
            delay(300)
            hold?.let(dispatch)
        }
    }
    return pointerInput(mode,ratio) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val picture = fit(size,ratio)
            val first = down.position
            val mouse = mode == ScreenMode.Mouse
            val view = mode == ScreenMode.View
            var fingers = 1
            var moved = false
            var lifted = false
            var centroid = first
            var span = 0f
            var two = MultiAction.Undecided
            var remainder = Offset.Zero
            val slop = viewConfiguration.touchSlop
            val timeout = viewConfiguration.longPressTimeoutMillis
            var elapsed = 0L

            fun relative(delta: Offset, kind: PadEvent.Gesture) {
                val total = remainder + delta
                val x = total.x.roundToInt()
                val y = total.y.roundToInt()
                remainder = total - Offset(x.toFloat(),y.toFloat())
                if (x != 0 || y != 0) dispatch(PadEvent.Motion(kind,x,y))
            }
            fun absolute(at: Offset, type: PointGesture) =
                viewport.value.point(size,picture,at,type,type == PointGesture.Drag && hold != null)
            fun pan(delta: Offset) {
                viewport.value = viewport.value.transform(size,picture,first,delta,1f)
            }
            try {
                while (true) {
                    val event = if (view || moved || lifted || fingers != 1 || hold != null) awaitPointerEvent()
                    else withTimeoutOrNull((timeout - elapsed).coerceAtLeast(1)) { awaitPointerEvent() }
                    if (event == null) {
                        val drag = if (mouse) PadEvent.Motion(PadEvent.Gesture.Drag,0,0)
                            else absolute(first,PointGesture.Drag) ?: break
                        hold = drag
                        dispatch(drag)
                        ripple(first)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        continue
                    }
                    if (event.changes.any { it.isConsumed }) break
                    val pressed = event.changes.count { it.pressed }
                    elapsed = event.changes.first().uptimeMillis - down.uptimeMillis
                    event.changes.forEach { it.consume() }
                    if (pressed == 0) {
                        if (!moved && hold == null && elapsed < timeout) {
                            when {
                                fingers == 4 -> tools()
                                fingers == 3 -> keys()
                                fingers <= 2 && !view -> {
                                    val right = fingers == 2
                                    val click = if (mouse) PadEvent.Click(right)
                                        else absolute(centroid, if (right) PointGesture.Right else PointGesture.Click)
                                    if (click != null) {
                                        dispatch(click)
                                        ripple(centroid)
                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    }
                                }
                            }
                        }
                        break
                    }
                    if (pressed < fingers) lifted = true
                    if (lifted) continue
                    if (pressed > fingers) {
                        if (hold != null || moved) break
                        fingers = pressed
                        centroid = event.changes.filter { it.pressed }.fold(Offset.Zero) { sum,p -> sum+p.position } / pressed.toFloat()
                        if (pressed == 2) span = (event.changes.first().position - centroid).getDistance()
                        continue
                    }
                    val center = event.calculateCentroid()
                    val distance = (center-centroid).getDistance()
                    val delta = event.calculatePan()
                    when (fingers) {
                        1 -> {
                            if (!moved && hold == null && distance <= slop) continue
                            moved = true
                            when {
                                mouse -> relative(delta * (1.6f/density),
                                    if (hold != null) PadEvent.Gesture.Drag else PadEvent.Gesture.Move)
                                hold != null -> absolute(center,PointGesture.Drag)?.let { hold = it; dispatch(it) }
                                view || viewport.value.scale > 1f -> pan(delta)
                                else -> absolute(center,PointGesture.Move)?.let(dispatch)
                            }
                        }
                        2 -> {
                            val currentSpan = event.calculateCentroidSize()
                            if (two == MultiAction.Undecided) {
                                two = decideTwo(currentSpan-span,distance,slop)
                                if (two == MultiAction.Undecided) continue
                                moved = true
                            }
                            if (two == MultiAction.Zoom)
                                viewport.value = viewport.value.transform(size,picture,center-delta,delta,event.calculateZoom())
                            else if (view) pan(delta)
                            else relative(-delta/density,PadEvent.Gesture.Scroll)
                        }
                        else -> if (distance > slop) {
                            moved = true
                            if (fingers == 3) pan(delta)
                        }
                    }
                }
            } finally {
                if (hold != null) dispatch(PadEvent.Release)
                hold = null
            }
        }
    }
}

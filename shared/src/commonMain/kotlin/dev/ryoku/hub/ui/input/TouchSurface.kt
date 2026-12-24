package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val dragPulse = 290L

@Composable
internal fun TouchSurface(modifier: Modifier, computer: String, send: (PadEvent) -> Unit) {
    val form = form
    val haptic = LocalHapticFeedback.current
    val dispatch by rememberUpdatedState(send)
    var touches by remember { mutableStateOf(emptyList<Offset>()) }
    var last by remember { mutableStateOf(emptyList<Offset>()) }
    var held by remember { mutableStateOf(false) }
    val active = touches.isNotEmpty()
    val tint = colors.primary
    val muted = colors.onSurfaceVariant
    val lit by animateFloatAsState(if (active) 1f else 0f,tween(form.press,easing = form.curve))
    val rim by animateColorAsState(if (held) tint else colors.outlineVariant,tween(form.press))
    val shape = if (form.style == Design.Material) form.shape(form.dialog) else form.panel
    LaunchedEffect(held) {
        while (held) {
            delay(dragPulse)
            if (held) dispatch(PadEvent.Motion(PadEvent.Gesture.Drag,0,0))
        }
    }
    BoxWithConstraints(modifier.clip(shape).background(colors.surfaceContainer)
        .border(1.dp,rim,shape).semantics {
            contentDescription = trf("Trackpad for %s",computer)
            stateDescription = if (held) tr("Dragging") else tr("Tap to click, hold to drag. Use two fingers to scroll or right click.")
        }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                touches = listOf(down.position)
                last = touches
                var double = false
                var moving = false
                var accumulated = Offset.Zero
                var remaining = viewConfiguration.longPressTimeoutMillis
                try {
                    while (true) {
                        val event = if (moving || held || double) awaitPointerEvent()
                            else withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() }
                        if (event == null) {
                            held = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            dispatch(PadEvent.Motion(PadEvent.Gesture.Drag,0,0))
                            continue
                        }
                        if (event.changes.any { it.isConsumed }) break
                        val inputs = event.changes.filter { it.pressed }
                        if (inputs.isEmpty()) {
                            if (!held && !moving) {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                dispatch(PadEvent.Click(double))
                            }
                            break
                        }
                        if (inputs.size > 2) break
                        remaining = viewConfiguration.longPressTimeoutMillis - (inputs.first().uptimeMillis - down.uptimeMillis)
                        if (inputs.size == 2 && !double) {
                            if (held) break
                            accumulated = Offset.Zero
                            double = true
                        }
                        if (double && inputs.size == 1) continue
                        touches = inputs.map { it.position }
                        last = touches
                        val delta = event.calculatePan()
                        event.changes.forEach { it.consume() }
                        accumulated += delta
                        if (!moving && !held && accumulated.getDistance() < viewConfiguration.touchSlop) continue
                        moving = true
                        val gesture = when {
                            held -> PadEvent.Gesture.Drag
                            double -> PadEvent.Gesture.Scroll
                            else -> PadEvent.Gesture.Move
                        }
                        val scale = if (double) -1f / density else (2f + (delta.getDistance() / density / 7f).coerceAtMost(3f)) / density
                        val x = (accumulated.x * scale).roundToInt()
                        val y = (accumulated.y * scale).roundToInt()
                        if (x != 0 || y != 0) {
                            dispatch(PadEvent.Motion(gesture,x,y))
                            accumulated -= Offset(x / scale,y / scale)
                        }
                    }
                } finally {
                    if (held) dispatch(PadEvent.Release)
                    held = false
                    touches = emptyList()
                }
            }
        },contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val step = 19.dp.toPx()
            val radius = 75.dp.toPx()
            val cols = (size.width / step).toInt()
            val rows = (size.height / step).toInt()
            val origin = center - Offset(cols*step,rows*step) / 2f
            for (row in 0..rows) for (col in 0..cols) {
                val point = origin + Offset(col*step,row*step)
                val influence = if (lit == 0f) 0f else last.maxOfOrNull {
                    (1f - (it-point).getDistance()/radius).coerceAtLeast(0f)
                }?.times(lit) ?: 0f
                drawCircle(lerp(muted.copy(.17f),tint,influence),(.85f+2f*influence).dp.toPx(),point)
            }
            if (lit > 0) for (p in last) {
                val r = (if (held) 33 else 25).dp.toPx()
                drawCircle(tint.copy(.16f * lit),r,p)
                drawCircle(tint.copy(.8f * lit),r,p,style = Stroke(1.5.dp.toPx()))
            }
        }
        if (maxHeight > 120.dp) Column(Modifier.alpha(1f-lit).padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(icons.TouchApp,null,Modifier.size(34.dp),tint = tint)
            Text(tr("Tap to click · Hold to drag"),style = type.titleMedium,textAlign = TextAlign.Center)
            Text(tr("Two fingers to scroll or right click"),style = type.bodyMedium,color = muted,textAlign = TextAlign.Center)
        }
    }
}

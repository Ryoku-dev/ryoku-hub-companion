package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal fun cardGuide(size: Size): Rect {
    val height = minOf(size.height,size.width * 880f / 630f) * .86f
    val half = Offset(height * 315f / 880f,height / 2f)
    return Rect(size.center - half,size.center + half)
}

@Composable
fun CardViewfinder(
    modifier: Modifier, ready: Boolean, taking: Boolean, focus: Offset?, capture: () -> Unit,
    preview: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(modifier) {
        val gap = Arrangement.spacedBy(14.dp)
        val controls = @Composable { placement: Modifier ->
            Column(placement,verticalArrangement = gap,horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (ready) tr("Fit all four edges inside the guide. Tap to focus.") else tr("Opening camera…"),style = type.bodyMedium,
                    textAlign = TextAlign.Center,color = colors.onSurfaceVariant)
                Action(if (taking) tr("Capturing…") else tr("Capture card"),icons.PhotoCamera,
                    enabled = ready && !taking,onClick = capture)
            }
        }
        if (maxWidth > maxHeight && maxWidth > 400.dp) {
            Row(Modifier.fillMaxSize(),horizontalArrangement = gap,verticalAlignment = Alignment.CenterVertically) {
                Viewfinder(Modifier.weight(1f),ready,focus,preview)
                controls(Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxSize(),verticalArrangement = gap) {
                Viewfinder(Modifier.weight(1f),ready,focus,preview)
                controls(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Viewfinder(placement: Modifier, ready: Boolean, focus: Offset?, preview: @Composable (Modifier) -> Unit) {
    val accent = colors.primary
    val style = form
    val fade = remember { Animatable(0f) }
    LaunchedEffect(focus) {
        if (focus == null) return@LaunchedEffect
        fade.snapTo(1f)
        fade.animateTo(0f,tween(style.duration,delayMillis = 640,easing = style.curve))
    }
    Box(placement.fillMaxSize(),contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(3f / 4f).clip(form.panel).background(Ink)) {
            preview(Modifier.matchParentSize())
            if (!ready) CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp),strokeWidth = 3.dp)
            Canvas(Modifier.matchParentSize()) {
                val guide = cardGuide(size)
                clipRect(guide.left,guide.top,guide.right,guide.bottom,ClipOp.Difference) {
                    drawRect(Ink.copy(.62f))
                }
                drawRect(Ivory.copy(.5f),guide.topLeft,guide.size,style = Stroke(1.dp.toPx()))
                val length = minOf(24.dp.toPx(),guide.width / 5)
                val stroke = 4.dp.toPx()
                for (x in listOf(guide.left,guide.right)) for (y in listOf(guide.top,guide.bottom)) {
                    val corner = Offset(x,y)
                    drawLine(accent,corner,corner.copy(x = x + if (x == guide.left) length else -length),stroke,StrokeCap.Square)
                    drawLine(accent,corner,corner.copy(y = y + if (y == guide.top) length else -length),stroke,StrokeCap.Square)
                }
                if (focus != null && fade.value > 0f) {
                    val radius = 26.dp.toPx()
                    drawCircle(Ink.copy(fade.value * .6f),radius,focus,style = Stroke(4.dp.toPx()))
                    drawCircle(Ivory.copy(fade.value),radius,focus,style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}

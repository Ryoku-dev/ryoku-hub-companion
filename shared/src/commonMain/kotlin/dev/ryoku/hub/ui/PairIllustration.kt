package dev.ryoku.hub.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.*
import dev.ryoku.hub.art.*
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun PairIllustration(poster: ImageBitmap? = null) {
    Devices(Modifier.fillMaxWidth().height(190.dp).clip(form.shape(form.dialog)), poster)
}

@Composable
internal fun Devices(modifier: Modifier, poster: ImageBitmap? = null, header: Dp = 0.dp) {
    val artwork = if (poster == null) painterResource(Res.drawable.cranes)
        else remember(poster) { BitmapPainter(poster) }
    val reveal = remember { Animatable(0f) }
    val design = form
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(design.duration * 2, easing = design.curve)) }
    Box(modifier) {
        Image(artwork, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Canvas(Modifier.matchParentSize().graphicsLayer { alpha = reveal.value }) {
            val top = header.toPx()
            val span = minOf(size.width, (size.height - top) / .62f)
            if (span <= 0f) return@Canvas
            val y = if (top == 0f) (size.height - span * .56f) / 2f
                else maxOf(top, size.height * .46f - span * .24f)
            translate((size.width - span) / 2f, y) {
                scale(span / 400, pivot = Offset.Zero) { deviceFrames() }
            }
        }
    }
}

private fun screen(desktop: Boolean): Path = Path().apply {
    if (desktop) addRoundRect(RoundRect(Rect(31f, 0f, 328f, 184f), CornerRadius(10f)))
    else addRoundRect(RoundRect(Rect(278f, 39f, 367f, 220f), CornerRadius(15f)))
}

private fun DrawScope.deviceFrames() {
    val computer = screen(true)
    val handset = screen(false)
    clipPath(handset, ClipOp.Difference) {
        clipPath(computer, ClipOp.Difference) {
            drawRect(Ink.copy(.5f), Offset(-800f, -800f), Size(2000f, 2000f))
        }
        laptop(computer)
    }
    phone(handset)
}

@Composable
internal fun Destination(desktop: Boolean, wallpaper: ImageBitmap?) {
    val art = if (desktop && wallpaper != null) remember(wallpaper) { BitmapPainter(wallpaper) }
        else painterResource(Res.drawable.cranes)
    val shape = remember(desktop) { screen(desktop) }
    Canvas(Modifier.size(82.dp, 48.dp)) {
        val bounds = shape.getBounds()
        val ratio = size.height / 210f
        val picture = art.intrinsicSize
        if (!picture.isSpecified || picture.isEmpty()) return@Canvas
        val crop = picture * maxOf(bounds.width / picture.width, bounds.height / picture.height)
        translate(center.x - bounds.center.x * ratio, center.y - (bounds.center.y + if (desktop) 5f else 0f) * ratio) {
            scale(ratio, pivot = Offset.Zero) {
                clipPath(shape) {
                    translate(bounds.center.x - crop.width / 2f, bounds.center.y - crop.height / 2f) {
                        with(art) { draw(crop) }
                    }
                }
                if (desktop) laptop(shape) else phone(shape)
            }
        }
    }
}

private val rim = Brush.linearGradient(
    listOf(Ivory.copy(.87f), Ink, Ivory.copy(.6f), Ink, Ivory.copy(.5f)),
    Offset(36f, 0f), Offset(361f, 212f)
)

private fun DrawScope.laptop(computer: Path) {
    drawPath(computer, Ink, style = Stroke(10f))
    drawPath(computer, rim, style = Stroke(1.3f))
    val hinge = Path().apply {
        moveTo(8f, 187f)
        lineTo(350f, 187f)
        quadraticTo(347f, 197f, 328f, 197f)
        lineTo(30f, 197f)
        quadraticTo(11f, 197f, 8f, 187f)
    }
    drawPath(hinge, Brush.verticalGradient(listOf(Ivory.copy(.95f), Ink), 187f, 198f))
    drawLine(Ink.copy(.72f), Offset(153f, 188f), Offset(205f, 188f), 3f, StrokeCap.Round)
    drawRoundRect(Ink.copy(.75f), Offset(129f, 155f), Size(101f, 20f), CornerRadius(10f))
    repeat(6) { i ->
        drawCircle(if (i == 1) Sun else Ivory.copy(.9f), 4.3f, Offset(142f + 15f * i, 165f))
    }
}

private fun DrawScope.phone(handset: Path) {
    drawPath(handset, Ink, style = Stroke(9f))
    drawPath(handset, rim, style = Stroke(1.3f))
    drawCircle(Ink, 3.3f, Offset(322.5f, 50f))
    drawLine(Ivory, Offset(308f, 209f), Offset(337f, 209f), 2f, StrokeCap.Round)
}

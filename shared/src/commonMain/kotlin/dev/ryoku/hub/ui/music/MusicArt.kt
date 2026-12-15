package dev.ryoku.hub.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.*
import dev.ryoku.hub.art.*
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun musicAccent(): Color {
    val base = colors.primary
    val text = colors.onSurface
    val plane = lerp(colors.surface, base, .18f).luminance()
    return remember(base, text, plane) {
        for (i in 0..10) {
            val ink = lerp(base, text, i / 10f)
            val level = ink.luminance()
            if ((maxOf(level, plane) + .05f) / (minOf(level, plane) + .05f) >= 4.5f) return@remember ink
        }
        text
    }
}

@Composable
internal fun albumArt(media: MusicMedia?, id: String): ImageBitmap? = key(media, id) {
    produceState<ImageBitmap?>(null) {
        if (media != null && id.isNotEmpty()) value = media.artwork(id)
    }.value
}

@Composable
internal fun Album(modifier: Modifier, image: ImageBitmap?, playlist: Boolean = false) {
    val accent = colors.primary
    val surface = colors.surface
    val container = colors.primaryContainer
    Crossfade(image, modifier.clip(form.panel).background(container), animationSpec = tween(form.duration)) { art ->
        if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (playlist) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.QueueMusic, null, tint = accent)
        } else Canvas(Modifier.fillMaxSize()) {
            record(center, size.minDimension * .43f, surface, accent)
        }
    }
}

@Composable
internal fun RecordSleeve(modifier: Modifier) {
    val accent = colors.primary
    val opening = remember { Animatable(0f) }
    val tokens = form
    LaunchedEffect(Unit) { opening.animateTo(1f, tween(tokens.duration * 2, easing = tokens.curve)) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val edge = minOf(maxWidth / 1.55f, maxHeight * .86f)
        Canvas(Modifier.size(edge).graphicsLayer {
            translationX = size.width * (opening.value * .54f - .22f)
            rotationZ = opening.value * 48f
        }) { record(center, size.minDimension * .5f, Ink, accent) }
        Box(Modifier.size(edge).graphicsLayer {
            translationX = -size.width * .23f
            rotationZ = -6f * opening.value
        }.shadow(4.dp, form.panel).background(Ink)) {
            Image(painterResource(Res.drawable.cranes), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Canvas(Modifier.fillMaxSize()) {
                val side = size.minDimension
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(.72f)), startY = side * .52f))
                val stroke = Stroke(width = side * .013f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                translate(side * .04f, side * .68f) {
                    drawPath(Path().apply {
                        moveTo(side * .092f, side * .172f)
                        lineTo(side * .092f, side * .064f)
                        lineTo(side * .186f, side * .047f)
                        lineTo(side * .186f, side * .138f)
                    }, Ivory, style = stroke)
                    drawCircle(Ivory, side * .023f, Offset(side * .069f, side * .172f))
                    drawCircle(Ivory, side * .023f, Offset(side * .163f, side * .155f))
                }
            }
        }
    }
}

private fun DrawScope.record(at: Offset, radius: Float, base: Color, accent: Color) {
    drawCircle(base, radius, at)
    drawCircle(Brush.sweepGradient(listOf(Color.Transparent, accent.copy(.36f), Color.Transparent,
        Color.Transparent, accent.copy(.25f), Color.Transparent, Color.Transparent), at), radius, at)
    repeat(12) { groove ->
        drawCircle(accent.copy(if (groove % 4 == 0) .32f else .13f), radius * (.39f + groove * .05f), at,
            style = Stroke((radius * .011f).coerceAtLeast(.65f)))
    }
    drawCircle(accent, radius * .34f, at)
    drawCircle(base, radius * .056f, at)
}

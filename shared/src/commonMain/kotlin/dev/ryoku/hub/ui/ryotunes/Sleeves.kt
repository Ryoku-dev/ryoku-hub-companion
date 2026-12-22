package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import kotlin.math.*

internal fun ryoTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val minutes = seconds / 60
    val prefix = if (minutes < 60) "$minutes" else "${minutes / 60}:${(minutes % 60).toString().padStart(2,'0')}"
    return "$prefix:${(seconds % 60).toString().padStart(2,'0')}"
}

@Composable
internal fun rememberRyoArt(track: RyoTrack, actions: RyoActions, large: Boolean = false): ImageBitmap? {
    val sheets = (actions as? RyoSession)?.sheets
    val current = sheets?.index?.artTrack(track) ?: track
    val cover = sheets?.credits?.get(current.id)?.art ?: current.art
    return key(current.id,current.uri,current.artRevision,cover,large) {
        produceState<ImageBitmap?>(null,actions) {
            value = actions.artwork(current.copy(art = cover), if (large) 1024 else 320)
        }.value
    }
}

@Composable
internal fun ryoAccent(image: ImageBitmap?): Color {
    val base = colors.background
    val accent = colors.primary
    return remember(image, base, accent) {
        val sample = image?.let { art ->
            val thumb = ImageBitmap(16,16)
            Canvas(thumb).drawImageRect(art, dstSize = androidx.compose.ui.unit.IntSize(16,16), paint = Paint())
            val pixels = thumb.toPixelMap()
            val tones = mutableMapOf<Int, Pair<Color,Float>>()
            for (x in 0..15) for (y in 0..15) {
                val c = pixels[x,y]
                val chroma = maxOf(c.red,c.green,c.blue) - minOf(c.red,c.green,c.blue)
                if (c.alpha < .7f || chroma < .1f) continue
                val key = c.toArgb() and 0xe0e0e0
                tones[key] = c to ((tones[key]?.second ?: 0f) + chroma * chroma)
            }
            tones.values.maxByOrNull { it.second }?.first
        }
        var tint = sample ?: accent
        val bg = base.luminance() + .05f
        val target = if (bg < .23f) Color.White else Color.Black
        repeat(10) {
            val fg = tint.luminance() + .05f
            if (max(fg,bg) / min(fg,bg) < 4.5f) tint = lerp(tint,target,.18f)
        }
        tint
    }
}

@Composable
internal fun RyoCover(track: RyoTrack, actions: RyoActions, modifier: Modifier, large: Boolean = false,
    bitmap: ImageBitmap? = rememberRyoArt(track,actions,large)) {
    Box(modifier) {
        if (bitmap != null) Image(bitmap,null,Modifier.matchParentSize(),contentScale = ContentScale.Crop)
        else if (track.radio) StationCover(track, Modifier.matchParentSize())
        else RyoPrint(track.id.hashCode(),Modifier.matchParentSize())
    }
}

@Composable
private fun StationCover(station: RyoTrack, modifier: Modifier) {
    val seed = station.id.hashCode()
    val hue = (seed and 0xffff) % 360f
    val accent = Color.hsv(hue, .58f, .98f)
    val dark = Color.hsv((hue + 30) % 360, .7f, .16f)
    val mark = remember(station.title) {
        val words = station.title.split(' ').mapNotNull { it.firstOrNull(Char::isLetterOrDigit) }
        if (words.size > 1) words.take(2).joinToString("").uppercase()
        else station.title.filter(Char::isLetterOrDigit).take(2).uppercase()
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val side = size.minDimension
            drawRect(Brush.linearGradient(listOf(dark,lerp(dark,accent,.36f))))
            rotate((seed ushr 16) % 180f) {
                repeat(16) { i ->
                    val r = side * (.32f + i * .024f)
                    drawArc(if (i % 6 == 0) Ivory else accent, 16f + i * 3f, 254f, false,
                        topLeft = center - Offset(r,r), size = Size(2*r,2*r),
                        style = Stroke(side * .011f, cap = StrokeCap.Round))
                }
                drawCircle(Ivory, side * .032f, center + Offset(0f,side * .409f))
            }
            drawCircle(accent, side * .276f)
        }
        val size = (maxWidth.value * .27f).sp
        Text(mark,color = dark,style = type.headlineLarge.copy(fontSize = size,lineHeight = size,letterSpacing = 0.sp),
            maxLines = 1)
    }
}

@Composable
internal fun RyoPrint(seed: Int, modifier: Modifier) {
    val hue = (seed and 0xffff) % 360f
    val sky = Color.hsv(hue,.69f,.84f)
    val sea = Color.hsv((hue + 65) % 360,.58f,.32f)
    val glow = Color.hsv((hue + 48) % 360,.48f,1f)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.linearGradient(listOf(sea,sky,glow),Offset.Zero,Offset(w*.24f,h)))
        val sun = Offset(w * (.28f + (seed ushr 16) % 44 / 100f),h*.38f)
        drawCircle(Ivory,.21f * size.minDimension,sun)
        repeat(5) { i ->
            val path = Path().apply {
                moveTo(0f,h)
                for (j in 0..42) {
                    val x = j / 42f
                    val y = .49f + i*.108f + .09f*sin(x*5+i*1.17f+hue) + .02f*cos(x*12 + i)
                    lineTo(w*x,h*y)
                }
                lineTo(w,h)
                close()
            }
            drawPath(path,lerp(glow,sea,.16f + i*.21f))
        }
        repeat(10) { i -> drawCircle(Ivory.copy(.25f), w*(.24f + i*.015f),sun, style = Stroke(w*.002f)) }
    }
}

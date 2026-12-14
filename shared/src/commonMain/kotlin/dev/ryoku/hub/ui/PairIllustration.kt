package dev.ryoku.hub.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.dp
import dev.ryoku.hub.art.*
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun PairIllustration(poster: ImageBitmap? = null) {
    val rise = remember { Animatable(0f) }
    val duration = form.duration
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(duration * 2, easing = EaseOutCubic)) }
    val wallpaper = if (poster == null) painterResource(Res.drawable.cranes) else remember(poster) { BitmapPainter(poster) }
    val edge = Brush.verticalGradient(listOf(Ivory.copy(.74f),Ink,Ivory.copy(.54f)))
    val screen = RoundedCornerShape(7.dp)
    val shell = RoundedCornerShape(10.dp)
    Box(Modifier.fillMaxWidth().height(186.dp).clip(form.shape(form.dialog))
        .background(Brush.radialGradient(listOf(colors.primaryContainer, colors.surface))),
        contentAlignment = Alignment.Center) {
        for (i in 1..3) Box(Modifier.size((106*i).dp).border(1.dp, colors.primary.copy(.26f/i), CircleShape))
        Column(Modifier.offset(x = (-10).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(170.dp).height(106.dp).background(Ink,screen)
                .border(1.dp,edge,screen).padding(5.dp).clip(RoundedCornerShape(3.dp))) {
                Image(wallpaper,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
                Row(Modifier.align(Alignment.BottomCenter).padding(4.dp).background(Ink.copy(.7f),CircleShape)
                    .padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(6) { Box(Modifier.size(4.dp).background(if (it == 1) Sun else Ivory,CircleShape)) }
                }
            }
            Box(Modifier.size(194.dp,5.dp).background(edge,RoundedCornerShape(bottomStart = 6.dp,bottomEnd = 6.dp)))
        }
        Box(Modifier.offset(x = 72.dp,y = 18.dp).graphicsLayer {
            translationX = 25.dp.toPx() * (1-rise.value)
            translationY = 9.dp.toPx() * (1-rise.value)
            alpha = rise.value
        }.size(51.dp,103.dp).shadow(10.dp,shell).background(Ink,shell).border(1.dp,edge,shell)
            .padding(3.dp).clip(screen)) {
            Image(wallpaper,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.TopCenter).padding(top = 3.dp).size(4.dp).background(Ink,CircleShape))
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(17.dp,1.dp).background(Ivory))
        }
    }
}

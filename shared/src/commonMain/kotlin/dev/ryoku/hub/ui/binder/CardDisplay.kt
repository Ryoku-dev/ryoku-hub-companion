package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.max

@Composable
internal fun CardCollection(cards: List<BinderEntry>, preview: suspend (String) -> ImageBitmap?, open: (BinderEntry) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(142.dp),Modifier.fillMaxSize(),contentPadding = PaddingValues(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp),verticalArrangement = Arrangement.spacedBy(22.dp)) {
        items(cards,key = { it.id }) { entry ->
            var image by remember(entry.id) { mutableStateOf<ImageBitmap?>(null) }
            var done by remember(entry.id) { mutableStateOf(false) }
            LaunchedEffect(entry) { image = preview(entry.id); done = true }
            Column(Modifier.clickable(role = Role.Button) { open(entry) },verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(630f/880f).background(colors.surfaceContainer,form.panel),
                    contentAlignment = Alignment.Center) {
                    val card = image
                    if (card != null) Image(card,null,Modifier.fillMaxSize())
                    else if (!done) CircularProgressIndicator(Modifier.size(24.dp),strokeWidth = 2.dp)
                    else Icon(icons.BrokenImage,tr("Tap to retry"))
                }
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.name,Modifier.weight(1f,fill = false),style = type.titleSmall,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    if (entry.verified) Icon(icons.Verified,tr("Verified"),tint = colors.primary,modifier = Modifier.size(18.dp))
                }
                Text(entry.added,style = type.labelMedium,color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun BinderFace(image: ImageBitmap, name: String, moving: Boolean, animation: @Composable (Modifier) -> Unit) {
    val design = form
    val accent = colors.primary
    var full by remember(image) { mutableStateOf(false) }
    val reveal = remember(image) { Animatable(0f) }
    LaunchedEffect(image) {
        reveal.animateTo(1f,if (design.style == Design.Material) spring(.8f,260f) else tween(design.duration,easing = design.curve))
    }
    var tilt by remember(image) { mutableStateOf(Offset.Zero) }
    var held by remember(image) { mutableStateOf(false) }
    val angle by animateOffsetAsState(tilt,if (held) snap() else if (design.style == Design.Material)
        spring(.7f,400f) else tween(design.duration,easing = design.curve))
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(accent.copy(.22f),Color.Transparent))),
        contentAlignment = Alignment.Center) {
        Box(Modifier.padding(8.dp).aspectRatio(630f/880f).graphicsLayer {
            val progress = reveal.value
            alpha = progress.coerceIn(0f,1f)
            scaleX = .91f + .09f*progress
            scaleY = scaleX
            rotationY = angle.x * 7f + (1f-progress)*15f
            rotationX = -angle.y * 5f
            cameraDistance = 18f*density
        }.clickable(onClickLabel = tr("Enlarge card"),role = Role.Button) { full = true }
            .pointerInput(image) {
                fun bend(at: Offset) {
                    tilt = Offset((at.x*2/size.width-1).coerceIn(-1f,1f),(at.y*2/size.height-1).coerceIn(-1f,1f))
                }
                detectDragGestures(onDragStart = { held = true; bend(it) },onDragEnd = { held = false; tilt = Offset.Zero },
                    onDragCancel = { held = false; tilt = Offset.Zero }) { change,_ -> change.consume(); bend(change.position) }
            }) {
            if (moving && !full) animation(Modifier.fillMaxSize())
            else Image(image,name,Modifier.fillMaxSize())
        }
    }
    if (full) Dialog({ full = false },DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var position by remember { mutableStateOf(Offset.Zero) }
        Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding(),contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(630f/880f).graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = position.x; translationY = position.y
            }) {
                if (moving) animation(Modifier.fillMaxSize()) else Image(image,name,Modifier.fillMaxSize())
            }
            Box(Modifier.matchParentSize().pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2f; position = Offset.Zero })
            }.pointerInput(Unit) {
                detectTransformGestures { center,pan,zoom,_ ->
                    val next = (scale*zoom).coerceIn(1f,5f)
                    val anchor = center - Offset(size.width/2f,size.height/2f)
                    val at = anchor - (anchor-position)*(next/scale) + pan
                    val face = fit(size,630f/880f)
                    val x = max(0f,(face.width*next-size.width)/2)
                    val y = max(0f,(face.height*next-size.height)/2)
                    position = Offset(at.x.coerceIn(-x,x),at.y.coerceIn(-y,y))
                    scale = next
                }
            })
            Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) { Glyph(icons.Close,tr("Close card")) { full = false } }
        }
    }
}

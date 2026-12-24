package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun RowScope.SongVideoToggle(video: Boolean, switch: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Box(Modifier.weight(1f),contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max = 176.dp).fillMaxWidth().clip(form.action)
            .background(colors.surfaceContainerHigh).padding(4.dp)) {
            val offset by animateDpAsState(if (video) maxWidth / 2 else 0.dp,
                tween(form.duration,easing = form.curve))
            Box(Modifier.matchParentSize().offset(x = offset).wrapContentWidth(Alignment.Start)
                .width(maxWidth / 2).background(colors.primary,form.action))
            Row(Modifier.selectableGroup()) {
                for (label in listOf("Song","Video")) {
                    val selected = video == (label == "Video")
                    val tint by animateColorAsState(if (selected) colors.onPrimary else colors.onSurfaceVariant,
                        tween(form.press))
                    Box(Modifier.weight(1f).clip(form.action)
                        .selectable(selected,role = Role.Tab) {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                switch()
                            }
                        }.heightIn(min = 40.dp),contentAlignment = Alignment.Center) {
                        Text(if (label == "Video") tr("Video") else tr("Song"),maxLines = 1,style = type.labelLarge,color = tint)
                    }
                }
            }
        }
    }
}

@Composable
fun RyoVideoFrame(
    a: RyoSession, player: RyoPlayback, modifier: Modifier, fullscreen: Boolean,
    resize: () -> Unit, content: @Composable (Modifier) -> Unit
) {
    val song = player.current ?: return
    var controls by remember { mutableStateOf(true) }
    var skip by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(player)
    LaunchedEffect(controls,player.playing,scrubbing) {
        if (controls && player.playing && !scrubbing) {
            delay(2700)
            controls = false
        }
    }
    LaunchedEffect(skip) { if (skip != 0) { delay(600); skip = 0 } }
    Box(modifier,contentAlignment = Alignment.Center) {
        if (!fullscreen) {
            val art = rememberRyoArt(song,a,large = true)
            if (art != null) Image(art,null,Modifier.fillMaxWidth().aspectRatio(1.9f).blur(48.dp,BlurredEdgeTreatment.Unbounded).alpha(.45f),
                contentScale = ContentScale.Crop)
        }
        val frame = if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f/9).clip(form.panel)
        Box(frame.background(Color.Black).pointerInput(song.id) {
            detectTapGestures(onTap = { controls = !controls },onDoubleTap = { at ->
                val by = if (at.x < size.width / 2) -10 else 10
                val state = current
                if (state.durationMs > 0) {
                    a.seek((state.positionMs + by * 1000L).coerceIn(0,state.durationMs))
                    skip = by
                }
            })
        },contentAlignment = Alignment.Center) {
            content(Modifier.fillMaxSize())
            if (player.loading) CircularProgressIndicator(Modifier.size(32.dp),color = Color.White)
            val insets = if (fullscreen) Modifier.displayCutoutPadding().padding(8.dp) else Modifier
            androidx.compose.animation.AnimatedVisibility(controls,Modifier.matchParentSize(),
                enter = fadeIn(tween(form.press)),exit = fadeOut(tween(form.duration))) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                    Color.Black.copy(.52f),Color.Transparent,Color.Black.copy(if (fullscreen) .86f else .45f)
                ))).then(insets)) {
                    if (fullscreen) {
                        Text(song.title,Modifier.align(Alignment.TopStart).padding(18.dp,14.dp,60.dp,0.dp),
                            color = Color.White,maxLines = 1,overflow = TextOverflow.Ellipsis,style = type.titleMedium)
                        Row(Modifier.align(Alignment.Center),verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconButton(a::previous) { Icon(icons.SkipPrevious,tr("Previous"),tint = Color.White) }
                            IconButton({ a.seek((player.positionMs - 10_000).coerceAtLeast(0)) }) {
                                Icon(icons.Replay10,tr("Rewind 10 seconds"),tint = Color.White)
                            }
                            if (player.loading) Spacer(Modifier.size(60.dp))
                            else IconButton(a::toggle,Modifier.size(60.dp).background(Color.Black.copy(.4f),form.action)) {
                                Icon(if (player.playing) icons.Pause else icons.PlayArrow,
                                    if (player.playing) tr("Pause") else tr("Play"),Modifier.size(38.dp),tint = Color.White)
                            }
                            IconButton({ a.seek((player.positionMs + 10_000).coerceAtMost(player.durationMs)) }) {
                                Icon(icons.Forward10,tr("Forward 10 seconds"),tint = Color.White)
                            }
                            IconButton(a::next,enabled = player.canSkip) {
                                Icon(icons.SkipNext,tr("Next"),tint = Color.White.copy(if (player.canSkip) 1f else .38f))
                            }
                        }
                        val duration = player.durationMs
                        if (duration > 0) Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp,vertical = 12.dp)) {
                            var drag by remember { mutableStateOf<Float?>(null) }
                            val progress = playbackFraction(player,duration,playbackMotion(player.playing && !player.loading))
                            Slider(drag ?: progress.floatValue,{ drag = it; scrubbing = true },
                                onValueChangeFinished = {
                                    drag?.let { a.seek((it * duration).toLong()) }
                                    drag = null
                                    scrubbing = false
                                },colors = SliderDefaults.colors(thumbColor = Color.White,activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(.28f)))
                            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(ryoTime(drag?.let { (it * duration).toLong() } ?: player.positionMs),
                                    style = type.labelMedium,color = Color.White)
                                Text(ryoTime(duration),style = type.labelMedium,color = Color.White)
                            }
                        }
                    }
                    IconButton(resize,Modifier.align(if (fullscreen) Alignment.TopEnd else Alignment.BottomEnd)) {
                        Icon(if (fullscreen) icons.FullscreenExit else icons.Fullscreen,
                            if (fullscreen) tr("Exit full screen") else tr("Full screen"),Modifier.size(28.dp),tint = Color.White)
                    }
                }
            }
            if (skip != 0) Icon(if (skip > 0) icons.Forward10 else icons.Replay10,
                if (skip > 0) tr("Forward 10 seconds") else tr("Back 10 seconds"),
                Modifier.align(if (skip > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(22.dp)
                    .background(Color.Black.copy(.5f),form.action).padding(10.dp).size(32.dp),tint = Color.White)
        }
    }
}

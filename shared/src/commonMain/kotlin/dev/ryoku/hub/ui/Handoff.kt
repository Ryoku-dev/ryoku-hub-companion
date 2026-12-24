package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.scale
import kotlin.math.abs

@Composable
internal fun CameraOffer(request: CaptureRequest, available: Boolean, a: Actions) {
    Surface(Modifier.fillMaxWidth(), shape = form.panel, color = colors.primaryContainer,
        contentColor = colors.onSurface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(icons.PhotoCamera, null, Modifier.size(27.dp), tint = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(tr("Photo request"), style = type.titleLarge)
                    Text(trf("Save to %s",request.folder), style = type.bodyMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(a::declinePhoto, shape = form.action, modifier = Modifier.weight(.4f, fill = false)) {
                    Text(tr("Decline"), style = type.labelLarge)
                }
                Button(a::takePhoto, enabled = available, shape = form.action, modifier = Modifier
                    .weight(.6f, fill = false).heightIn(min = 48.dp), contentPadding = PaddingValues(14.dp, 10.dp)) {
                    Text(tr("Take photo"), style = type.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun StayConnected(a: Actions) {
    Row(Modifier.fillMaxWidth().clip(form.panel)
        .clickable(role = Role.Button) { a.connection(true) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icons.Notifications, null, Modifier.size(24.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(tr("Stay connected"), style = type.titleMedium)
            Text(tr("Get files, camera requests and Ryoni alerts when Hub is closed."), style = type.bodyMedium, color = colors.onSurfaceVariant)
        }
        Icon(icons.ChevronRight, null, tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun ClipBar(s: HubState, a: Actions) {
    var confirming by remember(s.selected) { mutableStateOf(false) }
    if (confirming) Confirm(trf("Sync clipboard with %s?",s.desktop?.name),
        tr("New text moves both ways while Hub is open or when you return within two minutes. Only use this with a computer you trust."),
        tr("Turn on"), { confirming = false }) { a.sync(true) }
    val enhanced = s.autoCopy == AutoCopy.Active
    val tint = if (s.syncing || enhanced) colors.primary else colors.onSurfaceVariant
    val state = when {
        enhanced -> tr("Auto-copy")
        s.syncing -> tr("Sync on")
        else -> tr("Sync off")
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Clipboard"), Modifier.weight(1f).semantics { heading() }, style = type.headlineSmall)
            TextButton({
                when {
                    s.autoCopy != AutoCopy.Off -> a.open(Page.Settings)
                    s.syncing -> a.sync(false)
                    else -> confirming = true
                }
            }, shape = form.action, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(if (s.syncing || enhanced) icons.Sync else icons.SyncDisabled, null, Modifier.size(18.dp), tint)
                Text(state, Modifier.padding(start = 6.dp), style = type.labelLarge, color = tint)
            }
        }
        CopyTargets(s.desktop?.wallpaper, s.syncing, s.copiedToDesktop, a)
    }
}

@Composable
private fun CopyTargets(wallpaper: ImageBitmap?, syncing: Boolean, copied: Boolean?, a: Actions) {
    val stack = LocalDensity.current.fontScale > 1.2f
    val motion = remember { Animatable(0f) }
    val design = form
    val copy = a::clipboard
    LaunchedEffect(copied) {
        motion.snapTo(0f)
        if (copied != null) motion.animateTo(if (copied) -1f else 1f, tween(design.duration,easing = design.curve))
    }
    val material = design.style == Design.Material
    val shape = if (material) form.shape(26) else form.panel
    Surface(Modifier.fillMaxWidth(),color = if (material) colors.surfaceContainer else colors.surface, shape = shape,
        border = if (material) null else BorderStroke(1.dp,colors.outlineVariant)) {
        if (stack) {
            Column {
                CopyRow(Modifier.fillMaxWidth(), true, copy)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                CopyRow(Modifier.fillMaxWidth(), false, copy)
                if (copied != null) Text(if (copied) tr("Ready to paste on desktop") else tr("Ready to paste on phone"),
                    Modifier.padding(14.dp),style = type.bodyMedium)
            }
        } else Box {
            Row(Modifier.fillMaxWidth()) {
                for (send in listOf(true, false)) {
                    Column(Modifier.weight(1f).copyTo(send, copy).padding(vertical = 14.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val arrived = copied == send
                        val lift by animateFloatAsState(if (arrived) 1.12f else 1f,
                            if (material) spring(.6f,800f) else tween(form.press,easing = form.curve))
                        Box(Modifier.scale(lift)) { Destination(send, wallpaper) }
                        AnimatedContent(arrived, transitionSpec = {
                            (fadeIn() + slideInVertically { it/2 }) togetherWith fadeOut(tween(90))
                        }) { done ->
                            Text(if (done) tr("Ready to paste") else if (send) tr("To desktop") else tr("To phone"),
                                style = type.labelLarge,color = if (done) musicAccent() else colors.onSurface,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                    }
                }
            }
            val accent = colors.primary
            val neutral = if (syncing) accent else colors.onSurfaceVariant
            Canvas(Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp)) {
                val end = (size.width / 4 - 52.dp.toPx()).coerceAtMost(68.dp.toPx())
                if (end < 12.dp.toPx()) return@Canvas
                val tip = 5.dp.toPx()
                val stroke = 1.6.dp.toPx()
                for (direction in listOf(-1f, 1f)) {
                    val point = center + Offset(direction * end, 0f)
                    drawLine(neutral.copy(.5f), center, point, stroke)
                    for (side in listOf(-1f, 1f)) {
                        drawLine(neutral, point, point + Offset(-direction * tip, side * tip), stroke, StrokeCap.Round)
                    }
                }
                drawCircle(neutral, 2.5f.dp.toPx())
                if (abs(motion.value) < 1f && motion.value != 0f) {
                    drawCircle(accent, 4.dp.toPx(), center + Offset(end * motion.value, 0f))
                }
            }
        }
    }
}

private fun Modifier.copyTo(send: Boolean, copy: (Boolean) -> Unit) =
    clickable(role = Role.Button, onClickLabel = if (send) tr("Copy phone text to desktop") else tr("Copy desktop text to phone")) {
        copy(send)
    }

@Composable
private fun CopyRow(modifier: Modifier, send: Boolean, copy: (Boolean) -> Unit) {
    Row(modifier.copyTo(send, copy).heightIn(min = 62.dp).padding(horizontal = 10.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally)) {
        Icon(if (send) icons.Computer else icons.PhoneAndroid, null, Modifier.size(23.dp), tint = colors.primary)
        Text(if (send) tr("To desktop") else tr("To phone"), style = type.labelLarge)
    }
}

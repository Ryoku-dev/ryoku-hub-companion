package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*

@Composable
internal fun Files(s: HubState, a: Actions) {
    val d = s.desktop
    val waiting = d?.inbox.orEmpty()
    var side by rememberSaveable(s.selected?.id) { mutableStateOf<Boolean?>(null) }
    val receive = side ?: waiting.isNotEmpty()
    var clear by remember { mutableStateOf(false) }
    if (clear) Confirm(tr("Clear file history?"), tr("Files stay in Downloads on both devices."), tr("Clear"),
        { clear = false }) { a.clearTransfers() }
    ScrollPage {
        Header(tr("Files")) { Glyph(icons.Refresh,tr("Refresh"),a::refresh) }
        if (d == null) ConnectionHint(s,a)
        else if (!d.files) Panel { Item(icons.Lock, tr("File sharing paused"), trf("Unlock %s and allow files in Super + K → Phone.",d.name)) }
        else {
            val inbox = if (waiting.isEmpty()) tr("Receive") else trf("Receive · %d",waiting.size)
            Sections(listOf(tr("Send"),inbox),if (receive) 1 else 0) { side = it == 1 }
            LaunchedEffect(receive) { if (side == null && receive) side = true }
            val duration = form.duration
            val curve = form.curve
            AnimatedContent(receive,transitionSpec = {
                val direction = if (targetState) 1 else -1
                (fadeIn(tween(duration)) + slideInHorizontally(tween(duration,easing = curve)) {
                    direction * it / 18
                }) togetherWith fadeOut(tween(duration/3))
            }) { incoming ->
                Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!incoming || waiting.isEmpty()) {
                        FileFan(d.wallpaper,incoming)
                        Text(if (incoming) tr("Ready to receive") else trf("Send to %s",d.name),
                            Modifier.fillMaxWidth().semantics { heading() }, style = type.headlineSmall,
                            textAlign = TextAlign.Center)
                        Text(if (incoming) trf("On %s, press Super + K and choose Send file in Phone.",d.name)
                             else tr("Choose files here or share to Ryoku Hub from another app."),
                             Modifier.padding(horizontal = 18.dp).fillMaxWidth(), style = type.bodyMedium,
                             color = colors.onSurfaceVariant,textAlign = TextAlign.Center)
                        if (!incoming) Action(tr("Choose files"),icons.Add,enabled = s.progress == null,onClick = a::pickFiles)
                    } else {
                        Section(trf("From %s",d.name))
                        Panel {
                            waiting.forEachIndexed { index, file ->
                                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                if (file.tune != null) TuneOffer(file,a)
                                else Item(Icons.AutoMirrored.Outlined.InsertDriveFile,file.name,fileSize(file.bytes),
                                    { a.receive(file.id) }) {
                                    Icon(icons.Download,tr("Save to Downloads"),tint = colors.primary)
                                }
                            }
                        }
                        val count = waiting.count { it.tune == null }
                        if (count > 1) Action(trf("Save all %d files · %s",count,fileSize(waiting.filter { it.tune == null }.sumOf { it.bytes })),
                            icons.Download,enabled = s.progress == null,onClick = a::receiveAll)
                        if (count > 0) Text(tr("Saves to Downloads → Ryoku Hub"),color = colors.onSurfaceVariant,style = type.bodyMedium)
                    }
                }
            }
        }
        if (s.recent.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Recent"),Modifier.weight(1f).semantics { heading() },style = type.titleLarge)
                TextButton({ clear = true },shape = form.action) { Text(tr("Clear")) }
            }
            Panel {
                s.recent.forEachIndexed { index, file ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    if (file.uri == null) Item(icons.NorthEast,file.name,trf("Sent to %s",s.selected?.name))
                    else Item(icons.SouthWest,file.name,tr("Saved to Downloads"),{ a.openFile(file.uri) }) {
                        if (file.name.substringAfterLast('.', "").lowercase() in editableImages) {
                            TextButton({ a.markup(file) }, enabled = s.progress == null, shape = form.action) {
                                Icon(icons.Edit, null, Modifier.size(18.dp))
                                Text(tr("Mark up"), Modifier.padding(start = 6.dp), style = type.labelLarge)
                            }
                        } else Icon(Icons.AutoMirrored.Outlined.OpenInNew,tr("Open file"),tint = colors.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun FileFan(wallpaper: ImageBitmap?, incoming: Boolean) {
    val design = form
    val spread = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        spread.animateTo(1f, if (design.style == Design.Material) spring(.8f,380f)
            else tween(design.duration, easing = design.curve))
    }
    Box(Modifier.fillMaxWidth().height(168.dp),contentAlignment = Alignment.Center) {
        for (side in listOf(-1,1)) {
            Box(Modifier.size(94.dp,116.dp).graphicsLayer {
                translationX = 48.dp.toPx() * side * spread.value
                translationY = 8.dp.toPx() * spread.value
                rotationZ = 17f * side * spread.value
            }.background(if (side < 0) colors.primaryContainer else colors.primary,form.panel)
                .border(1.dp,colors.outlineVariant,form.panel).padding(12.dp)) {
                Icon(if (side < 0) icons.GraphicEq else icons.Subject,null,Modifier.size(28.dp)
                    .align(if (side < 0) Alignment.TopStart else Alignment.TopEnd),
                    tint = if (side < 0) colors.onPrimaryContainer else colors.onPrimary)
            }
        }
        Box(Modifier.size(94.dp,116.dp).background(colors.surfaceContainerHighest,form.panel)
            .border(1.dp,colors.outlineVariant,form.panel).padding(5.dp).clip(form.shape(6))) {
            if (wallpaper != null) Image(wallpaper,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
            else Cover(Modifier.fillMaxSize())
        }
        Box(Modifier.align(Alignment.BottomCenter).size(46.dp).background(colors.onSurface,form.action),
            contentAlignment = Alignment.Center) {
            Icon(if (incoming) icons.South else icons.North,null,tint = colors.surface)
        }
    }
}

private val editableImages = setOf("png", "jpg", "jpeg", "webp", "bmp", "heic", "heif", "avif")

internal fun fileSize(size: Long) = when {
    size < 1024 -> trf("%d B",size)
    size < 1024 * 1024 -> trf("%d KB",size / 1024)
    else -> trf("%d.%d MB",size / 1048576,size % 1048576 * 10 / 1048576)
}

@Composable
internal fun Transfer(s: HubState, a: Actions) {
    val p = s.progress ?: return
    Panel {
        val action = s.transferLabel ?: tr("Transferring")
        Item(icons.SwapVert, if (p < 0) "$action…" else "$action · ${(100*p).toInt()}%") {
            IconButton(a::cancelTransfer) { Icon(icons.Close,tr("Cancel transfer")) }
        }
        if (p < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator({ p },Modifier.fillMaxWidth())
    }
}

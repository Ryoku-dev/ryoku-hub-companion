package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import dev.ryoku.hub.Pc

@Composable
internal fun DownloadQueue(s: HubState, a: Actions) {
    val k = s.kit
    val focus = LocalFocusManager.current
    val enabled = !k.pending && !k.loading
    val url = k.url.trim()
    val tooLong = url.encodeToByteArray().size > 4096
    val canSend = url.startsWith("https://",ignoreCase = true) && !tooLong && url.none { it.isWhitespace() }
    var confirm by remember(url) { mutableStateOf(false) }
    if (confirm) Confirm(tr("Download on your computer?"),if (url.length > 160) url.take(159) + "…" else url,tr("Download"),{ confirm = false },enabled && canSend) {
        focus.clearFocus()
        a.kit(KitEvent.Queue)
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(top = 8.dp,bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("input") {
            OutlinedTextField(k.url,{ a.kit(KitEvent.Link(it)) },Modifier.fillMaxWidth(), enabled = !k.pending,
                singleLine = true, shape = form.panel, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                label = { Text(tr("Download link")) }, placeholder = { Text("https://") },
                trailingIcon = {
                    IconButton({ confirm = true },enabled = enabled && canSend) {
                        Icon(icons.Download,tr("Download on computer"))
                    }
                })
            if (k.url.isNotBlank() && !canSend) Text(if (tooLong) tr("That link is too long.") else tr("Paste one public HTTPS link."),style = type.bodySmall,
                color = colors.onSurfaceVariant,modifier = Modifier.padding(top = 8.dp))
        }
        if (k.pending || k.loading) item("progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        k.error?.let { error -> item("error") { KitError(error,a) } }
        if (k.jobs.isEmpty() && k.error == null && !k.loading) item("empty") {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp),horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DownloadArt()
                Text(tr("Your queue is clear"),style = type.headlineSmall)
                Text(tr("Share or paste a link. Ryoget downloads it on your computer, then you can save a copy here."),
                    style = type.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        if (k.jobs.isNotEmpty()) item("summary") {
            val speed = k.jobs.sumOf { it.speed }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Desktop queue"),Modifier.weight(1f),style = type.titleLarge)
                if (speed > 0) Text(trf("%s/s",fileSize(speed)),style = type.labelLarge,color = colors.primary)
            }
            if (s.desktop?.files == false) Text(
                trf("To keep a copy here, turn on %s.",Pc.files),style = type.bodySmall,
                color = colors.onSurfaceVariant,modifier = Modifier.padding(top = 6.dp))
            if (k.rates.size >= 2 && k.rates.any { it > 0 }) SpeedTrace(k.rates)
        }
        items(k.jobs,key = { it.id }) { job ->
            val file = job.file
            val saved = file?.let { offer ->
                s.recent.firstOrNull { it.downloadId == offer.id && it.name == offer.name }?.uri
            }
            Panel(Modifier.animateItem()) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(file?.name ?: job.name,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                            Text(downloadDetail(job,saved != null),style = type.bodyMedium,color = colors.onSurfaceVariant)
                        }
                        if (job.state in listOf("queued","active","paused","resolving")) {
                            IconButton({ a.kit(KitEvent.Pause(job)) },enabled = enabled) {
                                if (job.state == "paused") Icon(icons.PlayArrow,trf("Resume %s",job.name))
                                else Icon(icons.Pause,trf("Pause %s",job.name))
                            }
                        } else Icon(when (job.state) {
                            "done" -> icons.CheckCircle
                            "error" -> icons.ErrorOutline
                            else -> icons.Downloading
                        },null,tint = colors.onSurfaceVariant)
                    }
                    if (file != null && s.desktop?.files == true) {
                        DownloadActions(file,saved,enabled && s.progress == null,a)
                    } else if (job.state !in listOf("stopped","done","error")) {
                        if (job.size > 0) {
                            val fraction by animateFloatAsState((job.done / job.size.toFloat()).coerceIn(0f,1f),
                                tween(form.duration,easing = form.curve))
                            val rail = form.shape(if (form.style == Design.Lithic) 3 else form.button)
                            Box(Modifier.fillMaxWidth().height(7.dp).background(colors.surfaceVariant,rail)) {
                                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary,rail))
                            }
                        } else if (job.state != "paused") LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadActions(file: Incoming, saved: String?, enabled: Boolean, a: Actions) {
    val apk = file.name.isApkName()
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (saved == null) {
            FilledTonalButton({ a.saveDownload(file.id) },enabled = enabled,shape = form.action,
                modifier = Modifier.weight(1f),contentPadding = PaddingValues(horizontal = 8.dp)) {
                if (!apk) {
                    Icon(icons.SaveAlt,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(tr("Save to phone"),textAlign = TextAlign.Center)
            }
        } else IconButton({ a.saveDownload(file.id) },enabled = enabled) {
            Icon(icons.SaveAlt,tr("Save another copy"))
        }
        if (apk) {
            Button({ a.saveDownload(file.id,install = true) },enabled = enabled,shape = form.action,
                modifier = Modifier.weight(1f),contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(tr("Install on phone"),textAlign = TextAlign.Center)
            }
        } else if (saved != null) FilledTonalButton({ a.openFile(saved) },shape = form.action,
            modifier = Modifier.weight(1f)) { Text(tr("Open file")) }
    }
}

@Composable
private fun SpeedTrace(rates: List<Long>) {
    val ink = colors.primary
    val lithic = form.style == Design.Lithic
    val glide = remember { Animatable(0f) }
    LaunchedEffect(rates) {
        glide.snapTo(1f)
        glide.animateTo(0f,tween(1000,easing = LinearEasing))
    }
    Canvas(Modifier.fillMaxWidth().padding(top = 8.dp).height(42.dp)) {
        val step = size.width / 38
        val peak = rates.max().coerceAtLeast(1).toFloat()
        val first = size.width - step * (rates.lastIndex - glide.value)
        val path = Path()
        rates.forEachIndexed { index, rate ->
            val y = size.height - (size.height - 2.dp.toPx()) * (rate / peak)
            if (index == 0) path.moveTo(first,y) else path.lineTo(first + index * step,y)
        }
        clipRect {
            drawPath(path,ink,style = Stroke(2.dp.toPx(),join = if (lithic) StrokeJoin.Miter else StrokeJoin.Round))
            path.lineTo(size.width + step * glide.value,size.height)
            path.lineTo(first,size.height)
            path.close()
            if (lithic) clipPath(path) {
                var x = -size.height
                while (x < size.width) {
                    drawLine(ink.copy(alpha = .36f),Offset(x,size.height),Offset(x + size.height,0f),1.dp.toPx())
                    x += 5.dp.toPx()
                }
            } else drawPath(path,ink.copy(alpha = .14f))
        }
    }
}

private fun downloadDetail(job: Download, saved: Boolean): String = buildList {
    add(when (job.state) {
        "active" -> tr("Downloading")
        "error" -> tr("Failed")
        "done" -> if (saved) tr("On both devices") else tr("On computer")
        else -> job.state.replaceFirstChar { it.uppercaseChar() }
    })
    if (job.size > 0) add(if (job.done >= job.size) fileSize(job.size) else "${fileSize(job.done)} / ${fileSize(job.size)}")
    else if (job.done > 0) add(fileSize(job.done))
    if (job.speed > 0) add(trf("%s/s",fileSize(job.speed)))
}.joinToString(" · ")

@Composable
internal fun DownloadArt() {
    val design = form
    val spread = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        spread.animateTo(1f,if (design.style == Design.Material) spring(.8f,380f)
            else tween(design.duration,easing = design.curve))
    }
    Box(Modifier.fillMaxWidth().height(145.dp),contentAlignment = Alignment.Center) {
        listOf(icons.Image,icons.MusicNote).forEachIndexed { i, icon ->
            val side = if (i == 0) -1 else 1
            Box(Modifier.size(76.dp,86.dp).graphicsLayer {
                translationX = 52.dp.toPx() * spread.value * side
                rotationZ = side * 16f * spread.value
                translationY = 8.dp.toPx() * spread.value
            }.background(colors.primaryContainer,form.panel).border(1.dp,colors.outlineVariant,form.panel),
                contentAlignment = Alignment.Center) {
                Icon(icon,null,Modifier.size(30.dp),tint = colors.onPrimaryContainer)
            }
        }
        Box(Modifier.size(78.dp,90.dp).graphicsLayer { translationY = (spread.value - 1f) * 22.dp.toPx() }
            .background(colors.primary,form.panel),contentAlignment = Alignment.Center) {
            Icon(icons.Download,null,Modifier.size(40.dp),tint = colors.onPrimary)
        }
    }
}

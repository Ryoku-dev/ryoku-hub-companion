package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

data class Outgoing(val name: String, val bytes: Long, val thumbnail: ImageBitmap? = null, val issue: String? = null,
                    val song: RyoTrack? = null)

val HubState.shareReady get() = share != null && progress == null && selected != null &&
    if (shareText) desktop?.clipboard == true
    else desktop?.files == true && outgoing.isNotEmpty() && outgoing.none { it.issue != null }

@Composable
internal fun ShareReview(s: HubState, a: Actions) {
    val peer = s.selected
    if (peer == null) {
        val link = s.sharedMusic ?: return
        AlertDialog(onDismissRequest = a::dismissShare,shape = form.shape(form.dialog),
            title = { Text("Open in RyoTunes?") },text = { Text(link) },
            confirmButton = { TextButton(a::openSharedMusic) { Text("Open") } },
            dismissButton = { TextButton(a::dismissShare) { Text("Cancel") } })
        return
    }
    val share = s.share ?: return
    val busy = s.progress != null
    val desktop = s.desktop
    val allowed = if (s.shareText) desktop?.clipboard else desktop?.files
    var choosing by remember { mutableStateOf(false) }
    Dialog({ if (!busy) a.dismissShare() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = form.shape(form.dialog),color = colors.background,
            modifier = Modifier.widthIn(max = 480.dp).padding(18.dp)) {
            Column {
                LazyColumn(Modifier.fillMaxWidth().weight(1f,fill = false)) {
                    item { Destination(peer,s) { choosing = !choosing } }
                    if (choosing) items(s.computers) { computer ->
                        Item(if (computer == peer) icons.CheckCircle else icons.Computer,
                            computer.name,action = { a.select(computer.id); choosing = false })
                    }
                    if (s.shareText) item { Text(share,Modifier.padding(18.dp),style = type.titleMedium) }
                    else if (s.outgoing.isEmpty()) item {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Preparing preview…",Modifier.padding(18.dp),style = type.bodyMedium)
                    } else items(s.outgoing) { file -> Attachment(file,s.outgoing.size == 1,a.tunes) }
                }
                Column(Modifier.padding(horizontal = 18.dp,vertical = 10.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (busy) Transfer(s,a)
                    else {
                        val issue = when {
                            s.notice != null -> s.notice
                            desktop == null -> "Waiting for ${peer.name} on LAN or Tailscale…"
                            allowed != true -> "Unlock ${peer.name} and allow sharing in Super + K → Phone."
                            else -> null
                        }
                        if (issue != null) Text(issue,style = type.bodyMedium,color = colors.onSurfaceVariant)
                        val label = when {
                            s.shareText -> "Copy to desktop"
                            s.outgoing.size > 1 -> "Send ${s.outgoing.size} files"
                            else -> "Send file"
                        }
                        Action(label,if (s.shareText) icons.ContentCopy else icons.UploadFile,
                            enabled = s.shareReady && !choosing,onClick = a::confirmShare)
                        if (!choosing && s.sharedMusic != null)
                            Action("Open in RyoTunes",icons.Headphones,filled = false,onClick = a::openSharedMusic)
                        if (!choosing && desktop?.downloads == true && s.shareText && share.trim().startsWith("https://",true))
                            Action("Download on ${peer.name}",icons.Download,filled = false,onClick = a::downloadLink)
                        TextButton(a::dismissShare,Modifier.align(Alignment.CenterHorizontally),shape = form.action) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Destination(peer: Computer, s: HubState, toggle: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = if (s.shareText) 146.dp else 94.dp)) {
        val wallpaper = s.desktop?.wallpaper
        if (wallpaper != null) Image(wallpaper,null,Modifier.matchParentSize(),contentScale = ContentScale.Crop)
        else Cover(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Ink.copy(.12f),1f to Ink.copy(.92f))))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icons.Computer,null,tint = Ivory)
            Column(Modifier.weight(1f)) {
                Text("To",color = Ivory,style = type.labelMedium)
                Text(peer.name,color = Ivory,style = type.headlineSmall,maxLines = 2,overflow = TextOverflow.Ellipsis)
            }
            if (s.progress == null && s.computers.size > 1) Glyph(icons.ExpandMore,"Change computer",toggle)
        }
    }
}

@Composable
private fun Attachment(file: Outgoing, single: Boolean, music: RyoActions) {
    val thumbnail = file.thumbnail
    if (single && thumbnail != null) Image(thumbnail,"Image preview",Modifier.padding(horizontal = 18.dp)
        .padding(top = 16.dp).fillMaxWidth().heightIn(max = 260.dp).aspectRatio(thumbnail.width.toFloat()/thumbnail.height)
        .clip(form.panel).background(colors.surfaceContainer),contentScale = ContentScale.Fit)
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp,vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (file.song != null) RyoCover(file.song,music,Modifier.size(76.dp).clip(form.panel))
        else if (thumbnail == null) Box(Modifier.size(48.dp).background(colors.secondaryContainer,form.panel),
            contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.InsertDriveFile,null,tint = colors.onSecondaryContainer)
        } else if (!single) Image(thumbnail,null,Modifier.size(56.dp).clip(form.panel),contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(file.song?.title ?: file.name,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
            if (file.song != null) Text(file.song.byline(),style = type.bodyMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
            val size = if (file.bytes < 0) "Size unavailable" else fileSize(file.bytes)
            Text(file.issue ?: if (file.song != null) "${file.name} · $size" else size,style = type.bodyMedium,color = if (file.issue == null) colors.onSurfaceVariant else colors.error)
        }
    }
}

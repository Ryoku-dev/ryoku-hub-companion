package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun ShareReview(s: HubState, a: Actions) {
    val peer = s.selected ?: return
    val share = s.share ?: return
    val busy = s.progress != null
    val desktop = s.desktop
    val allowed = if (s.shareText) desktop?.clipboard else desktop?.files
    var choosing by remember { mutableStateOf(false) }
    Dialog({ if (!busy) a.dismissShare() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = form.shape(form.dialog),color = colors.background,
            modifier = Modifier.widthIn(max = 480.dp).padding(18.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().heightIn(min = 146.dp)) {
                    val wallpaper = desktop?.wallpaper
                    if (wallpaper != null) Image(wallpaper,null,Modifier.matchParentSize(),contentScale = ContentScale.Crop)
                    else Cover(Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                        0f to Ink.copy(.12f),1f to Ink.copy(.92f))))
                    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Icon(icons.Computer,null,tint = Ivory)
                        Text(peer.name,Modifier.weight(1f),color = Ivory,style = type.headlineSmall,
                            maxLines = 2,overflow = TextOverflow.Ellipsis)
                        if (!busy && s.computers.size > 1)
                            Glyph(icons.ExpandMore,"Change computer") { choosing = !choosing }
                    }
                }
                Column(Modifier.padding(18.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (choosing) Panel {
                        s.computers.forEach { computer ->
                            Item(if (computer == peer) icons.CheckCircle else icons.Computer,
                                computer.name,action = { a.select(computer.id); choosing = false })
                        }
                    }
                    Text(share,style = type.titleMedium,maxLines = 5,overflow = TextOverflow.Ellipsis)
                    if (busy) Transfer(s,a)
                    else {
                        val issue = when {
                            s.notice != null -> s.notice
                            desktop == null -> "Waiting for ${peer.name} on LAN or Tailscale…"
                            allowed != true -> "Unlock ${peer.name} and allow sharing in Super + K → Phone."
                            else -> null
                        }
                        if (issue != null) Text(issue,style = type.bodyMedium,color = colors.onSurfaceVariant)
                        Action(if (s.shareText) "Copy to desktop" else "Send files",
                            if (s.shareText) icons.ContentCopy else icons.UploadFile,enabled = allowed == true,
                            onClick = a::confirmShare)
                        if (desktop?.downloads == true && s.shareText && share.trim().startsWith("https://",true))
                            Action("Download on ${peer.name}",icons.Download,filled = false,onClick = a::downloadLink)
                        TextButton(a::dismissShare,Modifier.align(Alignment.CenterHorizontally)) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

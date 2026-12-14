package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
private fun ComputerBanner(s: HubState, a: Actions) {
    val d = s.desktop
    Box(Modifier.fillMaxWidth().heightIn(min = 180.dp).clip(form.panel).background(Ink)
        .clickable { a.open(if (s.selected == null) Page.Pair else Page.Settings) }) {
        Cover(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Ink.copy(.86f), Ink.copy(.4f),Color.Transparent))))
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icons.Computer, null, Modifier.size(31.dp), tint = Ivory)
                Spacer(Modifier.weight(1f))
                if (d != null && d.battery >= 0) {
                    Row(Modifier.background(Ink.copy(.76f),form.action).padding(horizontal = 9.dp,vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(icons.BatteryFull,null,Modifier.size(16.dp),tint = Ivory)
                        Text("${d.battery}%", style = type.labelMedium, color = Ivory)
                    }
                }
            }
            Spacer(Modifier.height(44.dp))
            Text(d?.name ?: s.selected?.name ?: "Pair a computer",color = Ivory,style = type.headlineSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (d != null) Jade else Sun, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(when {
                    d != null -> "Connected"
                    s.selected == null -> "Scan a QR code"
                    s.offlineReason != null -> "Offline"
                    else -> "Connecting…"
                },color = Ivory, style = type.bodyMedium)
            }
        }
    }
}

@Composable
internal fun Home(s: HubState, a: Actions) {
    ScrollPage {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp),verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(Ink,form.action),contentAlignment = Alignment.Center) { Mark(23) }
            Text("Ryoku Hub",Modifier.weight(1f).padding(start = 10.dp),style = type.headlineSmall)
            Glyph(icons.Add, "Add computer") { a.open(Page.Pair) }
        }
        ComputerBanner(s,a)
        val d = s.desktop
        if (d == null) ConnectionHint(s,a)
        else {
            if (d.inbox.isNotEmpty()) Panel {
                Item(icons.Download, if (d.inbox.size == 1) "1 file waiting" else "${d.inbox.size} files waiting",
                    d.inbox.first().name,{ a.open(Page.Files) })
            }
            if (d.files) Action("Send files", icons.UploadFile) { a.pickFiles() }
            if (d.clipboard) {
                Section("Clipboard")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(icons.ContentPasteGo, "Send to PC") { a.clipboard(true) }
                    Tile(icons.ContentCopy, "Copy from PC") { a.clipboard(false) }
                }
            }
            if (d.controls) {
                Section("Media")
                Player(d,a)
            }
            if (!d.files && !d.clipboard && !d.controls)
                Panel { Item(icons.Lock, "Sharing paused", "Unlock your computer and check permissions in Ryoku Settings.") }
        }
    }
}

@Composable
private fun RowScope.Tile(icon: ImageVector, label: String, onClick: () -> Unit) {
    Panel(Modifier.weight(1f)) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp)) {
            Icon(icon, null, Modifier.size(26.dp), tint = colors.primary)
            Spacer(Modifier.height(18.dp))
            Text(label, style = type.titleMedium)
        }
    }
}

@Composable
private fun ConnectionHint(s: HubState, a: Actions) {
    if (s.selected == null) {
        Section("Getting started")
        Panel {
            Item(icons.QrCodeScanner, "Connect your desktop", "Open Ryoku Settings → Phone to pair over Wi-Fi.", { a.open(Page.Pair) })
            Item(icons.Palette, "Appearance",s.look.name, { a.open(Page.Appearance) })
        }
    } else {
        Panel {
            Item(icons.Wifi, "Check your connection",s.offlineReason ?: "Looking for your computer…")
        }
        if (s.offlineReason != null) Action("Try again", icons.Refresh) { a.refresh() }
    }
}

@Composable
internal fun Files(s: HubState, a: Actions) {
    ScrollPage {
        Header("Files") { Glyph(icons.Refresh,"Refresh",a::refresh) }
        val d = s.desktop
        if (d == null) ConnectionHint(s,a)
        else if (!d.files) Panel { Item(icons.Lock, "File sharing paused", "Unlock the computer and enable Files in Ryoku Settings → Phone.") }
        else {
            Text("Send to ${d.name}",color = colors.onSurfaceVariant,style = type.bodyLarge)
            Action("Choose files",icons.UploadFile) { a.pickFiles() }
            Text("You can also share a photo or document to Ryoku Hub from another app.",style = type.bodyMedium,color = colors.onSurfaceVariant)
            Section("From your computer")
            Panel {
                if (d.inbox.isEmpty()) Item(icons.Inbox,"No files waiting","Choose Send file in Ryoku Settings → Phone. Files you accept here go to Downloads.")
                d.inbox.forEach { file ->
                    Item(Icons.AutoMirrored.Outlined.InsertDriveFile, file.name, fileSize(file.bytes), { a.receive(file.id) }) {
                        Icon(icons.Download,"Download",tint = colors.primary)
                    }
                }
            }
        }
    }
}

internal fun fileSize(size: Long) = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KB"
    else -> "${size / 1048576}.${size % 1048576 * 10 / 1048576} MB"
}

@Composable
internal fun Transfer(s: HubState, a: Actions) {
    val p = s.progress ?: return
    Panel {
        Item(icons.SwapVert, if (p < 0) "Transferring…" else "Transferring · ${(100*p).toInt()}%") {
            IconButton(a::cancelTransfer) { Icon(icons.Close,"Cancel transfer") }
        }
        if (p < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator({ p },Modifier.fillMaxWidth())
    }
}

@Composable
private fun Player(d: Desktop,a: Actions) {
    Panel {
        Row(Modifier.padding(start = 18.dp,top = 16.dp,end = 18.dp),verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(colors.primaryContainer,form.panel),contentAlignment = Alignment.Center) {
                Icon(icons.MusicNote,null,tint = colors.primary)
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text(d.track.ifBlank { "Nothing playing" }, style = type.titleMedium, maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text(d.artist.ifBlank { "Desktop audio" },style = type.bodyMedium,color = colors.onSurfaceVariant,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(26.dp,Alignment.CenterHorizontally)) {
            IconButton({ a.control("previous") }) { Icon(icons.SkipPrevious,"Previous") }
            FilledIconButton({ a.control("playPause") },shape = form.action) {
                Icon(if (d.playing) icons.Pause else icons.PlayArrow,if (d.playing) "Pause" else "Play")
            }
            IconButton({ a.control("next") }) { Icon(icons.SkipNext,"Next") }
        }
    }
}

@Composable
internal fun Remote(s: HubState, a: Actions) {
    var locking by remember { mutableStateOf(false) }
    ScrollPage {
        Header("Remote")
        val d = s.desktop
        if (d == null) ConnectionHint(s,a)
        else if (!d.controls) Panel { Item(icons.Lock, "Controls paused", "Unlock the computer and enable controls in Ryoku Settings → Phone.") }
        else {
            Player(d,a)
            var level by remember { mutableStateOf<Float?>(null) }
            val value = level ?: d.volume.toFloat()
            Panel {
                Item(if (d.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,if (d.muted) "Muted" else "Volume",action = { a.control("mute") }) {
                    Text("${value.toInt()}%",style = type.titleMedium,color = colors.primary)
                }
                Slider(value, { level = it },Modifier.padding(horizontal = 22.dp).padding(bottom = 10.dp),
                    valueRange = 0f..100f, onValueChangeFinished = {
                        a.control("volume",value.toInt()); level = null
                    })
            }
            Section(d.name)
            Panel {
                Item(icons.Wallpaper,"Next wallpaper",action = { a.control("nextWallpaper") })
                Item(icons.Lock,"Lock computer",action = { locking = true })
            }
            if (locking) Confirm("Lock ${d.name}?", "Sharing pauses until you unlock it on the computer.", "Lock",
                { locking = false }) { a.control("lock") }
        }
    }
}

@Composable
internal fun Settings(s: HubState, a: Actions) {
    var removing by remember { mutableStateOf<Computer?>(null) }
    ScrollPage {
        Header("Settings")
        Section("Computers")
        Panel {
            for (peer in s.computers) {
                val active = peer == s.selected
                Item(if (active) icons.CheckCircle else icons.Computer,peer.name,
                    if (active) "Selected" else "Tap to switch",{ a.select(peer.id) }) {
                    IconButton({ removing = peer }) { Icon(icons.LinkOff,"Forget ${peer.name}") }
                }
            }
            Item(icons.Add, "Pair a computer", action = { a.open(Page.Pair) })
        }
        Section("Preferences")
        Panel {
            Item(icons.Palette,"Appearance",s.look.name + if (s.follow) " · Follow desktop" else "",{ a.open(Page.Appearance) })
            if (s.selected != null) Toggle(icons.ContentPaste,"Sync clipboard","Sync new text while Hub is open or when you return within two minutes. Use only with a trusted PC.",s.syncing,a::sync)
        }
        if (s.selected != null) {
            Text("Manage file, clipboard and remote permissions on your computer in Ryoku Settings → Phone.",
                style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        removing?.let { peer ->
            Confirm("Forget ${peer.name}?", "You’ll need to pair again. Pending files may be lost. If offline, also remove this phone on the computer.", "Forget",
                { removing = null }) { a.forget(peer.id) }
        }
    }
}

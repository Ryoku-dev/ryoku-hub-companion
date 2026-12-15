package dev.ryoku.hub.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*

@Composable
internal fun Files(s: HubState, a: Actions) {
    ScrollPage {
        Header("Files") { Glyph(icons.Refresh,"Refresh",a::refresh) }
        val d = s.desktop
        if (d == null) ConnectionHint(s,a)
        else if (!d.files) Panel { Item(icons.Lock, "File sharing paused", "Unlock the computer and enable Files in Ryoku Settings → Phone.") }
        else {
            if (s.recent.isEmpty() && d.inbox.isEmpty()) PairIllustration(d.wallpaper)
            Action("Send to ${d.name}", icons.UploadFile) { a.pickFiles() }
            if (d.inbox.isNotEmpty() || s.recent.isEmpty()) Section("From ${d.name}")
            if (d.inbox.isNotEmpty() || s.recent.isEmpty()) Panel {
                if (d.inbox.isEmpty()) Item(icons.Inbox,"No files waiting","Choose Send file in Ryoku Settings → Phone. Files you accept here go to Downloads.")
                d.inbox.forEach { file ->
                    if (file.tune != null) TuneOffer(file,a)
                    else Item(Icons.AutoMirrored.Outlined.InsertDriveFile, file.name, fileSize(file.bytes), { a.receive(file.id) }) {
                        Icon(icons.Download,"Download",tint = colors.primary)
                    }
                }
            }
            if (s.recent.isNotEmpty()) {
                Section("This session")
                Panel {
                    s.recent.forEachIndexed { index, file ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        if (file.uri == null) Item(icons.Upload,file.name,"Sent to ${d.name}")
                        else Item(icons.Download,file.name,"Saved to Downloads",{ a.openFile(file.uri) }) {
                            if (file.name.substringAfterLast('.', "").lowercase() in editableImages) {
                                TextButton({ a.markup(file) }, enabled = s.progress == null, shape = form.action) {
                                    Icon(icons.Edit, null, Modifier.size(18.dp))
                                    Text("Mark up", Modifier.padding(start = 6.dp), style = type.labelLarge)
                                }
                            } else Icon(Icons.AutoMirrored.Outlined.OpenInNew,"Open file",tint = colors.primary)
                        }
                    }
                }
            }
        }
    }
}

private val editableImages = setOf("png", "jpg", "jpeg", "webp", "bmp", "heic", "heif", "avif")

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

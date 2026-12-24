package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun PhotoReview(photo: PhotoPreview, s: HubState, a: Actions) {
    val busy = s.progress != null
    Dialog(onDismissRequest = { if (!busy) a.discardPhoto() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = form.shape(form.dialog), color = colors.background,
            modifier = Modifier.widthIn(max = 500.dp).padding(18.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(s.selected?.name.orEmpty(), style = type.bodyMedium, color = colors.primary)
                Text(photo.folder, style = type.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Image(photo.image, tr("Photo preview"),Modifier.fillMaxWidth().heightIn(max = 360.dp)
                    .aspectRatio(photo.image.width.toFloat() / photo.image.height).clip(form.panel),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                if (busy) Transfer(s,a)
                else {
                    s.notice?.let { Text(it, color = colors.error,style = type.bodyMedium) }
                    Action(tr("Save to folder"),icons.CreateNewFolder) { a.sendPhoto() }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = a::discardPhoto) { Text(tr("Discard")) }
                        TextButton(onClick = a::takePhoto) { Text(tr("Retake")) }
                    }
                }
            }
        }
    }
}

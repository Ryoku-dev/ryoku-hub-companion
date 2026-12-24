package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp

@Composable
internal fun Kit(s: HubState, a: Actions) {
    val desktop = s.desktop
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header(tr("Kit")) {
            if (desktop != null) Text(desktop.name,style = type.labelLarge, color = colors.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 130.dp),maxLines = 1,overflow = TextOverflow.Ellipsis)
            Glyph(icons.CollectionsBookmark,tr("Binder")) { a.open(Page.Binder) }
            Glyph(icons.Refresh,tr("Refresh")) { if (desktop?.downloads == true) a.kit(KitEvent.Refresh) else a.refresh() }
        }
        when {
            desktop == null -> ConnectionHint(s,a)
            desktop.downloads -> DownloadQueue(s,a)
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(14.dp)) {
                DownloadArt()
                Text(tr("Download on your computer"),style = type.headlineSmall,textAlign = TextAlign.Center)
                Text(tr("Share a link from your browser, then follow its progress here."),
                    style = type.bodyLarge,color = colors.onSurfaceVariant,textAlign = TextAlign.Center)
                Panel { Item(icons.Lock,tr("On your computer"),tr("Super + K → Phone → Access → Tools → Downloads")) }
            }
        }
    }
}

@Composable
internal fun KitError(error: String, a: Actions) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(error,Modifier.weight(1f),color = colors.onSurfaceVariant,style = type.bodyMedium)
        TextButton({ a.kit(KitEvent.Refresh) },shape = form.action) { Text(tr("Refresh")) }
    }
}

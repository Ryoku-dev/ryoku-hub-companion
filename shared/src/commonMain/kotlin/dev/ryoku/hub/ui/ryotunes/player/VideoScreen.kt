package dev.ryoku.hub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun RowScope.SongVideoToggle(video: Boolean, switch: () -> Unit) {
    Box(Modifier.weight(1f),contentAlignment = Alignment.Center) {
        Row(Modifier.selectableGroup().clip(form.action).background(colors.surfaceContainerHigh).padding(3.dp)) {
            for (label in listOf("Song","Video")) {
                val selected = video == (label == "Video")
                Box(Modifier.weight(1f,fill = false).clip(form.action)
                    .background(if (selected) colors.primary else colors.surfaceContainerHigh)
                    .selectable(selected,role = Role.Tab) { if (!selected) switch() }
                    .padding(horizontal = 18.dp,vertical = 10.dp),contentAlignment = Alignment.Center) {
                    Text(label,maxLines = 1,style = type.labelLarge,
                        color = if (selected) colors.onPrimary else colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun VideoScreen(song: RyoTrack, modifier: Modifier, back: () -> Unit, external: () -> Unit,
                embed: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight
        Column(Modifier.fillMaxSize(),horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) { Icon(icons.Close,"Return to song") }
                SongVideoToggle(true,back)
                IconButton(external) { Icon(Icons.AutoMirrored.Outlined.OpenInNew,"Open YouTube") }
            }
            if (!wide) Spacer(Modifier.weight(1f))
            embed(if (wide) Modifier.fillMaxWidth().weight(1f)
                else Modifier.fillMaxWidth().heightIn(min = 200.dp).aspectRatio(16f/9f))
            if (!wide) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text(song.title,style = type.titleLarge,maxLines = 2,overflow = TextOverflow.Ellipsis)
                    Text(song.byline(),style = type.bodyLarge,color = colors.onSurfaceVariant,maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                TextButton(external) { Text("Open in YouTube") }
            }
        }
    }
}

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal fun trackTime(ms: Long) = "${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2,'0')}"

@Composable
internal fun MusicRow(
    item: MusicItem, media: MusicMedia?, current: Boolean, pending: Boolean, enabled: Boolean,
    modifier: Modifier, first: Boolean, last: Boolean, choose: () -> Unit
) {
    val image = albumArt(media, item.art)
    val joined = form.style == Design.Material
    val upper = if (first || current) 16.dp else 4.dp
    val lower = if (last || current) 16.dp else 4.dp
    val shape = if (joined) RoundedCornerShape(upper, upper, lower, lower) else form.panel
    val bg by animateColorAsState(
        when {
            current -> lerp(colors.surface, colors.primary, .18f)
            joined || form.style == Design.Adwaita -> colors.surface
            else -> Color.Transparent
        }, tween(form.press, easing = form.curve))
    val detail = when {
        item.playlist && item.count >= 0 -> if (item.count == 1) tr("1 song") else trf("%d songs",item.count)
        else -> item.artist
    }
    Column(modifier.fillMaxWidth().padding(bottom = if (joined) 2.dp else 0.dp)) {
        Row(Modifier.fillMaxWidth().clip(shape).background(bg).semantics { selected = current }
            .clickable(enabled = enabled, role = Role.Button,
                onClickLabel = if (item.playlist) tr("Browse playlist") else tr("Play on computer"), onClick = choose)
            .padding(horizontal = if (joined || current) 12.dp else 6.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Album(Modifier.size(50.dp), image, item.playlist)
            Column(Modifier.weight(1f)) {
                Text(item.title, style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail.isNotBlank()) Text(detail, style = type.bodyMedium, maxLines = 1,
                    color = colors.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
            }
            if (item.durationMs > 0 && !item.playlist)
                Text(trackTime(item.durationMs), style = type.labelMedium, color = colors.onSurfaceVariant)
            if (pending) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else if (item.playlist || enabled || current) Icon(when {
                item.playlist -> icons.ChevronRight
                current -> icons.Equalizer
                else -> icons.PlayArrow
            }, null, tint = if (current) musicAccent() else colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
        if (!joined && !last) HorizontalDivider(Modifier.padding(start = 68.dp), color = colors.outlineVariant)
    }
}

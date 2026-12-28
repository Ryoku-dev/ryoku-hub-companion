package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

internal val workspaces = listOf(Page.Home,Page.Ryoni,Page.RyoTunes)

// Hub, Ryoni and RyoTunes hang the switch here, so it keeps its place and its size between them: its room
// is what is left beside three buttons, the most any of the three has. The margins are the bottom bar's.
@Composable
internal fun WorkspaceHeader(current: Page, open: (Page) -> Unit, modifier: Modifier = Modifier,
                             overWallpaper: Boolean = false, actions: @Composable RowScope.() -> Unit = {}) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = maxWidth - 24.dp - 48.dp * 3
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp,vertical = 8.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.widthIn(max = room)) { WorkspaceSwitch(current,open,overWallpaper) }
            Spacer(Modifier.weight(1f))
            actions()
        }
    }
}

@Composable
internal fun WorkspaceSwitch(current: Page, open: (Page) -> Unit, overWallpaper: Boolean = false) {
    val haptic = LocalHapticFeedback.current
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints {
        val full = maxWidth >= 136.dp + 137.dp * scale
        val iconsAndText = maxWidth >= 104.dp + 130.dp * scale
        val iconSize = if (full) 18.dp else 16.dp
        val activeTitle = maxWidth >= 139.dp + 70.dp * scale
        val labels = iconsAndText || maxWidth >= 57.dp + 132.dp * scale
        val shape = form.action
        val style = if (full) type.labelLarge else type.bodyMedium
        Row(Modifier.selectableGroup().clip(shape)
            .background(if (overWallpaper) Ink.copy(.7f) else colors.surfaceContainerHigh).padding(3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            for (page in workspaces) {
                val active = page == current
                val title = if (page == Page.Home) "Hub" else page.name
                val tint by animateColorAsState(when {
                    active -> colors.onPrimary
                    overWallpaper -> Ivory
                    else -> colors.onSurface
                },tween(form.press))
                val fill by animateColorAsState(if (active) colors.primary else Color.Transparent,tween(form.press))
                val showText = labels || active && activeTitle
                val padding = when { full -> 10.dp; iconsAndText -> 6.dp; labels -> 8.dp; else -> 12.dp }
                Row(Modifier.clip(shape).background(fill).selectable(active,role = Role.Tab) {
                    if (!active) {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        open(page)
                    }
                }.semantics { if (!showText) contentDescription = title }
                    .heightIn(min = 42.dp).padding(horizontal = padding),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(if (full) 5.dp else 3.dp)) {
                    if (iconsAndText || !labels) when (page) {
                        Page.Home -> Icon(icons.Devices,null,Modifier.size(iconSize),tint)
                        Page.Ryoni -> RyoniMark(tint,Modifier.size(iconSize))
                        else -> Icon(icons.GraphicEq,null,Modifier.size(iconSize),tint)
                    }
                    if (showText) Text(title,style = style,color = tint,maxLines = 1)
                }
            }
        }
    }
}

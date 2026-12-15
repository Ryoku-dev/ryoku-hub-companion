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

@Composable
internal fun WorkspaceSwitch(current: Page, open: (Page) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val overWallpaper = current == Page.Home
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints {
        val iconsAndText = maxWidth >= 136.dp + 137.dp * scale
        val activeTitle = maxWidth >= 139.dp + 70.dp * scale
        val labels = iconsAndText || maxWidth >= 57.dp + 142.dp * scale
        val shape = form.action
        val style = if (iconsAndText) type.labelLarge else type.bodyMedium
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
                val padding = if (iconsAndText) 10.dp else if (labels) 8.dp else 12.dp
                Row(Modifier.clip(shape).background(fill).selectable(active,role = Role.Tab) {
                    if (!active) {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        open(page)
                    }
                }.semantics { if (!showText) contentDescription = title }
                    .heightIn(min = 42.dp).padding(horizontal = padding),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (iconsAndText || !labels) when (page) {
                        Page.Home -> Icon(icons.Devices,null,Modifier.size(18.dp),tint)
                        Page.Ryoni -> RyoniMark(tint,Modifier.size(18.dp))
                        else -> Icon(icons.GraphicEq,null,Modifier.size(18.dp),tint)
                    }
                    if (showText) Text(title,style = style,color = tint,maxLines = 1)
                }
            }
        }
    }
}

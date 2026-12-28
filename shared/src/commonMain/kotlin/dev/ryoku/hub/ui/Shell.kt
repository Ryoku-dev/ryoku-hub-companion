package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.foundation.selection.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun Hub(s: HubState, a: Actions, camera: @Composable (Modifier) -> Unit) {
    HubTheme(s) {
        if (!s.ready) return@HubTheme
        val tabs = s.page.hubTab
        val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        val duration = form.duration
        val shift = with(LocalDensity.current) { 14.dp.roundToPx() }
        val easing = form.curve
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize(),contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = when (s.page) { Page.Viewer -> androidx.compose.ui.unit.Dp.Infinity; Page.Desk -> 1200.dp; else -> 600.dp }).fillMaxSize().imePadding()) {
                    AnimatedContent(s.page, Modifier.weight(1f), transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (fadeIn(tween(duration,easing = easing)) +
                            slideInHorizontally(tween(duration,easing = easing)) { direction * minOf(shift,it / 12) }) togetherWith
                            (fadeOut(tween(duration,easing = easing)) +
                                slideOutHorizontally(tween(duration,easing = easing)) { -direction * minOf(shift,it / 12) })
                    }) { page ->
                        val inset = if (page == Page.Welcome || page == Page.Home || page == Page.Desk || page == Page.Viewer) Modifier else Modifier.statusBarsPadding()
                            .then(if (!page.hubTab && page != Page.RyoTunes) Modifier.navigationBarsPadding() else Modifier)
                        Box(inset.fillMaxSize()) {
                            when (page) {
                                Page.Welcome -> Welcome(a)
                                Page.Appearance -> Appearance(s,a)
                                Page.Pair -> Pairing(s,a)
                                Page.Scan -> Scanner(a,camera)
                                Page.Home -> Home(s,a)
                                Page.Files -> Files(s,a)
                                Page.RyoTunes -> if (s.page == page) saved.SaveableStateProvider("ryotunes") {
                                    if (s.desktopControl) Box(Modifier.fillMaxSize().navigationBarsPadding()) {
                                        DesktopMusic(s,a)
                                    } else RyoBrowser(a.tunes,a::open,s.desktop?.inbox?.count { it.tune != null } ?: 0,
                                        if (s.playback == null) null else ({ PhonePlayer(s.playback,a) }))
                                }
                                Page.DesktopMusic -> DesktopMusic(s,a)
                                Page.Remote -> Remote(s,a)
                                Page.Kit -> Kit(s,a)
                                Page.Trackpad -> Trackpad(s,a)
                                Page.Desk -> Desk(s,a)
                                Page.Mirror -> Mirror(s,a)
                                Page.Viewer -> if (s.page == Page.Viewer) Viewer(s,a)
                                Page.Ryoni -> if (s.page == page) {
                                    if (s.computers.isNotEmpty()) CompositionLocalProvider(LocalSay provides a::say) { a.Ryoni() }
                                    else RyoniAccess(a)
                                }
                                Page.Binder -> if (s.page == page) {
                                    if (s.desktop?.binder == true) a.Binder(a::back) else BinderAccess(s,a)
                                }
                                Page.About -> About(s,a)
                                Page.Network -> Network(s,a)
                                Page.Settings -> Settings(s,a)
                            }
                        }
                    }
                    if (tabs) {
                        if (s.playback != null && s.page != Page.DesktopMusic) PhonePlayer(s.playback,a)
                        BottomNavigation(s.page,listOf(
                            Destination(Page.Home,tr("Desktop"),icons.Home),
                            Destination(Page.Files,tr("Files"),icons.Folder,s.desktop?.inbox?.size ?: 0),
                            Destination(Page.DesktopMusic,tr("Music"),icons.GraphicEq),
                            Destination(Page.Remote,tr("Control"),icons.Tune),
                            Destination(Page.Kit,tr("Kit"),icons.Widgets)
                        ),open = a::open)
                    }
                }
                RyoOverlays(s,a)
                if (s.progress != null && s.photo == null && s.markup == null && s.share == null)
                    Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 90.dp)) { Transfer(s,a) }
                s.notice?.let { message ->
                    LaunchedEffect(message) { delay(3000); a.clearNotice() }
                    Snackbar(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp)
                        .clickable { a.clearNotice() },shape = form.panel) { Text(message) }
                }
            }
        }
        if (s.markup != null) Markup(s.markup,s,a)
        else if (s.photo != null) PhotoReview(s.photo,s,a)
        else if (s.share != null && (s.sharedMusic != null ||
            (s.page >= Page.Home && s.page != Page.Network && s.selected != null))) ShareReview(s,a)
    }
}

@Composable
internal fun Confirm(title: String, body: String, button: String, dismiss: () -> Unit, enabled: Boolean = true, accept: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },text = { Text(body) },
        shape = form.shape(form.dialog),
        dismissButton = { TextButton(dismiss) { Text(tr("Cancel")) } },
        confirmButton = { Button({ accept(); dismiss() }, enabled = enabled, shape = form.action) { Text(button) } })
}

internal val Page.hubTab get() = this in Page.Home..Page.Kit

internal data class Destination<T>(val id: T, val label: String, val icon: ImageVector, val badge: Int = 0)

// One floating bar for Hub, Ryoni and RyoTunes. The chosen tab grows into a labelled pill,
// the rest stay icons, so six tabs fit a phone. It sits on the page colour: no slab, no seam.
@Composable
internal fun <T> BottomNavigation(current: T, items: List<Destination<T>>, compact: Boolean = false, open: (T) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val look = form.style
    val material = look == Design.Material
    val corner = when (look) { Design.Material -> 999; Design.Adwaita -> 15; else -> 8 }
    val shape = form.shape(corner)
    val page = colors.background
    Box(Modifier.fillMaxWidth().drawBehind {
        val fade = 24.dp.toPx()
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to page,
            startY = -fade, endY = 0f), topLeft = androidx.compose.ui.geometry.Offset(0f, -fade),
            size = androidx.compose.ui.geometry.Size(size.width, fade))
        drawRect(page)
    }.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(64.dp).shadow(if (material) 6.dp else 2.dp, shape)
            .background(colors.surfaceContainerHigh, shape).selectableGroup().padding(6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (item in items) {
                val active = item.id == current
                // ponytail: Material springs, the other three ease on their own curve
                val grow by animateFloatAsState(if (active && !compact) 1f else 0f,
                    if (material) spring(.8f, 380f) else tween(form.duration, easing = form.curve))
                val fill by animateColorAsState(if (active) colors.primaryContainer else Color.Transparent, tween(form.press))
                val tint by animateColorAsState(if (active) colors.onPrimaryContainer else colors.onSurfaceVariant, tween(form.press))
                // a translated label longer than any English one widens its pill
                val room = (item.label.length / 9f).coerceIn(1f, 2f)
                Row(Modifier.weight(1f + 1.4f * room * grow).fillMaxHeight().clip(shape).background(fill, shape)
                    .selectable(active, role = Role.Tab) {
                        if (!active) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        open(item.id)
                    }.semantics { contentDescription = item.label },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    BadgedBox(badge = { if (item.badge > 0) Badge(containerColor = colors.primary) { Text(item.badge.toString()) } }) {
                        Icon(item.icon, null, Modifier.size(22.dp), tint = tint)
                    }
                    if (grow > .01f) Text(item.label, Modifier.padding(start = 8.dp * grow).alpha(grow),
                        color = tint, style = type.labelLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

package dev.ryoku.hub.ui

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
        val material = form.style == Design.Material
        val lithic = form.style == Design.Lithic
        val duration = if (lithic) 240 else form.duration
        val shift = with(LocalDensity.current) { 14.dp.roundToPx() }
        val easing = form.curve
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize(),contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = when (s.page) { Page.Viewer -> androidx.compose.ui.unit.Dp.Infinity; Page.Desk -> 1200.dp; else -> 600.dp }).fillMaxSize().imePadding()) {
                    AnimatedContent(s.page, Modifier.weight(1f), transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        if (material) {
                            val enter = fadeIn(spring(1f,800f)) + scaleIn(spring(.8f,380f),initialScale = .935f) +
                                slideInHorizontally(spring(.8f,380f)) { direction * it / 10 }
                            enter togetherWith (fadeOut(tween(115)) + scaleOut(tween(165),targetScale = 1.028f))
                        } else (fadeIn(tween(duration,easing = easing)) +
                            slideInHorizontally(tween(duration,easing = easing)) {
                                direction * (if (lithic) shift else it / 9)
                            }) togetherWith fadeOut(tween(duration/2))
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
                                    RyoBrowser(a.tunes,a::open,s.desktop?.inbox?.count { it.tune != null } ?: 0,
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
                                    if (s.desktop?.ryoni == true) a.Ryoni(s.desktop) else RyoniAccess(s,a)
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
                            Destination(Page.Home,"Desktop",icons.Home),
                            Destination(Page.Files,"Files",icons.Folder,s.desktop?.inbox?.size ?: 0),
                            Destination(Page.DesktopMusic,"Music",icons.GraphicEq),
                            Destination(Page.Remote,"Control",icons.Tune),
                            Destination(Page.Kit,"Kit",icons.Widgets)
                        ),a::open)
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
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
        confirmButton = { Button({ accept(); dismiss() }, enabled = enabled, shape = form.action) { Text(button) } })
}

internal val Page.hubTab get() = this in Page.Home..Page.Kit

internal data class Destination<T>(val id: T, val label: String, val icon: ImageVector, val badge: Int = 0)

@Composable
internal fun <T> BottomNavigation(current: T, items: List<Destination<T>>, open: (T) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val look = form.style
    fun choose(item: Destination<T>) {
        if (current != item.id) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        open(item.id)
    }
    @Composable fun Symbol(item: Destination<T>, tint: Color) {
        val scale by animateFloatAsState(if (item.id == current) 1.09f else .94f,
            if (look == Design.Material) spring(.6f,800f) else tween(form.press, easing = form.curve))
        BadgedBox(badge = {
            if (item.badge > 0) Badge(containerColor = colors.primary) { Text(item.badge.toString()) }
        }) {
            Icon(item.icon,null,Modifier.size(23.dp).scale(scale),tint = tint)
        }
    }
    @Composable fun Label(item: Destination<T>) {
        Text(item.label,style = type.labelMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
    }
    if (look == Design.Material) {
        NavigationBar(containerColor = colors.surfaceContainer,tonalElevation = 0.dp) {
            items.forEach { item ->
                NavigationBarItem(selected = item.id == current,onClick = { choose(item) },
                    icon = { Symbol(item,LocalContentColor.current) },label = { Label(item) })
            }
        }
        return
    }
    Column(Modifier.background(colors.surface).navigationBarsPadding()) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().selectableGroup().padding(4.dp),verticalAlignment = Alignment.CenterVertically) {
            for (item in items) {
                val active = current == item.id
                val fg by animateColorAsState(if (!active) colors.onSurfaceVariant
                    else if (look == Design.Lithic) colors.onSurface else colors.primary,tween(form.press))
                val bg by animateColorAsState(if (active && look != Design.Fluent)
                    colors.primaryContainer else Color.Transparent,tween(form.press))
                Column(Modifier.weight(1f).clip(form.action).background(bg)
                    .selectable(active, role = Role.Tab) { choose(item) }.padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Symbol(item,fg)
                    CompositionLocalProvider(LocalContentColor provides fg) { Label(item) }
                    if (look == Design.Fluent) Box(Modifier.size(18.dp,2.dp)
                        .background(if (active) fg else Color.Transparent,form.action))
                }
            }
        }
    }
}

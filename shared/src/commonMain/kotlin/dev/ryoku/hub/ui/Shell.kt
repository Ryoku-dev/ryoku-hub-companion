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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun Hub(s: HubState, a: Actions, camera: @Composable (Modifier) -> Unit) {
    HubTheme(s) {
        if (!s.ready) return@HubTheme
        val tabs = s.page in Page.Home..Page.Kit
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
                            .then(if (page !in Page.Home..Page.Kit) Modifier.navigationBarsPadding() else Modifier)
                        Box(inset.fillMaxSize()) {
                            when (page) {
                                Page.Welcome -> Welcome(a)
                                Page.Appearance -> Appearance(s,a)
                                Page.Pair -> Pairing(s,a)
                                Page.Scan -> Scanner(a,camera)
                                Page.Home -> Home(s,a)
                                Page.Files -> Files(s,a)
                                Page.RyoTunes -> saved.SaveableStateProvider("ryotunes") { RyoBrowser(a.tunes) }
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
                        if (s.playback != null) PhonePlayer(s.playback,a) else RyoBar(a.tunes)
                    }
                    if (tabs) Navigation(s,a)
                }
                RyoOverlays(a.tunes)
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
        else if (s.share != null && s.page >= Page.Home && s.page != Page.Network && s.selected != null) ShareReview(s,a)
    }
}

@Composable
internal fun Confirm(title: String, body: String, button: String, dismiss: () -> Unit, enabled: Boolean = true, accept: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },text = { Text(body) },
        shape = form.shape(form.dialog),
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
        confirmButton = { Button({ accept(); dismiss() }, enabled = enabled, shape = form.action) { Text(button) } })
}

@Composable
private fun Navigation(s: HubState,a: Actions) {
    val items = listOf(Page.Home to icons.Home, Page.Files to icons.Folder, Page.RyoTunes to icons.GraphicEq,
        Page.Remote to icons.Tune, Page.Kit to icons.Widgets)
    val count = s.desktop?.inbox?.size ?: 0
    val haptic = LocalHapticFeedback.current
    fun choose(page: Page) {
        if (s.page == page) return
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        a.open(page)
    }
    @Composable fun Symbol(page: Page, tint: Color) {
        val scale by animateFloatAsState(if (page == s.page) 1.09f else .94f,
            if (s.look == Design.Material) spring(.6f,800f) else tween(form.press, easing = form.curve))
        BadgedBox(badge = {
            if (page == Page.Files && count > 0) Badge(containerColor = colors.primary) { Text(count.toString()) }
        }) {
            Icon(items.first { it.first == page }.second,null,Modifier.size(23.dp).scale(scale),tint = tint)
        }
    }
    @Composable fun Label(page: Page) {
        Text(when (page) { Page.Home -> "Desktop"; Page.Remote -> "Control"; else -> page.name },style = type.labelMedium,
            maxLines = 1,overflow = TextOverflow.Ellipsis)
    }
    if (s.look == Design.Material) {
        NavigationBar(containerColor = colors.surfaceContainer,tonalElevation = 0.dp) {
            items.forEach { (page,_) ->
                NavigationBarItem(selected = page == s.page,onClick = { choose(page) },
                    icon = { Symbol(page,LocalContentColor.current) },label = { Label(page) })
            }
        }
        return
    }
    Column(Modifier.background(colors.surface).navigationBarsPadding()) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().selectableGroup().padding(4.dp),verticalAlignment = Alignment.CenterVertically) {
            for ((page, _) in items) {
                val active = s.page == page
                val material = form.style == Design.Material
        val lithic = s.look == Design.Lithic
                val fg by animateColorAsState(if (!active) colors.onSurfaceVariant
                    else if (lithic) colors.onSurface else colors.primary,tween(form.press))
                val bg by animateColorAsState(if (active && s.look != Design.Fluent)
                    colors.primaryContainer else Color.Transparent,tween(form.press))
                Column(Modifier.weight(1f).clip(form.action).background(bg)
                    .selectable(active, role = Role.Tab) { choose(page) }.padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Symbol(page,fg)
                    CompositionLocalProvider(LocalContentColor provides fg) { Label(page) }
                    if (s.look == Design.Fluent) Box(Modifier.size(18.dp,2.dp)
                        .background(if (active) fg else Color.Transparent,form.action))
                }
            }
        }
    }
}

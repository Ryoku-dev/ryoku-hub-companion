package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun Hub(s: HubState, a: Actions, camera: @Composable (Modifier) -> Unit) {
    HubTheme(s) {
        if (!s.ready) return@HubTheme
        val tabs = s.page >= Page.Home
        val duration = form.duration
        val easing = form.curve
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize(),contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 600.dp).fillMaxSize().imePadding()) {
                    AnimatedContent(s.page, Modifier.weight(1f), transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (fadeIn(tween(duration,easing = easing)) + slideInHorizontally(tween(duration,easing = easing)) {
                            direction * it / 9
                        }) togetherWith fadeOut(tween(duration/2))
                    }) { page ->
                        val inset = if (page == Page.Welcome || page == Page.Home) Modifier else Modifier.statusBarsPadding()
                            .then(if (page < Page.Home) Modifier.navigationBarsPadding() else Modifier)
                        Box(inset.fillMaxSize()) {
                            when (page) {
                                Page.Welcome -> Welcome(a)
                                Page.Appearance -> Appearance(s,a)
                                Page.Pair -> Pairing(s,a)
                                Page.Scan -> Scanner(a,camera)
                                Page.Home -> Home(s,a)
                                Page.Files -> Files(s,a)
                                Page.Remote -> Remote(s,a)
                                Page.Settings -> Settings(s,a)
                            }
                        }
                    }
                    if (tabs) Navigation(s,a)
                }
                if (s.progress != null)
                    Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 90.dp)) { Transfer(s,a) }
                s.notice?.let { message ->
                    LaunchedEffect(message) { delay(3000); a.clearNotice() }
                    Snackbar(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp)
                        .clickable { a.clearNotice() },shape = form.panel) { Text(message) }
                }
            }
        }
        if (s.share != null && tabs && s.selected != null) {
            val canSend = if (s.shareText) s.desktop?.clipboard else s.desktop?.files
            val title = if (s.shareText) "Copy to ${s.selected.name}?" else "Send to ${s.selected.name}?"
            val hint = when {
                canSend == true -> s.share
                s.desktop == null -> "Waiting for ${s.selected.name} on LAN or Tailscale…"
                else -> "Unlock your computer and allow sharing in Ryoku Settings → Phone."
            }
            AlertDialog(onDismissRequest = a::dismissShare, title = { Text(title) }, shape = form.shape(form.dialog),
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(hint)
                        if (s.computers.size > 1) {
                            Section("Send to")
                            s.computers.forEach { computer ->
                                Item(if (computer == s.selected) icons.CheckCircle else icons.Computer,
                                    computer.name, action = { a.select(computer.id) })
                            }
                        }
                    }
                },
                dismissButton = { TextButton(a::dismissShare) { Text("Cancel") } },
                confirmButton = {
                    Button({ a.confirmShare(); a.dismissShare() }, enabled = canSend == true && s.progress == null,
                        shape = form.action) { Text(if (s.shareText) "Copy" else "Send") }
                })
        }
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
    val items = listOf(Page.Home to icons.Home, Page.Files to icons.Folder, Page.Remote to icons.Tune, Page.Settings to icons.Settings)
    Column(Modifier.background(colors.surface).navigationBarsPadding()) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
            for ((page, icon) in items) {
                val active = s.page == page
                val fg = if (active) colors.primary else colors.onSurfaceVariant
                val highlight = if (active && s.look != Design.Fluent) colors.primaryContainer else Color.Transparent
                Column(Modifier.weight(1f).semantics { selected = active }.clip(form.action)
                    .clickable(role = Role.Tab) { a.open(page) }.padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(60.dp,32.dp).background(highlight,form.action),contentAlignment = Alignment.Center) {
                        Icon(icon,null,Modifier.size(22.dp),tint = fg)
                        if (active && s.look == Design.Fluent) Box(Modifier.align(Alignment.BottomCenter)
                            .size(18.dp,2.dp).background(fg,form.action))
                        if (page == Page.Files && !s.desktop?.inbox.isNullOrEmpty()) {
                            Badge(Modifier.align(Alignment.TopEnd),containerColor = colors.primary) { Text(s.desktop.inbox.size.toString()) }
                        }
                    }
                    Text(if (page == Page.Home) "Desktop" else page.name,style = type.labelMedium,color = fg)
                }
            }
        }
    }
}

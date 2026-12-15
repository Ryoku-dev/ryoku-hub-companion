package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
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
    val kit = s.kit
    val desktop = s.desktop
    val bots = kit.tab == KitTab.Bots
    val enabled = if (bots) desktop?.bots == true else desktop?.downloads == true
    val bot = kit.bot
    val design = form
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (bot != null && enabled) {
            Conversation(kit,bot,a)
            return@Column
        }
        Header("Kit") {
            if (desktop != null) Text(desktop.name,style = type.labelLarge, color = colors.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 130.dp),maxLines = 1,overflow = TextOverflow.Ellipsis)
            Glyph(icons.CollectionsBookmark,"Binder") { a.open(Page.Binder) }
            Glyph(icons.Refresh,"Refresh") { if (enabled) a.kit(KitEvent.Refresh) else a.refresh() }
        }
        Sections(KitTab.entries.map { it.name },kit.tab.ordinal) { a.kit(KitEvent.Switch(KitTab.entries[it])) }
        if (desktop == null) {
            ConnectionHint(s,a)
            return@Column
        }
        AnimatedContent(kit.tab,Modifier.weight(1f),transitionSpec = {
            val sign = if (targetState > initialState) 1 else -1
            (fadeIn(tween(design.duration)) + slideInHorizontally(tween(design.duration,easing = design.curve)) {
                sign * it / 14
            }) togetherWith fadeOut(tween(design.press))
        }) { tab ->
            when (tab) {
                KitTab.Bots -> if (desktop.bots) Fleet(kit,a) else KitAccess(tab)
                KitTab.Downloads -> if (desktop.downloads) DownloadQueue(kit,a) else KitAccess(tab)
            }
        }
    }
}

@Composable
private fun KitAccess(tab: KitTab) {
    val bots = tab == KitTab.Bots
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (bots) Portraits() else DownloadArt()
        Text(if (bots) "Meet your Ryoni bots" else "Download on your computer",
            style = type.headlineSmall,textAlign = TextAlign.Center)
        Text(if (bots) "See who’s working and continue a conversation with your bots."
            else "Share a link from your browser, then follow its progress here.",
            style = type.bodyLarge,color = colors.onSurfaceVariant,textAlign = TextAlign.Center)
        Panel { Item(icons.Lock,"On your computer","Super + K → Phone → Tools → ${if (bots) "Basic bot chat" else tab.name}") }
    }
}

@Composable
internal fun KitError(error: String, a: Actions) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(error,Modifier.weight(1f),color = colors.onSurfaceVariant,style = type.bodyMedium)
        TextButton({ a.kit(KitEvent.Refresh) },shape = form.action) { Text("Refresh") }
    }
}

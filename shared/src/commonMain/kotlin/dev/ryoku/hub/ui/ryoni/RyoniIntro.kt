package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.ryoku.hub.art.Res
import dev.ryoku.hub.art.ryoni_garden
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun RyoniIntro(title:String,detail:String="",actions:@Composable ColumnScope.()->Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
        val artWidth=(maxHeight*.62f).coerceAtMost(380.dp)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if (artWidth>=140.dp) Image(painterResource(Res.drawable.ryoni_garden),null,
                Modifier.widthIn(max=artWidth).fillMaxWidth().aspectRatio(2f))
            Text(title,Modifier.semantics { heading() },style=type.headlineSmall,textAlign=TextAlign.Center)
            if (detail.isNotBlank()) Text(detail,style=type.bodyLarge,textAlign=TextAlign.Center,
                color=colors.onSurfaceVariant)
            actions()
        }
    }
}

@Composable
internal fun RyoniAccess(s:HubState,a:Actions) {
    val peer=s.selected
    val pc=s.desktop
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal=16.dp,vertical=8.dp)) { WorkspaceSwitch(Page.Ryoni,a::open) }
        when {
            pc!=null -> RyoniIntro(trf("Allow Ryoni on %s",pc.name),
                tr("In Super + K, open Phone → Access → Tools. Select this phone and turn on Ryoni workspace.")) {
                Action(tr("Check access"),icons.Refresh,onClick=a::refresh)
            }
            peer==null -> RyoniIntro(tr("Bring Ryoni with you"),
                tr("Continue your project chats and answer requests from your phone. Open Super + K → Phone on your computer to pair.")) {
                Action(tr("Pair a computer"),icons.QrCodeScanner) { a.open(Page.Pair) }
                TextButton({ a.open(Page.Network) },shape=form.action) { Text(tr("Connect over Tailscale")) }
            }
            else -> RyoniIntro(peer.name,s.offlineReason ?: tr("Connecting to Ryoni…")) {
                if (s.offlineReason==null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Action(tr("Try again"),icons.Refresh,onClick=a::refresh)
                TextButton({ a.open(Page.Network) },shape=form.action) { Text(tr("Connect over Tailscale")) }
                TextButton({ a.open(Page.Pair) },shape=form.action) { Text(tr("Pair another computer")) }
            }
        }
    }
}

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

@Composable
internal fun RemoteTools(desktop: Desktop?, a: Actions) {
    @Composable fun Tool(pad: Boolean, modifier: Modifier) {
        val interaction = remember { MutableInteractionSource() }
        val down by interaction.collectIsPressedAsState()
        val design = form
        val material = design.style == Design.Material
        val corner by animateDpAsState(if (down) design.pressed.dp else if (material) 26.dp else design.tile.dp,
            if (material) spring(.6f,800f) else tween(design.press,easing = design.curve))
        val shape = design.shape(corner.value.toInt())
        val accent = if (pad) colors.onPrimaryContainer else colors.onSurface
        val enabled = !pad || desktop?.input == true
        Column(modifier.clip(shape).background(if (pad) colors.primaryContainer else colors.surfaceContainer)
            .then(if (material) Modifier else Modifier.border(1.dp,colors.outlineVariant,shape))
            .clickable(interaction, LocalIndication.current, role = Role.Button) {
                a.open(if (pad) Page.Trackpad else Page.Mirror)
            }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val entrance = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                entrance.animateTo(1f,if (material) spring(.75f,240f) else tween(design.duration,easing = design.curve))
            }
            Box(Modifier.fillMaxWidth().height(78.dp)) {
                if (pad) {
                    Canvas(Modifier.size(99.dp,62.dp).align(Alignment.Center)) {
                        val frame = design.shape(8).createOutline(size,layoutDirection,this)
                        drawOutline(frame,accent.copy(.6f),style = Stroke(1.5.dp.toPx()))
                        for (i in 1..8) for (j in 1..4)
                            drawCircle(accent.copy(.42f),1.1.dp.toPx(),Offset(i * size.width/9,j * size.height/6))
                        drawLine(accent.copy(.5f),Offset(0f,size.height*.81f),Offset(size.width,size.height*.81f),1.dp.toPx())
                    }
                    Icon(icons.NearMe,null,Modifier.align(Alignment.Center).size(31.dp).graphicsLayer {
                        rotationZ = -87f
                        translationX = (entrance.value * 41 - 18).dp.toPx()
                        translationY = ((1 - entrance.value) * 16).dp.toPx()
                    },tint = accent)
                } else {
                    Icon(icons.DesktopWindows,null,Modifier.align(Alignment.Center).size(68.dp),tint = accent.copy(.65f))
                    Icon(icons.Smartphone,null,Modifier.align(Alignment.Center).offset(26.dp,9.dp)
                        .graphicsLayer { translationX = (1f-entrance.value)*(-26).dp.toPx() }
                        .background(colors.surfaceContainer,design.panel).size(34.dp),tint = accent)
                }
            }
            Text(if (pad) tr("Trackpad") else tr("Mirror screen"),style = type.titleMedium,color = accent)
            Text(if (pad) (if (enabled) tr("Mouse & keyboard") else tr("Set up access")) else tr("Both directions"),
                style = type.bodySmall,color = accent)
        }
    }
    if (LocalDensity.current.fontScale > 1.3f) {
        Tool(true,Modifier.fillMaxWidth())
        Tool(false,Modifier.fillMaxWidth())
    } else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tool(true,Modifier.weight(1f).fillMaxHeight())
        Tool(false,Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun Steps(vararg steps: Pair<String,String>) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp),modifier = Modifier.padding(vertical = 12.dp)) {
        steps.forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(36.dp).background(colors.primaryContainer,form.action),contentAlignment = Alignment.Center) {
                    Text((i+1).toString(),style = type.titleMedium,color = colors.onPrimaryContainer)
                }
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(step.first,style = type.titleMedium)
                    Text(step.second,style = type.bodyMedium,color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun Network(s: HubState, a: Actions) {
    val d = s.desktop
    var tail by remember { mutableStateOf(true) }
    ScrollPage {
        Header(tr("Connection"),a::back)
        Sections(listOf(tr("Local network"),"Tailscale"),if (tail) 1 else 0) { tail = it == 1 }
        val name = s.selected?.name ?: tr("your computer")
        if (s.selected != null) Panel {
            Item(if (d != null) icons.Link else icons.LinkOff,name,when {
                s.switching -> tr("Checking the connection…")
                d == null -> tr("Offline")
                else -> trf("Connected via %s",d.route)
            })
        }
        AnimatedContent(tail, transitionSpec = {
            (fadeIn() + slideInHorizontally { if (targetState) it/12 else -it/12 }) togetherWith fadeOut(tween(120))
        }) { vpn ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (vpn) {
                    Text(tr("Away from home"),style = type.headlineSmall)
                    Steps(tr("Join the same tailnet") to tr("Open Tailscale on your phone and computer. Sign in to the same network and turn both connections on."),
                        tr("Choose Tailscale on Ryoku") to tr("In Super + K → Phone, choose Pair phone. Select the Tailscale address and show the code."),
                        tr("Scan once") to tr("Scan the QR on this phone within two minutes. If you’ve already paired, try the connection below instead."))
                    Action(tr("Open or install Tailscale"),Icons.AutoMirrored.Outlined.OpenInNew,filled = false,onClick = a::openTailscale)
                } else {
                    Text(tr("On the same network"),style = type.headlineSmall)
                    Steps(tr("Join the same router") to tr("Use Wi-Fi on this phone. Your computer can use Wi-Fi or Ethernet."),
                        tr("Get a code") to tr("Open Super + K → Phone on your computer. Start sharing, choose Local network and show the QR code."))
                }
                val here = d != null && (d.route == "Tailscale") == vpn
                if (s.selected != null && !here && (!vpn || d?.tailscale != false)) {
                    Action(if (vpn) tr("Connect via Tailscale") else tr("Connect via LAN"),icons.Link,
                        enabled = !s.switching && s.progress == null) { a.tryNetwork(vpn) }
                }
                if (vpn && d?.tailscale == false) Text(tr("Ryoku hasn’t reported a Tailscale address yet. Check Tailscale on the computer."),
                    color = colors.onSurfaceVariant,style = type.bodyMedium)
                Action(tr("Pair a computer"),icons.QrCodeScanner,filled = s.selected == null) { a.open(Page.Pair) }
                Text(tr("Hub uses the last working address and tries the other paired routes if it disconnects."),
                    style = type.bodySmall,color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun Mirror(s: HubState, a: Actions) {
    var desktop by remember(s.selected) {
        mutableStateOf(s.desktop?.let { !it.sharing.phone && (it.screen || !it.mirror) } ?: true)
    }
    ScrollPage {
        Header(tr("Mirror screen"),a::back)
        Sections(listOf(tr("Desktop to phone"),tr("Phone to desktop")),if (desktop) 0 else 1) { desktop = it == 0 }
        if (desktop) {
            ShareDesktop(s,a)
            return@ScrollPage
        }
        val d = s.desktop
        if (d == null) {
            ConnectionHint(s,a)
            return@ScrollPage
        }
        MirrorDestination(d)
        if (d.mirror) a.PhoneMirror(d)
        else {
            Panel {
                Item(icons.DesktopAccessDisabled,tr("Allow phone mirroring"),
                    trf("On %s, open Super + K → Phone → Mirror screen. Turn on Mirror phone for this device.",d.name))
            }
            Action(tr("Check access"),icons.Refresh,onClick = a::refresh)
        }
    }
}

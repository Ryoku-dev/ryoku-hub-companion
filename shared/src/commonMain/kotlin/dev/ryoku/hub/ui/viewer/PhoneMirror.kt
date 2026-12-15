package dev.ryoku.hub.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class PhoneMirrorState(val wire: String = "") {
    Looking, Starting, Error, Started("started"), Ready("ready"), Available("available"),
    Pairing("pairing"), Unauthorized("unauthorized"), Offline("offline"), Unseen("unseen"),
    LanRequired("lan-required"), Tools("tools"), Ambiguous("ambiguous");

    val canStart get() = this == Ready || this == Available
}

@Composable
internal fun MirrorDestination(d: Desktop) {
    val slide = remember { Animatable(0f) }
    val style = form
    LaunchedEffect(Unit) { slide.animateTo(1f,tween(style.duration,easing = style.curve)) }
    Column(Modifier.fillMaxWidth().background(colors.primaryContainer,style.shape(style.dialog))
        .padding(horizontal = 12.dp,vertical = 20.dp),horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            @Composable fun Station(phone: Boolean) {
                Column(Modifier.weight(1f),horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Destination(!phone,d.wallpaper)
                    Text(if (phone) "This phone" else d.name,style = type.titleMedium, color = colors.onPrimaryContainer,
                        maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
            }
            Station(true)
            Icon(Icons.AutoMirrored.Outlined.ArrowForward,null,Modifier.graphicsLayer {
                translationX = (slide.value - 1f) * 18.dp.toPx()
            },tint = colors.onPrimaryContainer)
            Station(false)
        }
        Text("Hub connected · ${d.route}",style = type.bodyMedium,color = colors.onPrimaryContainer)
    }
}

@Composable
fun SharePhone(name: String, singleApp: Boolean, checking: Boolean, pending: Boolean, live: Boolean,
               error: String?, compact: Boolean, advanced: Boolean, more: () -> Unit, stop: () -> Unit, share: () -> Unit) {
    val title = when {
        live -> "Sharing with $name"
        pending -> "Opening the viewer on $name…"
        checking -> "Preparing to share…"
        error != null -> "Screen sharing stopped"
        compact -> "$name is asking to see your screen"
        else -> "Show your screen on $name"
    }
    val detail = when {
        live -> "View only · Lock this phone or close the desktop window to stop."
        pending || checking -> ""
        error != null -> error
        singleApp -> "Choose one app or your entire screen. Audio stays on this phone."
        else -> "Your entire screen will be visible. Audio stays on this phone."
    }
    Panel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Item(if (live) icons.CastConnected else icons.Cast,title,detail) {
            if (pending || checking) CircularProgressIndicator(Modifier.size(22.dp),strokeWidth = 2.dp)
        }
    }
    if (pending || live) {
        Action("Stop sharing",icons.StopScreenShare,onClick = stop)
    } else {
        Action(if (error == null) "Begin sharing" else "Try again",icons.ScreenShare,enabled = !checking,onClick = share)
        if (!compact && !checking) Panel {
            Item(icons.Mouse,"Control from your computer","Optional · Use scrcpy with USB or wireless debugging",more) {
                Icon(if (advanced) icons.ExpandLess else icons.ExpandMore, if (advanced) "Hide controls" else "Set up control")
            }
        }
    }
}

@Composable
fun PhoneMirrorControls(state: PhoneMirrorState, error: String?, wireless: Boolean, actions: Actions,
                        refresh: () -> Unit, start: () -> Unit) {
    val canSetUp = wireless && state in listOf(PhoneMirrorState.Available,PhoneMirrorState.Offline,
        PhoneMirrorState.Unseen,PhoneMirrorState.Unauthorized,PhoneMirrorState.Error)
    val (title,detail) = when (state) {
        PhoneMirrorState.Looking -> "Finding this phone…" to "Checking Android’s connection to your computer."
        PhoneMirrorState.Starting -> "Opening mirror…" to "Watch for an Android approval prompt."
        PhoneMirrorState.Started -> "Mirror launched" to "Close the scrcpy window on your desktop to stop."
        PhoneMirrorState.Ready -> "Ready to mirror" to "Your computer can display and control this phone."
        PhoneMirrorState.Available -> "Wireless debugging detected" to "Connect to this phone and open its screen on your desktop."
        PhoneMirrorState.Pairing -> "Android is ready to pair" to
            "In Super + K → Phone → Mirror screen, choose Pair with code. Enter the code Android shows on this phone."
        PhoneMirrorState.Unauthorized -> "Waiting for Android" to
            "Check the debugging prompt on this phone. Approve only if you recognize the computer."
        PhoneMirrorState.Offline -> "Android connection offline" to "Unlock this phone and retry the connection in Super + K → Phone → Mirror screen."
        PhoneMirrorState.Unseen -> if (wireless) "Wireless discovery can’t see this phone" to
            "If wireless debugging is on, enter its current IP address and port in Super + K → Phone → Mirror screen → Manual setup."
            else "Use a USB cable" to "On Android 10, connect by USB and select this phone in Super + K → Phone → Mirror screen."
        PhoneMirrorState.LanRequired -> "Switch to your local network" to
            "Wireless mirroring needs the same local network. You can also select a USB device in Super + K → Phone → Mirror screen."
        PhoneMirrorState.Tools -> "Install mirroring tools" to "Your computer needs adb and scrcpy to mirror this phone."
        PhoneMirrorState.Ambiguous -> "More than one match" to "Choose the correct device in Super + K → Phone → Mirror screen."
        PhoneMirrorState.Error -> "Mirror unavailable" to (error ?: "Check the connection and try again.")
    }
    val busy = state == PhoneMirrorState.Looking || state == PhoneMirrorState.Starting
    Panel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Item(when {
            state.canStart || state == PhoneMirrorState.Started -> icons.CastConnected
            state == PhoneMirrorState.Pairing -> icons.Pin
            else -> icons.PhoneAndroid
        },title,detail) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp),strokeWidth = 2.dp)
            else Glyph(icons.Refresh,"Check mirroring",refresh)
        }
    }
    if (state.canStart) {
        Action(if (state == PhoneMirrorState.Ready) "Start mirroring" else "Connect and mirror",icons.Cast,onClick = start)
    } else if (state == PhoneMirrorState.LanRequired) {
        Action("Connect via LAN",icons.Wifi) { actions.tryNetwork(false) }
    }
    if (canSetUp) {
        var help by remember { mutableStateOf(false) }
        Panel {
            Item(icons.Link,"Pair Android for mirroring",action = { help = !help }) {
                Icon(if (help) icons.ExpandLess else icons.ExpandMore,null)
            }
            if (help) Text("Hub is already paired. Android needs separate permission for control. Under Wireless debugging, choose Pair device with pairing code. On your computer, open Super + K → Phone → Mirror screen → Pair with code.",
                Modifier.padding(start = 16.dp,end = 16.dp,bottom = 16.dp),style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
    }
    if (canSetUp || (!wireless && state == PhoneMirrorState.Unseen))
        Action("Developer options",icons.DeveloperMode,filled = false,onClick = actions::wirelessSettings)
}

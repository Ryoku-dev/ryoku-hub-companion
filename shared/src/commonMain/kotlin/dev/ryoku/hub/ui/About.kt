package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

@Composable
internal fun About(s: HubState,a: Actions) {
    val release = s.release
    val style = form
    val entry = remember { Animatable(0f) }
    var replay by remember { mutableIntStateOf(0) }
    var motion by remember { mutableStateOf<MotionDurationScale?>(null) }
    LaunchedEffect(replay) {
        motion = coroutineContext[MotionDurationScale]
        entry.snapTo(0f)
        entry.animateTo(1f,if (style.style == Design.Material) spring(.6f,182f) else tween(style.duration,easing = style.curve))
    }
    ScrollPage {
        Header(tr("About"),a::back)
        Box(Modifier.fillMaxWidth().clip(style.shape(style.dialog)).background(Ink)
            .clickable(role = Role.Button,onClickLabel = tr("Replay animation")) { replay++ }) {
            Cover(Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Ink.copy(.18f),Ink.copy(.9f)))))
            Column(Modifier.fillMaxWidth().padding(24.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(76.dp).graphicsLayer {
                    scaleX = .5f + entry.value * .5f
                    scaleY = scaleX
                    rotationZ = (1f - entry.value) * -22f
                }.background(Ink.copy(.84f),style.shape(if (style.style == Design.Material) 24 else style.tile)),
                    contentAlignment = Alignment.Center) { Mark(46) }
                Spacer(Modifier.height(22.dp))
                Text("Ryoku Hub",style = type.headlineLarge,color = Ivory)
                Text(trf("%s · Build %s · %s",release.version,release.code,channelLabel(release.channel)),
                    style = type.bodyMedium,color = Ivory)
            }
        }
        Section(tr("Android updates"))
        Sections(listOf(tr("Desktop"),"GitHub"),if (release.github) 1 else 0) { a.updateSource(it == 1) }
        Panel {
            val connected = s.desktop
            val source = if (release.github) "GitHub" else s.selected?.name
            val title = when {
                release.loading && release.offer == null -> tr("Checking GitHub…")
                release.loading -> tr("Verifying update…")
                release.verifiedVersion != null -> trf("Version %s is ready",release.verifiedVersion)
                release.error != null -> if (release.offer == null) tr("Couldn’t check for updates") else tr("Couldn’t verify update")
                release.checked -> tr("You’re up to date")
                release.offer != null -> release.offer
                release.github -> tr("Android previews")
                source == null -> tr("Pair a computer to get updates")
                connected == null -> trf("Waiting for %s",source)
                !connected.updates -> trf("Get updates from %s",source)
                else -> tr("No APK selected")
            }
            val detail = when {
                release.error != null -> release.error
                release.verifiedVersion != null -> tr("Signing key verified. Android will ask before installing.")
                release.checked && release.github -> tr("You have the latest Android preview.")
                release.checked -> trf("The APK on %s is the same version or older.",source)
                release.offer != null -> trf("%s on %s. Hub checks the app ID, signing key and version.",fileSize(release.bytes),source)
                release.github -> tr("Check Ryoku-dev/ryoku-hub-companion for a newer APK. Hub only contacts GitHub when you ask.")
                source == null -> tr("Hub checks the paired desktop for new builds.")
                connected == null -> tr("Reconnect to check for a new version.")
                else -> tr("In Super + K → Phone → Tools, enable App updates and select a Ryoku Hub APK. Hub checks automatically while connected.")
            }
            Item(if (release.checked) icons.CheckCircle else icons.SystemUpdate,title,detail)
            if (release.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Box(Modifier.padding(start = 16.dp,end = 16.dp,bottom = 16.dp)) {
                when {
                    release.verifiedVersion != null -> Action(tr("Install update"),icons.GetApp,onClick = a::installUpdate)
                    release.offer != null -> Action(tr("Download and verify"),icons.Download,onClick = a::checkUpdate)
                    source == null -> Action(tr("Pair computer"),icons.QrCode,onClick = { a.open(Page.Pair) })
                    else -> Action(tr("Check for updates"),icons.Refresh,filled = false,onClick = a::checkUpdate)
                }
            }
        }
        Section(tr("This phone"))
        Panel {
            Item(icons.Palette,s.look.name,if (s.follow) tr("Following desktop appearance") else tr("Phone appearance"),
                { a.open(Page.Appearance) })
            if (motion?.scaleFactor == 0f) Item(icons.Animation,tr("Animations are off"),
                tr("Check Remove animations in Accessibility and Animator duration scale in Developer options."),
                a::animationSettings)
            else Item(icons.Animation,tr("Replay motion"),tr("Tap the artwork to replay."),{ replay++ })
            Item(icons.Lock,tr("Local connection"),tr("Hub pairs directly over LAN or Tailscale. Revoke a phone in Ryoku Settings → Phone."))
        }
        Section(tr("Built with"))
        Text(tr("Ryoku · Compose Multiplatform · Material 3 · ZXing · Shizuku API\nScreen mirroring on Ryoku uses scrcpy."),
            style = type.bodyMedium,color = colors.onSurfaceVariant)
    }
}

private fun channelLabel(channel: String) = when (channel) {
    "preview" -> tr("Preview")
    "stable" -> tr("Stable")
    else -> channel.replaceFirstChar { it.uppercase() }
}

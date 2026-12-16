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
        Header("About",a::back)
        Box(Modifier.fillMaxWidth().clip(style.shape(style.dialog)).background(Ink)
            .clickable(role = Role.Button,onClickLabel = "Replay animation") { replay++ }) {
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
                Text("${release.version} · Build ${release.code} · ${release.channel.replaceFirstChar { it.uppercase() }}",
                    style = type.bodyMedium,color = Ivory)
            }
        }
        Section("Android updates")
        Sections(listOf("Desktop","GitHub"),if (release.github) 1 else 0) { a.updateSource(it == 1) }
        Panel {
            val connected = s.desktop
            val source = if (release.github) "GitHub" else s.selected?.name
            val title = when {
                release.loading && release.offer == null -> "Checking GitHub…"
                release.loading -> "Verifying update…"
                release.verifiedVersion != null -> "Version ${release.verifiedVersion} is ready"
                release.error != null -> if (release.offer == null) "Couldn’t check for updates" else "Couldn’t verify update"
                release.checked -> "You’re up to date"
                release.offer != null -> release.offer
                release.github -> "Android previews"
                source == null -> "Pair a computer to get updates"
                connected == null -> "Waiting for $source"
                !connected.updates -> "Get updates from $source"
                else -> "No APK selected"
            }
            val detail = when {
                release.error != null -> release.error
                release.verifiedVersion != null -> "Signing key verified. Android will ask before installing."
                release.checked && release.github -> "You have the latest Android preview."
                release.checked -> "The APK on $source is the same version or older."
                release.offer != null -> "${fileSize(release.bytes)} on $source. Hub checks the app ID, signing key and version."
                release.github -> "Check Ryoku-dev/ryoku-hub-companion for a newer APK. Hub only contacts GitHub when you ask."
                source == null -> "Hub checks the paired desktop for new builds."
                connected == null -> "Reconnect to check for a new version."
                else -> "In Super + K → Phone → Tools, enable App updates and select a Ryoku Hub APK. Hub checks automatically while connected."
            }
            Item(if (release.checked) icons.CheckCircle else icons.SystemUpdate,title,detail)
            if (release.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Box(Modifier.padding(start = 16.dp,end = 16.dp,bottom = 16.dp)) {
                when {
                    release.verifiedVersion != null -> Action("Install update",icons.GetApp,onClick = a::installUpdate)
                    release.offer != null -> Action("Download and verify",icons.Download,onClick = a::checkUpdate)
                    source == null -> Action("Pair computer",icons.QrCode,onClick = { a.open(Page.Pair) })
                    else -> Action("Check for updates",icons.Refresh,filled = false,onClick = a::checkUpdate)
                }
            }
        }
        Section("This phone")
        Panel {
            Item(icons.Palette,s.look.name,if (s.follow) "Following desktop appearance" else "Phone appearance",
                { a.open(Page.Appearance) })
            if (motion?.scaleFactor == 0f) Item(icons.Animation,"Animations are off",
                "Check Remove animations in Accessibility and Animator duration scale in Developer options.",
                a::animationSettings)
            else Item(icons.Animation,"Replay motion","Tap the artwork to replay.",{ replay++ })
            Item(icons.Lock,"Local connection","Hub pairs directly over LAN or Tailscale. Revoke a phone in Ryoku Settings → Phone.")
        }
        Section("Built with")
        Text("Ryoku · Compose Multiplatform · Material 3 · ZXing · Shizuku API\nScreen mirroring on Ryoku uses scrcpy.",
            style = type.bodyMedium,color = colors.onSurfaceVariant)
    }
}

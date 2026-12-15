package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
internal fun ConnectionHint(s: HubState, a: Actions) {
    if (s.selected == null) {
        Section("Getting started")
        Panel {
            Item(icons.QrCodeScanner, "Connect your desktop", "Pair over the local network or Tailscale.", { a.open(Page.Pair) })
            Item(icons.Palette, "Appearance",s.look.name, { a.open(Page.Appearance) })
        }
    } else {
        Panel {
            Item(icons.Wifi, "Check your connection",s.offlineReason ?: "Looking for your computer…")
        }
        Action("Connect with Tailscale", icons.Hub, filled = false) { a.open(Page.Network) }
        if (s.offlineReason != null) {
            Action("Try again", icons.Refresh) { a.refresh() }
            Action("Scan a new code",icons.QrCodeScanner,filled = false) { a.open(Page.Pair) }
        }
    }
}

@Composable
internal fun Player(d: Desktop, cover: ImageBitmap?, a: Actions, full: Boolean = false) {
    val big = LocalDensity.current.fontScale > 1.25f
    val material = form.style == Design.Material
    val controls = @Composable {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (big || full) IconButton({ a.control("previous") }) { Icon(icons.SkipPrevious,"Previous") }
            val radius by animateDpAsState(if (d.playing) 14.dp else 27.dp,spring(.6f,800f))
            FilledIconButton({ a.control("playPause") },Modifier.size(50.dp),
                shape = if (material) androidx.compose.foundation.shape.RoundedCornerShape(radius) else form.action) {
                Crossfade(d.playing,animationSpec = tween(form.press)) { playing ->
                    Icon(if (playing) icons.Pause else icons.PlayArrow,if (playing) "Pause" else "Play")
                }
            }
            IconButton({ a.control("next") }) { Icon(icons.SkipNext,"Next") }
        }
    }
    val shape = if (material) form.shape(25) else form.panel
    Box(Modifier.fillMaxWidth().clip(shape).background(colors.surface)
        .then(if (material) Modifier else Modifier.border(1.dp,colors.outlineVariant,shape))) {
        if (cover != null) Image(cover,null,Modifier.matchParentSize().blur(40.dp).alpha(.17f),contentScale = ContentScale.Crop)
        Column(Modifier.padding(10.dp),horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(form.panel).clickable(onClickLabel = "Open RyoTunes") {
                    a.open(Page.DesktopMusic)
                },verticalAlignment = Alignment.CenterVertically) {
                    Album(Modifier.size(64.dp),cover)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(d.track.ifBlank { "Nothing playing" }, style = type.titleMedium, maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Text(d.artist.ifBlank { "Desktop audio" },style = type.bodyMedium,color = colors.onSurfaceVariant,
                            maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!big) controls()
            }
            if (big) controls()
        }
    }
}

@Composable
internal fun Remote(s: HubState, a: Actions) {
    var locking by remember { mutableStateOf(false) }
    ScrollPage {
        val d = s.desktop
        Header("Control") {
            if (d != null) FilledTonalButton({ a.open(Page.Desk) }, shape = form.action) {
                Icon(icons.Dock,null,Modifier.size(19.dp))
                Text("Desk mode",Modifier.padding(start = 8.dp))
            }
        }
        RemoteTools(d,a)
        Panel {
            Item(icons.GraphicEq,"Desktop music",d?.let { "Library and player on ${it.name}" } ?: "Control RyoTunes on your computer",
                { a.open(Page.DesktopMusic) })
        }
        if (d == null) ConnectionHint(s,a)
        else if (!d.controls) Panel { Item(icons.Lock, "Controls paused", "Unlock the computer and enable controls in Super + K → Phone.") }
        else {
            if (d.wallpaper != null) Box(Modifier.fillMaxWidth().aspectRatio(1.89f).clip(form.panel)) {
                Image(d.wallpaper,"Desktop wallpaper",Modifier.matchParentSize(),contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    .45f to Color.Transparent,1f to Ink.copy(.86f))))
                Row(Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name,Modifier.weight(1f),color = Ivory,style = type.titleLarge,maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    TextButton({ a.control("nextWallpaper") },shape = form.action,
                        colors = ButtonDefaults.textButtonColors(containerColor = Ink.copy(.7f),contentColor = Ivory)) {
                        Icon(icons.Wallpaper,null,Modifier.size(18.dp))
                        Text("Next wallpaper", Modifier.padding(start = 7.dp))
                    }
                }
            }
            Section("Sound")
            Volume(d,a)
            if (d.hasPlayer) Player(d,s.cover,a,full = true)
            else Panel {
                if (d.canLaunchTunes) Item(icons.MusicNote,"Open RyoTunes","On ${d.name}",{ a.control("openTunes") })
                else Item(icons.Headphones,"No music playing","Start playback on ${d.name} to control it here.")
            }
            Section("Computer")
            Panel {
                if (d.wallpaper == null) Item(icons.Wallpaper,"Next wallpaper",action = { a.control("nextWallpaper") })
                Item(icons.Lock,"Lock computer",action = { locking = true })
            }
            if (locking) Confirm("Lock ${d.name}?", "Sharing pauses until you unlock it on the computer.", "Lock",
                { locking = false }) { a.control("lock") }
        }
    }
}

@Composable
internal fun Settings(s: HubState, a: Actions) {
    var removing by remember { mutableStateOf<Computer?>(null) }
    ScrollPage {
        Header("Settings",a::back)
        Panel {
            Item(icons.Info,"About Ryoku Hub",
                if (s.release.offer != null) "Android build available" else "Version ${s.release.version} · Updates",
                { a.open(Page.About) })
            Item(icons.Hub,"LAN and Tailscale",s.desktop?.let { "Using ${it.route}" } ?: "Connect away from home",
                { a.open(Page.Network) })
        }
        Section("Computers")
        Panel {
            for (peer in s.computers) {
                val active = peer == s.selected
                Item(if (active) icons.CheckCircle else icons.Computer,peer.name,
                    if (active) s.desktop?.let { "Connected via ${it.route}" } ?: "Selected" else "Tap to switch",{ a.select(peer.id) }) {
                    IconButton({ removing = peer }) { Icon(icons.LinkOff,"Forget ${peer.name}") }
                }
            }
            Item(icons.Add, "Pair a computer", action = { a.open(Page.Pair) })
        }
        Section("Preferences")
        Panel {
            Item(icons.Palette,"Appearance",s.look.name + if (s.follow) " · Follow desktop" else "",{ a.open(Page.Appearance) })
        }
        if (s.selected != null) {
            Connections(s,a)
            Text("On your computer, press Super + K and open Phone to choose what to share.",
                style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        removing?.let { peer ->
            Confirm("Forget ${peer.name}?", "You’ll need to pair again. Pending files may be lost. If offline, also remove this phone on the computer.", "Forget",
                { removing = null }) { a.forget(peer.id) }
        }
    }
}

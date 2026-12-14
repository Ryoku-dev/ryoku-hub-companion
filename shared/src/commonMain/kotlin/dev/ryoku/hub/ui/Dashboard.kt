package dev.ryoku.hub.ui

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
        if (s.offlineReason != null) {
            Action("Try again", icons.Refresh) { a.refresh() }
            Action("Scan a new code",icons.QrCodeScanner,filled = false) { a.open(Page.Pair) }
        }
    }
}

@Composable
internal fun Player(d: Desktop,a: Actions) {
    Panel {
        Row(Modifier.padding(start = 18.dp,top = 16.dp,end = 18.dp),verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(colors.primaryContainer,form.panel),contentAlignment = Alignment.Center) {
                Icon(icons.MusicNote,null,tint = colors.primary)
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text(d.track.ifBlank { "Nothing playing" }, style = type.titleMedium, maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text(d.artist.ifBlank { "Desktop audio" },style = type.bodyMedium,color = colors.onSurfaceVariant,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(26.dp,Alignment.CenterHorizontally)) {
            IconButton({ a.control("previous") }) { Icon(icons.SkipPrevious,"Previous") }
            FilledIconButton({ a.control("playPause") },shape = form.action) {
                Icon(if (d.playing) icons.Pause else icons.PlayArrow,if (d.playing) "Pause" else "Play")
            }
            IconButton({ a.control("next") }) { Icon(icons.SkipNext,"Next") }
        }
    }
}

@Composable
internal fun Remote(s: HubState, a: Actions) {
    var locking by remember { mutableStateOf(false) }
    ScrollPage {
        Header("Remote")
        val d = s.desktop
        if (d == null) ConnectionHint(s,a)
        else if (!d.controls) Panel { Item(icons.Lock, "Controls paused", "Unlock the computer and enable controls in Ryoku Settings → Phone.") }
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
            if (d.hasPlayer) Player(d,a)
            else Panel {
                if (d.canLaunchTunes) Item(icons.MusicNote,"Open Ryotunes","On ${d.name}",{ a.control("openTunes") })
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
        Header("Settings")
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
            if (s.selected != null) Toggle(icons.ContentPaste,"Sync clipboard","Sync new text while Hub is open or when you return within two minutes. Use only with a trusted PC.",s.syncing,a::sync)
        }
        if (s.selected != null) {
            Text("Manage file, clipboard and remote permissions on your computer in Ryoku Settings → Phone.",
                style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        removing?.let { peer ->
            Confirm("Forget ${peer.name}?", "You’ll need to pair again. Pending files may be lost. If offline, also remove this phone on the computer.", "Forget",
                { removing = null }) { a.forget(peer.id) }
        }
    }
}

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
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
        Section(tr("Getting started"))
        Panel {
            Item(icons.QrCodeScanner, tr("Connect your desktop"), tr("Pair over the local network or Tailscale."), { a.open(Page.Pair) })
            Item(icons.Palette, tr("Appearance"),s.look.name, { a.open(Page.Appearance) })
        }
    } else {
        Panel {
            Item(icons.Wifi, tr("Check your connection"),s.offlineReason ?: tr("Looking for your computer…"))
            if (s.owed > 0) Item(icons.Schedule,
                if (s.owed == 1) tr("1 thing waits to be sent") else trf("%d things wait to be sent",s.owed),
                action = { a.open(Page.Ryoni) })
        }
        // A computer that is only off needs no new code, so the code leads only when this phone was removed.
        if (s.removed) Action(tr("Scan a new code"),icons.QrCodeScanner) { a.open(Page.Pair) }
        else if (s.offlineReason != null) Action(tr("Try again"), icons.Refresh) { a.refresh() }
        Action(tr("Connect with Tailscale"), icons.Hub, filled = false) { a.open(Page.Network) }
        if (!s.removed && s.offlineReason != null) Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
            TextButton({ a.open(Page.Pair) },Modifier.heightIn(min = 48.dp),shape = form.action) { Text(tr("Scan a new code")) }
        }
    }
}

@Composable
internal fun Player(d: Desktop, cover: ImageBitmap?, a: Actions, full: Boolean = false) {
    val big = LocalDensity.current.fontScale > 1.25f
    val material = form.style == Design.Material
    val controls = @Composable {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (big || full) IconButton({ a.control("previous") }) { Icon(icons.SkipPrevious,tr("Previous")) }
            val radius by animateDpAsState(if (d.playing) 14.dp else 27.dp,spring(.6f,800f))
            FilledIconButton({ a.control("playPause") },Modifier.size(50.dp),
                shape = if (material) androidx.compose.foundation.shape.RoundedCornerShape(radius) else form.action) {
                Crossfade(d.playing,animationSpec = tween(form.press)) { playing ->
                    Icon(if (playing) icons.Pause else icons.PlayArrow,if (playing) tr("Pause") else tr("Play"))
                }
            }
            IconButton({ a.control("next") }) { Icon(icons.SkipNext,tr("Next")) }
        }
    }
    val shape = if (material) form.shape(25) else form.panel
    Box(Modifier.fillMaxWidth().clip(shape).background(colors.surface)
        .then(if (material) Modifier else Modifier.border(1.dp,colors.outlineVariant,shape))) {
        if (cover != null) Image(cover,null,Modifier.matchParentSize().blur(40.dp).alpha(.17f),contentScale = ContentScale.Crop)
        Column(Modifier.padding(10.dp),horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(form.panel).clickable(onClickLabel = tr("Open RyoTunes")) {
                    a.controlDesktop()
                },verticalAlignment = Alignment.CenterVertically) {
                    Album(Modifier.size(64.dp),cover)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(d.track.ifBlank { tr("Nothing playing") }, style = type.titleMedium, maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Text(d.artist.ifBlank { tr("Desktop audio") },style = type.bodyMedium,color = colors.onSurfaceVariant,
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
        Header(tr("Control")) {
            if (d != null) FilledTonalButton({ a.open(Page.Desk) }, shape = form.action) {
                Icon(icons.Dock,null,Modifier.size(19.dp))
                Text(tr("Desk mode"),Modifier.padding(start = 8.dp))
            }
        }
        RemoteTools(d,a)
        if (d == null) ConnectionHint(s,a)
        else if (!d.controls) Panel { val (title,why) = controlsPaused(d); Item(icons.Lock,title,why) }
        else {
            if (d.wallpaper != null) Box(Modifier.fillMaxWidth().aspectRatio(1.89f).clip(form.panel)) {
                Image(d.wallpaper,tr("Desktop wallpaper"),Modifier.matchParentSize(),contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    .45f to Color.Transparent,1f to Ink.copy(.86f))))
                Row(Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name,Modifier.weight(1f),color = Ivory,style = type.titleLarge,maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    TextButton({ a.control("nextWallpaper") },shape = form.action,
                        colors = ButtonDefaults.textButtonColors(containerColor = Ink.copy(.7f),contentColor = Ivory)) {
                        Icon(icons.Wallpaper,null,Modifier.size(18.dp))
                        Text(tr("Next wallpaper"), Modifier.padding(start = 7.dp))
                    }
                }
            }
            if (d.locked) Text(tr("Computer locked · Limited controls"))
            Section(tr("Sound"))
            Volume(d,a)
            if (d.hasPlayer) Player(d,s.cover,a,full = true)
            else Panel {
                if (d.canLaunchTunes) Item(icons.MusicNote,tr("Open RyoTunes"),trf("On %s",d.name),{ a.control("openTunes") })
                else Item(icons.Headphones,tr("No music playing"),trf("Start playback on %s to control it here.",d.name))
            }
            Section(tr("Computer"))
            Panel {
                if (d.wallpaper == null) Item(icons.Wallpaper,tr("Next wallpaper"),action = { a.control("nextWallpaper") })
                if (!d.locked) Item(icons.Lock,tr("Lock computer"),action = { locking = true })
            }
            if (locking && !d.locked) Confirm(trf("Lock %s?",d.name), tr("Only controls allowed while locked will stay available."), tr("Lock"),
                { locking = false }) { a.control("lock") }
        }
    }
}

@Composable
internal fun Settings(s: HubState, a: Actions) {
    var removing by remember { mutableStateOf<Computer?>(null) }
    ScrollPage {
        Header(tr("Settings"),a::back)
        Panel {
            Item(icons.Info,tr("About Ryoku Hub"),
                if (s.release.offer != null) tr("Android build available") else trf("Version %s · Updates",s.release.version),
                { a.open(Page.About) })
            Item(icons.Hub,tr("LAN and Tailscale"),s.desktop?.let { trf("Using %s",it.route) } ?: tr("Connect away from home"),
                { a.open(Page.Network) })
        }
        Section(tr("Computers"))
        Panel {
            for (peer in s.computers) {
                val active = peer == s.selected
                Item(if (active) icons.CheckCircle else icons.Computer,peer.name,
                    if (active) s.desktop?.let { trf("Connected via %s",it.route) } ?: tr("Selected") else tr("Tap to switch"),{ a.select(peer.id) }) {
                    IconButton({ removing = peer }) { Icon(icons.LinkOff,trf("Forget %s",peer.name)) }
                }
            }
            Item(icons.Add, tr("Pair a computer"), action = { a.open(Page.Pair) })
        }
        Section(tr("Preferences"))
        Panel {
            Item(icons.Palette,tr("Appearance"),s.look.name + if (s.follow) tr(" · Follow desktop") else "",{ a.open(Page.Appearance) })
        }
        if (s.selected != null) {
            Connections(s,a)
            Text(tr("On your computer, press Super + K and open Phone to choose what to share."),
                style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        removing?.let { peer ->
            Confirm(trf("Forget %s?",peer.name), tr("You’ll need to pair again. Everything still waiting to be sent, drafts and saved copies on this phone are deleted. If offline, also remove this phone on the computer."), tr("Forget"),
                { removing = null }) { a.forget(peer.id) }
        }
    }
}

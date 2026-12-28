package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.ryoku.hub.Pc

@Composable
internal fun Home(s: HubState, a: Actions) {
    val d = s.desktop
    val scroll = rememberScrollState()
    LaunchedEffect(s.capture?.id, d?.sharing) {
        if (s.capture != null || d?.sharing == ScreenPhase.Ready || d?.sharing == ScreenPhase.Invited) scroll.scrollTo(0)
    }
    val clock = WindowInsets.statusBars
    // The page scrolls under the clock, so a band closes over it as soon as something could show through.
    // Ink, because this page keeps light status bar icons in both themes.
    Column(Modifier.fillMaxSize().drawWithContent {
        drawContent()
        drawRect(Ink, size = Size(size.width, clock.getTop(this).toFloat()),
            alpha = (scroll.value / 8.dp.toPx()).coerceIn(0f, 1f))
    }.verticalScroll(scroll)) {
        DesktopScene(s,a,scroll)
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            KeptShares(s,a)
            if (d == null) ConnectionHint(s,a)
            else {
                if (d.sharing.phone) a.PhoneMirror(d,compact = true)
                if (d.sharing == ScreenPhase.Ready) {
                    Action(tr("View desktop"), icons.CastConnected) { a.open(Page.Viewer) }
                }
                if (d.files) {
                    s.capture?.let { CameraOffer(it, s.progress == null, a) }
                    if (d.inbox.isNotEmpty()) Panel {
                        Item(icons.Download, if (d.inbox.size == 1) tr("1 file waiting") else trf("%d files waiting",d.inbox.size),
                            d.inbox.first().name, { a.open(Page.Files) })
                    }
                }
                if (d.clipboard) ClipBar(s,a)
                BinderLink { a.open(Page.Binder) }
                if (d.controls && d.track.isNotBlank()) Player(d,s.cover,a)
                d.vitals?.let { key(s.selected) { Meters(it) } }
                if (d.controls) Volume(d,a)
                if (d.files && !s.connected) StayConnected(a)
                if (!d.files && !d.clipboard && !d.controls && !d.binder && d.vitals == null) {
                    Panel { Item(icons.Lock, tr("Sharing paused"), trf("Unlock your computer and check permissions in %s.",Pc.access)) }
                }
            }
        }
    }
}

@Composable
private fun DesktopScene(s: HubState, a: Actions, scroll: ScrollState) {
    val d = s.desktop
    val image = d?.wallpaper
    var expand by remember(s.selected) { mutableStateOf(false) }
    var choose by remember(s.selected) { mutableStateOf(false) }
    val design = form
    val opening = remember { Animatable(0f) }
    LaunchedEffect(Unit) { opening.animateTo(1f,tween(design.duration + 130, easing = design.curve)) }
    BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds().background(Ink)) {
        val largeText = LocalDensity.current.fontScale > 1.18f || maxWidth < 354.dp
        val gap = (maxWidth * if (largeText) .17f else .33f).coerceIn(42.dp, 176.dp)
        val spaceForBattery = maxWidth >= 460.dp
        val inline = !largeText && maxWidth >= 385.dp && (d?.name?.length ?: 0) <= 8
        val shade = Shadow(Ink.copy(.82f), Offset(0f, 2f), 8f)
        Crossfade(image, Modifier.matchParentSize().graphicsLayer {
            translationY = scroll.value * .36f
            scaleX = 1f + .055f * (1f - opening.value)
            scaleY = scaleX
        }, animationSpec = tween(form.duration)) { poster ->
            if (poster == null) Cover(Modifier.fillMaxSize())
            else Image(poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Ink.copy(.78f), .26f to Ink.copy(.44f), .39f to if (inline) Color.Transparent else Ink.copy(.2f),
            (if (inline) .76f else .56f) to Ink.copy(.7f),
            1f to if (s.night) colors.background else Ink.copy(.9f))))
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            WorkspaceHeader(Page.Home,a::open,overWallpaper = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (d != null && d.battery >= 0 && !largeText && spaceForBattery) {
                        Icon(icons.BatteryStd, tr("Computer battery"), Modifier.size(17.dp),
                            tint = if (d.battery <= 15) Sun else Ivory)
                        Text("${d.battery}%", color = Ivory, style = type.labelLarge.copy(shadow = shade))
                    }
                    if (image != null && !largeText) IconButton({ expand = true },
                        Modifier.size(48.dp).background(Ink.copy(.55f), form.action)) {
                        Icon(icons.OpenInFull, tr("View wallpaper"), tint = Ivory, modifier = Modifier.size(21.dp))
                    }
                    IconButton({ a.open(Page.Settings) },Modifier.size(48.dp).background(Ink.copy(.55f),form.action)) {
                        BadgedBox(badge = { if (s.release.offer != null) Badge(containerColor = colors.primary) }) {
                            Icon(icons.Settings, tr("Settings"), tint = Ivory, modifier = Modifier.size(23.dp))
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 22.dp)) {
                Spacer(Modifier.height(gap))
                Row(Modifier.graphicsLayer {
                    translationY = (1f - opening.value) * 14.dp.toPx()
                    alpha = opening.value
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f).heightIn(min = 56.dp).clip(form.panel)
                        .clickable(role = Role.Button, onClickLabel = tr("Choose computer")) {
                            if (s.selected == null) a.open(Page.Pair) else choose = true
                        }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d?.name ?: s.selected?.name ?: tr("Add computer"),
                                Modifier.weight(1f, fill = false).semantics { heading() },
                                style = (if (inline) type.displayMedium else type.headlineLarge).copy(shadow = shade), color = Ivory, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Icon(icons.ExpandMore, null, Modifier.padding(start = 5.dp).size(22.dp), tint = Ivory)
                        }
                        Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            val light by animateColorAsState(if (d != null) Jade else Sun,tween(form.duration))
                            val shape = if (s.look == Design.Lithic) form.shape(3) else CircleShape
                            Box(Modifier.size(14.dp).background(light.copy(.28f),shape).padding(3.dp).background(light,shape))
                            Spacer(Modifier.width(8.dp))
                            Text(when {
                                d != null -> trf("Connected · %s",d.route) +
                                    if (largeText && d.battery >= 0) trf(" · Battery %d%%",d.battery) else ""
                                s.selected == null -> tr("Ready to pair")
                                s.offlineReason != null -> tr("Offline")
                                else -> tr("Connecting…")
                            }, color = Ivory, style = type.bodyMedium.copy(shadow = shade))
                        }
                    }
                    if (inline && d?.files == true) {
                        Box(Modifier.width(161.dp)) {
                            Action(tr("Send files"), icons.UploadFile, enabled = s.progress == null, onClick = a::pickFiles)
                        }
                    }
                }
                if (!inline && d?.files == true) {
                    Spacer(Modifier.height(16.dp))
                    Action(tr("Send files"), icons.UploadFile, enabled = s.progress == null, onClick = a::pickFiles)
                }
            }
        }
    }
    if (choose) Dialog({ choose = false }) {
        Panel {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("Computers"), Modifier.padding(horizontal = 16.dp, vertical = 16.dp).semantics { heading() },
                    style = type.titleLarge)
                for (peer in s.computers) Item(if (peer == s.selected) icons.CheckCircle else icons.Computer,
                    peer.name, if (peer == s.selected) tr("Selected") else "", {
                        choose = false
                        if (peer != s.selected) a.select(peer.id)
                    }) {}
                HorizontalDivider(color = colors.outlineVariant)
                Item(icons.Add, tr("Pair a computer"), action = { choose = false; a.open(Page.Pair) })
                Item(icons.Hub, tr("LAN and Tailscale"), action = { choose = false; a.open(Page.Network) })
                Item(icons.Settings, tr("Connection settings"), action = { choose = false; a.open(Page.Settings) })
            }
        }
    }
    if (expand && image != null) Dialog({ expand = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Ink)) {
            Image(image, null, Modifier.fillMaxSize().blur(42.dp).alpha(.30f), contentScale = ContentScale.Crop)
        }
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(d.name,Modifier.weight(1f),style = type.titleLarge,color = Ivory)
                IconButton({ expand = false }) { Icon(icons.Close,tr("Close"),tint = Ivory) }
            }
            Crossfade(image,Modifier.weight(1f).fillMaxWidth(),animationSpec = tween(form.duration)) {
                Image(it, tr("Current desktop wallpaper"),Modifier.fillMaxSize(),contentScale = ContentScale.Fit)
            }
            if (d.controls) Box(Modifier.padding(horizontal = 24.dp)) {
                Action(tr("Next wallpaper"),icons.Wallpaper) { a.control("nextWallpaper") }
            }
        }
    }
}

@Composable
internal fun Volume(d: Desktop, a: Actions) {
    var level by remember { mutableStateOf<Float?>(null) }
    val value = level ?: d.volume.toFloat()
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),verticalAlignment = Alignment.CenterVertically) {
        IconButton({ a.control("mute") },Modifier.background(colors.surface,form.action)) {
            Icon(if (d.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                if (d.muted) tr("Unmute desktop") else tr("Mute desktop"),tint = colors.primary)
        }
        Slider(value, { level = it },Modifier.weight(1f).padding(horizontal = 15.dp),
            valueRange = 0f..100f, onValueChangeFinished = {
                a.control("volume", (level ?: value).toInt())
                level = null
            })
        Text(if (d.muted) tr("Muted") else "${value.toInt()}%",style = type.titleMedium)
    }
}

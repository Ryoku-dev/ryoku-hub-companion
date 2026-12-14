package dev.ryoku.hub.ui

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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun Home(s: HubState, a: Actions) {
    val d = s.desktop
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        DesktopScene(s,a)
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (d == null) {
                ConnectionHint(s,a)
                return@Column
            }
            d.vitals?.let { Meters(it) }
            if (d.inbox.isNotEmpty()) Panel {
                Item(icons.Download, if (d.inbox.size == 1) "1 file waiting" else "${d.inbox.size} files waiting",
                    d.inbox.first().name, { a.open(Page.Files) })
            }
            if (d.files) SendButton(a)
            if (d.clipboard) ClipBar(s,a)
            if (d.controls) {
                if (d.track.isNotBlank()) Player(d,a)
                Volume(d,a)
            }
            if (!d.files && !d.clipboard && !d.controls && d.vitals == null)
                Panel { Item(icons.Lock, "Sharing paused", "Unlock your computer and check permissions in Ryoku Settings.") }
        }
    }
}

@Composable
private fun DesktopScene(s: HubState, a: Actions) {
    val d = s.desktop
    val image = d?.wallpaper
    var expand by remember(s.selected) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth().background(Ink)) {
        val height = (maxWidth * .79f).coerceIn(268.dp,380.dp)
        Box(Modifier.fillMaxWidth().height(height).clipToBounds()) {
            Crossfade(image, Modifier.matchParentSize(), animationSpec = tween(form.duration)) { poster ->
                when {
                    poster != null -> Image(poster,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
                    s.selected == null -> Cover(Modifier.fillMaxSize())
                    else -> IdleWallpaper()
                }
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Ink.copy(.72f), .26f to Ink.copy(.34f), .44f to Color.Transparent,
                .81f to Ink.copy(.72f), .91f to Ink.copy(.91f), 1f to colors.background)))
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 21.dp,vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Mark(28)
                Spacer(Modifier.width(9.dp))
                Text("Ryoku Hub", style = type.titleLarge.copy(shadow = Shadow(Ink.copy(.75f),Offset(1f,1f),9f)), color = Ivory)
                Spacer(Modifier.weight(1f))
                if (image != null) IconButton({ expand = true },
                    Modifier.background(Ink.copy(.55f), form.action)) {
                    Icon(icons.OpenInFull,"View wallpaper",tint = Ivory,modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                IconButton({ a.open(Page.Pair) }, Modifier.background(Ink.copy(.55f), form.action)) {
                    Icon(icons.Add, "Add computer",tint = Ivory)
                }
            }
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 23.dp).padding(bottom = 31.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clip(form.panel).clickable {
                    a.open(if (s.selected == null) Page.Pair else Page.Settings)
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d?.name ?: s.selected?.name ?: "Add computer",
                            Modifier.weight(1f,fill = false), style = type.displayMedium.copy(fontSize = 40.sp,lineHeight = 47.sp),
                            color = Ivory, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(icons.ExpandMore,null, Modifier.padding(start = 5.dp).size(24.dp),tint = Ivory)
                    }
                    Row(Modifier.padding(top = 4.dp),verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).background(if (d != null) Jade else Sun, CircleShape))
                        Spacer(Modifier.width(9.dp))
                        Text(when {
                            d != null -> "Connected  /  ${d.route}"
                            s.selected == null -> "Ready to pair"
                            s.offlineReason != null -> "Offline"
                            else -> "Connecting…"
                        },color = Ivory, style = type.bodyMedium)
                    }
                }
                if (d != null && d.battery >= 0) Battery(d.battery)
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
                IconButton({ expand = false }) { Icon(icons.Close,"Close",tint = Ivory) }
            }
            Crossfade(image,Modifier.weight(1f).fillMaxWidth(),animationSpec = tween(form.duration)) {
                Image(it, "Current desktop wallpaper",Modifier.fillMaxSize(),contentScale = ContentScale.Fit)
            }
            if (d.controls) Box(Modifier.padding(horizontal = 24.dp)) {
                Action("Next wallpaper",icons.Wallpaper) { a.control("nextWallpaper") }
            }
        }
    }
}

@Composable
private fun IdleWallpaper() {
    val color = colors.primary
    Canvas(Modifier.fillMaxSize()) {
        val origin = Offset(size.width * .78f, size.height * .55f)
        drawRect(Brush.radialGradient(listOf(color.copy(.44f), Ink),origin, size.width * .9f))
        repeat(15) {
            drawCircle(color.copy(.27f), (it + 2) * size.width / 27f, origin,
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
    }
}

@Composable
private fun Battery(percent: Int) {
    Box(Modifier.size(57.dp),contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx(),cap = StrokeCap.Round)
            drawCircle(Ivory.copy(.24f),style = stroke)
            drawArc(if (percent <= 15) Sun else Ivory, -90f, 3.6f * percent, false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icons.BatteryStd,"Battery",Modifier.size(15.dp),tint = Ivory)
            Text("$percent%",style = type.labelMedium,color = Ivory)
        }
    }
}

@Composable
private fun SendButton(a: Actions) {
    Row(Modifier.fillMaxWidth().clip(form.action).background(colors.primary).clickable { a.pickFiles() }
        .padding(horizontal = 21.dp,vertical = 18.dp),verticalAlignment = Alignment.CenterVertically) {
        Icon(icons.FolderOpen,null,Modifier.size(26.dp),tint = colors.onPrimary)
        Text("Send files",Modifier.weight(1f).padding(start = 12.dp), style = type.titleMedium,color = colors.onPrimary)
        Icon(Icons.AutoMirrored.Outlined.ArrowForward,null,tint = colors.onPrimary)
    }
}

@Composable
private fun ClipBar(s: HubState, a: Actions) {
    var confirming by remember(s.selected) { mutableStateOf(false) }
    if (confirming) Confirm("Sync clipboard with ${s.desktop?.name}?",
        "New text can move both ways while Hub is open or when you return within two minutes.",
        "Turn on", { confirming = false }) { a.sync(true) }
    Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Clipboard",Modifier.weight(1f),style = type.titleLarge)
            Row(Modifier.clip(form.action).clickable { if (s.syncing) a.sync(false) else confirming = true }
                .padding(horizontal = 8.dp,vertical = 9.dp),verticalAlignment = Alignment.CenterVertically) {
                val tint = if (s.syncing) colors.primary else colors.onSurfaceVariant
                Icon(if (s.syncing) icons.Sync else icons.SyncDisabled,null,Modifier.size(17.dp),tint = tint)
                Text(if (s.syncing) "Sync on" else "Sync off", Modifier.padding(start = 5.dp),color = tint,style = type.labelMedium)
            }
        }
        Row(Modifier.fillMaxWidth().clip(form.panel).background(colors.surface),verticalAlignment = Alignment.CenterVertically) {
            for (send in listOf(true,false)) {
                if (!send) VerticalDivider(Modifier.height(32.dp),color = colors.outlineVariant)
                Row(Modifier.weight(1f).clickable { a.clipboard(send) }.padding(vertical = 19.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.Center) {
                    Icon(if (send) icons.Computer else icons.PhoneAndroid,null,Modifier.size(22.dp),tint = colors.primary)
                    Spacer(Modifier.width(9.dp))
                    Text(if (send) "To desktop" else "To phone",style = type.labelLarge)
                }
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
                if (d.muted) "Unmute desktop" else "Mute desktop",tint = colors.primary)
        }
        Slider(value, { level = it },Modifier.weight(1f).padding(horizontal = 15.dp),
            valueRange = 0f..100f, onValueChangeFinished = {
                a.control("volume", (level ?: value).toInt())
                level = null
            })
        Text(if (d.muted) "Muted" else "${value.toInt()}%",style = type.titleMedium)
    }
}

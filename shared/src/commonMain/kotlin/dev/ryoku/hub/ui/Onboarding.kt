package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import dev.ryoku.hub.Pc

@Composable
internal fun Welcome(a: Actions) {
    val enter = remember { Animatable(0f) }
    val design = form
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(design.duration, easing = design.curve)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink)) {
        val height = maxHeight
        val compact = height < 760.dp || maxWidth < 380.dp
        val inset = if (compact) 22.dp else 28.dp
        val titleSize = ((maxWidth - inset * 2).value / 8.1f).coerceIn(30f, 46f)
        val header = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 82.dp
        val cover = minOf(height * .56f, height - if (compact) 382.dp else 430.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .heightIn(min = height).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(cover.coerceIn(256.dp, 600.dp))) {
                Devices(Modifier.fillMaxSize(), header = header)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Ink.copy(.5f), .24f to Color.Transparent,
                    .76f to Color.Transparent, 1f to Ink)))
                Row(Modifier.statusBarsPadding().padding(horizontal = inset, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Mark(29)
                    Text("Ryoku Hub", Modifier.weight(1f).padding(start = 10.dp),
                        style = type.titleLarge.copy(fontWeight = FontWeight.Bold), color = Ivory)
                    IconButton({ a.open(Page.Appearance) }, Modifier.size(48.dp).background(Ink.copy(.6f), form.action)) {
                        Icon(icons.Palette, tr("Appearance"), tint = Ivory)
                    }
                }
            }
            Column(Modifier.padding(horizontal = inset).graphicsLayer {
                translationY = 16.dp.toPx() * (1 - enter.value)
                alpha = enter.value
            }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(buildAnnotatedString {
                    append(tr("Copy here.\nPaste on Ryoku"))
                    withStyle(SpanStyle(color = Sun)) { append(".") }
                }, Modifier.semantics { heading() }, color = Ivory,
                    style = type.displayMedium.copy(fontSize = titleSize.sp, lineHeight = (titleSize + 4).sp))
                Text(buildAnnotatedString {
                    append(tr("On your computer, press Super + K and open "))
                    withStyle(SpanStyle(color = Ivory, fontWeight = FontWeight.Medium)) { append(tr("Phone")) }
                    append(".")
                }, style = type.bodyLarge, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(22.dp))
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(horizontal = inset).padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Action(tr("Pair a computer"), icons.QrCodeScanner) { a.open(Page.Pair) }
                TextButton({ a.open(Page.Network) }) { Text(tr("Connect over Tailscale"), color = Ivory) }
                TextButton({ a.open(Page.RyoTunes) }) {
                    Icon(icons.Headphones,null,Modifier.size(19.dp))
                    Text(tr("Open RyoTunes on this phone"),Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
internal fun Appearance(s: HubState, a: Actions) {
    ScrollPage {
        Header(tr("Appearance"), a::back)
        Text(tr("Choose your style"), style = type.headlineLarge)
        Text(tr("Pick a look or match your computer."),style = type.bodyLarge, color = colors.onSurfaceVariant)
        Design.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (design in pair) {
                    val f = design.form
                    val checked = s.look == design
                    val outline = if (checked) colors.primary else colors.outlineVariant
                    Column(Modifier.weight(1f).clip(f.panel).background(colors.surface)
                        .border(if (checked) 2.dp else 1.dp, outline, f.panel)
                        .semantics { selected = checked }.clickable(role = Role.RadioButton) { a.appearance(design,s.night,false) }.padding(14.dp)) {
                        Column(Modifier.fillMaxWidth().height(94.dp).background(colors.surfaceVariant, f.panel)
                            .padding(11.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(19.dp).background(colors.primary,f.action))
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.fillMaxWidth(.65f).height(6.dp).background(colors.onSurface,f.action))
                            }
                            Box(Modifier.fillMaxWidth(.8f).height(4.dp).background(colors.outline,f.panel))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, if (design == Design.Adwaita) Alignment.CenterHorizontally else Alignment.Start)) {
                                Box(Modifier.fillMaxWidth(if (design == Design.Fluent) .65f else .52f)
                                    .height(21.dp).background(colors.primary,f.action))
                                Box(Modifier.width(22.dp).height(21.dp).border(1.dp,colors.outline,f.action))
                            }
                        }
                        Row(Modifier.padding(top = 13.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(design.name, Modifier.weight(1f), style = type.titleMedium)
                            Icon(if (checked) icons.CheckCircle else icons.RadioButtonUnchecked, null,Modifier.size(20.dp), tint = outline)
                        }
                    }
                }
            }
        }
        Panel {
            Toggle(icons.Sync,tr("Follow desktop"),tr("Match its style, colours and light or dark mode."),s.follow) {
                a.appearance(s.design,s.dark,it)
            }
            if (s.synced == null) Toggle(icons.DarkMode,tr("Dark mode"),"",s.dark) {
                a.appearance(s.design,it,s.follow)
            }
        }
        if (s.onboarding) Action(tr("Done"), icons.Check, onClick = a::back)
    }
}

@Composable
internal fun Pairing(s: HubState, a: Actions) {
    var manual by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    ScrollPage {
        Header(if (s.onboarding) tr("Pair your computer") else tr("Add computer"), a::back)
        PairIllustration()
        if (s.pairing) {
            Text(tr("Connecting…"), style = type.headlineSmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Text(Pc.path(Pc.startSharing,Pc.showCode), Modifier.semantics { heading() }, style = type.titleLarge)
            Text(tr("Only pair with a computer you trust. Sharing, remote control and Ryoni approvals start on. Manage them in Phone → Access."),
                style = type.bodyMedium, color = colors.onSurfaceVariant)
            val options = s.phoneOptions
            Panel {
                Toggle(icons.ContentPaste,tr("Sync clipboard"),tr("Share new text while Hub is open."),options.clipboard) {
                    a.phoneOptions(options.copy(clipboard = it))
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                Toggle(icons.Devices,tr("Stay connected"),tr("Get files and Ryoni alerts in the background."),options.alerts) {
                    a.phoneOptions(options.copy(alerts = it))
                }
            }
            if (s.computers.isNotEmpty()) Text(tr("Saved computers keep their settings."),
                style = type.bodyMedium,color = colors.onSurfaceVariant)
            Action(tr("Scan QR code"),icons.QrCodeScanner) { a.scan() }
            Action(tr("Open a QR image"),icons.Image,filled = false) { a.chooseCode() }
            Panel { Item(icons.Hub,tr("Use Tailscale"),tr("Pair across different networks."),{ a.open(Page.Network) }) }
            if (manual) {
                OutlinedTextField(link,{ link = it.take(1024) },Modifier.fillMaxWidth(),
                    label = { Text(tr("Pairing link")) },singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Action(tr("Connect"),icons.Link,filled = false,enabled = link.isNotBlank()) {
                    a.pair(link); link = ""
                }
            } else TextButton({ manual = true }, Modifier.align(Alignment.CenterHorizontally)) { Text(tr("Use a pairing link")) }
            if (s.onboarding) TextButton({ a.open(Page.Home) }, Modifier.align(Alignment.CenterHorizontally)) {
                Text(tr("Set up later"), color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun Scanner(a: Actions, camera: @Composable (Modifier) -> Unit) {
    ScrollPage {
        Header(tr("Pair computer"), a::back)
        Text(tr("Scan the code"), style = type.headlineLarge)
        Text(tr("Fit the QR code from the Phone tab inside the frame."),
            style = type.bodyLarge, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(form.shape(form.dialog)).background(Ink)) {
            camera(Modifier.matchParentSize())
            val accent = colors.primary
            Canvas(Modifier.matchParentSize().padding(19.dp)) {
                val length = 28.dp.toPx()
                val width = 4.dp.toPx()
                for (x in listOf(0f, size.width)) for (y in listOf(0f, size.height)) {
                    val corner = androidx.compose.ui.geometry.Offset(x,y)
                    drawLine(accent,corner,corner.copy(x = if (x == 0f) length else x-length),width,StrokeCap.Round)
                    drawLine(accent,corner,corner.copy(y = if (y == 0f) length else y-length),width,StrokeCap.Round)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Action(tr("Open a QR image"),icons.Image,filled = false) {
            a.back()
            a.chooseCode()
        }
    }
}

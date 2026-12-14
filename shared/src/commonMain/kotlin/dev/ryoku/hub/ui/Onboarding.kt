package dev.ryoku.hub.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*

@Composable
internal fun Welcome(a: Actions) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(750, easing = EaseOutCubic)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink)) {
        val height = maxHeight
        val compact = height < 760.dp || maxWidth < 380.dp
        val spacing = if (compact) 16.dp else 24.dp
        val inset = if (compact) 22.dp else 28.dp
        val size = ((maxWidth - inset * 2).value / 6.8f).coerceIn(34f, if (compact) 40f else 46f)
        val cover = minOf(height * .59f, height - if (compact) 348.dp else 380.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = height).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(cover.coerceIn(228.dp,600.dp))) {
                Cover(Modifier.fillMaxSize().clipToBounds().graphicsLayer {
                    scaleX = 1.06f - .06f * reveal.value; scaleY = scaleX
                })
                Box(Modifier.fillMaxWidth().height(148.dp).background(Brush.verticalGradient(
                    0f to Ink.copy(.16f), .55f to Ink.copy(if (compact) .46f else .18f), 1f to Color.Transparent)))
                Row(Modifier.statusBarsPadding().padding(inset,18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Mark(29)
                    Text("Ryoku Hub", Modifier.weight(1f).padding(start = 10.dp), style = type.titleLarge.copy(fontWeight = FontWeight.Bold), color = Ivory)
                    IconButton({ a.open(Page.Appearance) }, Modifier.background(Ink.copy(.6f),form.action)) {
                        Icon(icons.Palette, "Appearance", tint = Ivory)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = inset).padding(bottom = spacing).graphicsLayer {
                translationY = 22.dp.toPx() * (1 - reveal.value); alpha = .4f + .6f * reveal.value
            }) {
                Text(buildAnnotatedString {
                    append("Pair your\ndesktop")
                    withStyle(SpanStyle(color = Sun)) { append(".") }
                }, style = type.displayMedium.copy(fontSize = size.sp, lineHeight = (size + 3).sp), color = Ivory)
                Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
                Text("Open Ryoku Settings → Phone on your computer. Choose Pair phone on LAN or Tailscale.",
                    style = if (compact) type.bodyLarge.copy(fontSize = 15.sp,lineHeight = 22.sp) else type.bodyLarge,
                    color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(horizontal = inset).padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Action("Scan desktop code", icons.QrCodeScanner, onClick = a::scan)
                TextButton({ a.open(Page.Pair) }) { Text("More pairing options", color = Ivory) }
            }
        }
    }
}

@Composable
internal fun Appearance(s: HubState, a: Actions) {
    ScrollPage {
        Header("Appearance", a::back)
        Text("Choose your style", style = type.headlineLarge)
        Text("Pick a look or match your computer.",style = type.bodyLarge, color = colors.onSurfaceVariant)
        Design.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (design in pair) {
                    val f = design.form
                    val checked = s.look == design
                    val outline = if (checked) colors.primary else colors.outlineVariant
                    Column(Modifier.weight(1f).clip(f.panel).background(colors.surface)
                        .border(if (checked) 2.dp else 1.dp, outline, f.panel)
                        .clickable { a.appearance(design,s.night,false) }.padding(14.dp)) {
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
            Toggle(icons.Sync,"Follow desktop","Match its style, colours and light or dark mode.",s.follow) {
                a.appearance(s.design,s.dark,it)
            }
            if (s.synced == null) Toggle(icons.DarkMode,"Dark mode","",s.dark) {
                a.appearance(s.design,it,s.follow)
            }
        }
        if (s.onboarding) Action("Done", icons.Check, onClick = a::back)
    }
}

@Composable
internal fun Pairing(s: HubState, a: Actions) {
    var manual by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    ScrollPage {
        Header(if (s.onboarding) "Connect" else "Add computer", a::back)
        PairIllustration()
        Text("Pair your computer",style = type.headlineLarge)
        Text("Use the same local network or connect both devices to Tailscale.",style = type.bodyLarge,color = colors.onSurfaceVariant)
        Panel {
            Item(icons.Tune, "Open Ryoku Settings", "Choose Connections → Phone.")
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            Item(icons.QrCode, "Enable Ryoku Hub", "Choose LAN or Tailscale, then Pair phone.")
        }
        if (s.pairing) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            Action("Scan QR code",icons.QrCodeScanner) { a.scan() }
            Action("Open a QR image",icons.Image,filled = false) { a.chooseCode() }
            if (manual) {
                OutlinedTextField(link,{ link = it.take(1024) },Modifier.fillMaxWidth(),
                    label = { Text("Pairing link") },singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Action("Connect",icons.Link,filled = false,enabled = link.isNotBlank()) {
                    a.pair(link); link = ""
                }
            } else TextButton({ manual = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("Use a pairing link") }
            if (s.onboarding) TextButton({ a.open(Page.Home) }, Modifier.align(Alignment.CenterHorizontally)) {
                Text("Set up later", color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun Scanner(a: Actions, camera: @Composable (Modifier) -> Unit) {
    ScrollPage {
        Header("Pair computer", a::back)
        Text("Scan the code", style = type.headlineLarge)
        Text("Fit the QR code from Ryoku Settings inside the frame.",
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
        Action("Open a QR image",icons.Image,filled = false) {
            a.back()
            a.chooseCode()
        }
    }
}

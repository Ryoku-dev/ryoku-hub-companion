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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import dev.ryoku.hub.Pc

@Composable
internal fun Viewer(s: HubState,a: Actions) {
    val d = s.desktop
    var attempt by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var live by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var keyboard by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var dimensions by remember { mutableStateOf(IntSize(16,9)) }
    val viewport = remember { mutableStateOf(Viewport()) }
    val focus = remember { FocusRequester() }
    val ime = LocalSoftwareKeyboardController.current
    val enabled = d?.input == true && live
    var trackpad by remember(d?.directTouch) { mutableStateOf(d?.directTouch != true) }
    val mode = if (!enabled) ScreenMode.View else if (trackpad) ScreenMode.Mouse else ScreenMode.Touch
    val ratio = dimensions.width.toFloat()/dimensions.height
    val setKeyboard = {
        if (enabled) {
            controls = true
            keyboard = !keyboard
            if (!keyboard) ime?.hide()
        }
    }
    val toggle = {
        controls = !controls
        if (!controls) keyboard = false
    }
    LaunchedEffect(enabled) { if (!enabled) keyboard = false }
    LaunchedEffect(keyboard) {
        if (keyboard) {
            focus.requestFocus()
            ime?.show()
        }
    }
    if (d == null || !d.screen || failure != null) {
        val message = failure ?: if (d == null) tr("The computer disconnected.") else tr("Unlock your computer and allow desktop sharing to reconnect.")
        LaunchedEffect(message) { failure = message }
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Header(if (live) tr("Session ended") else tr("Couldn’t start sharing"),a::back)
            Panel { Item(icons.Cast,message) }
            if (d?.screen == true) Action(tr("Try again"),icons.Refresh) {
                attempt++
                failure = null
                live = false
                controls = true
                keyboard = false
                viewport.value = Viewport()
            }
            Action(tr("Back to Mirror screen"),filled = false,onClick = a::back)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink).displayCutoutPadding()) {
        val wide = maxWidth > 580.dp && maxWidth > maxHeight
        val portrait = !wide && controls
        val hasPad = portrait && enabled && !keyboard && maxHeight > 464.dp
        LaunchedEffect(wide,live,keyboard,help,controls) {
            if (wide && live && !keyboard && !help && controls) {
                delay(2600)
                controls = false
            }
        }
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(portrait && !keyboard) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp,vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconButton(a::back) { Icon(icons.Close,tr("End session"),tint = Ivory) }
                    Column(Modifier.weight(1f)) {
                        Text(d.name,style = type.titleMedium,color = Ivory,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Text(if (live) "${d.route}   ·   ${dimensions.width} × ${dimensions.height}" else trf("Connecting via %s",d.route),
                            style = type.bodySmall,color = Ivory.copy(.77f))
                    }
                    if (live) Row(Modifier.background(Jade.copy(.14f),form.action).padding(12.dp,7.dp),
                        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).background(Jade,form.action))
                        Text(tr("Live"),style = type.labelLarge,color = Jade)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { area ->
                viewport.value = viewport.value.transform(area,fit(area,ratio),Offset.Zero,Offset.Zero,1f)
            },contentAlignment = Alignment.Center) {
                key(attempt) { a.Video(if (s.sharp) "sharp" else "balanced",
                    Modifier.aspectRatio(ratio).graphicsLayer {
                        scaleX = viewport.value.scale
                        scaleY = viewport.value.scale
                        translationX = viewport.value.offset.x
                        translationY = viewport.value.offset.y
                    },
                    { w,h -> dimensions = IntSize(w,h) }, { live = true }, { failure = it }) }
                if (live) {
                    var tap by remember { mutableStateOf(Offset.Zero) }
                    var pulse by remember { mutableIntStateOf(0) }
                    val glow = remember { Animatable(1f) }
                    LaunchedEffect(pulse) {
                        if (pulse > 0) {
                            glow.snapTo(0f)
                            glow.animateTo(1f,tween(330))
                        }
                    }
                    val color = colors.primary
                    Canvas(Modifier.matchParentSize().screenTouch(mode,ratio,viewport,a::pad,setKeyboard,toggle) {
                        tap = it
                        pulse++
                    }) {
                        val radius = (12 + 24*glow.value).dp.toPx()
                        drawCircle(color.copy(.32f*(1-glow.value)),radius,tap)
                        drawCircle(color.copy(1-glow.value),radius,tap,style = Stroke(2.dp.toPx()))
                    }
                } else WaitingForScreen(d,a::back)
            }
            if (portrait && live && !keyboard) {
                Surface(color = colors.background,shape = form.shape(form.dialog)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ViewerTools(mode,d.directTouch,viewport,{ trackpad = !trackpad },setKeyboard,{ help = true },toggle)
                        if (hasPad) {
                            val space = this@BoxWithConstraints.maxHeight - this@BoxWithConstraints.maxWidth / ratio - 260.dp
                            TouchSurface(Modifier.fillMaxWidth().height(space.coerceIn(126.dp,388.dp)),d.name,a::pad)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ClickButton(false,a)
                                ClickButton(true,a)
                            }
                        }
                        if (!enabled) Text(trf("For control, turn on %s.",Pc.trackpad),
                            style = type.bodyMedium,color = colors.onSurfaceVariant)
                    }
                }
            }
            if (keyboard && enabled) {
                Surface(color = colors.background) {
                    Column(Modifier.padding(horizontal = 12.dp,vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { TypeOnComputer(d.name,s.pad,focus,a::pad) }
                            IconButton(setKeyboard) { Icon(icons.KeyboardHide,tr("Close keyboard")) }
                        }
                    }
                }
            }
        }
        if (live && wide && controls && !keyboard) {
            Surface(Modifier.align(Alignment.BottomCenter).padding(10.dp).widthIn(max = 450.dp),
                color = colors.surface.copy(.95f),shape = form.shape(form.dialog)) {
                Row(Modifier.padding(6.dp),verticalAlignment = Alignment.CenterVertically) {
                    IconButton(a::back) { Icon(icons.Close,tr("End session")) }
                    ViewerTools(mode,d.directTouch,viewport,{ trackpad = !trackpad },setKeyboard,{ help = true },toggle)
                }
            }
        }
        AnimatedVisibility(live && !controls,Modifier.align(Alignment.TopCenter),
            enter = slideInVertically { -it } + fadeIn(),exit = fadeOut()) {
            IconButton({ controls = true },Modifier.size(64.dp,48.dp)) {
                Box(Modifier.size(48.dp,22.dp).background(Ink.copy(.76f),form.action),contentAlignment = Alignment.Center) {
                    Icon(icons.MoreHoriz,tr("Show controls"),tint = Ivory)
                }
            }
        }
        s.pad.error?.let {
            Snackbar(Modifier.align(Alignment.TopCenter).padding(16.dp),
                action = { TextButton({ a.pad(PadEvent.Dismiss) }) { Text(tr("Dismiss")) } }) { Text(it) }
        }
    }
    if (help) GestureGuide { help = false }
}

@Composable
private fun ViewerTools(mode: ScreenMode, direct: Boolean, viewport: MutableState<Viewport>,
                        switch: () -> Unit, keyboard: () -> Unit, help: () -> Unit, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly) {
        if (mode != ScreenMode.View) {
            val touch = mode == ScreenMode.Touch
            FilledTonalButton(switch,shape = form.action,enabled = direct,contentPadding = PaddingValues(horizontal = 12.dp)) {
                Icon(if (touch) icons.TouchApp else icons.Mouse,null,Modifier.size(19.dp))
                Text(if (touch) tr("Touch") else tr("Trackpad"),Modifier.padding(start = 6.dp),style = type.labelLarge)
            }
            IconButton(keyboard) { Icon(icons.Keyboard,tr("Show keyboard")) }
        }
        val zoom = viewport.value.scale
        IconButton({
            viewport.value = if (zoom > 1f) Viewport() else Viewport(2f)
        },Modifier.semantics { contentDescription = if (zoom > 1f) tr("Fit to screen") else tr("Zoom in") }) {
            if (zoom > 1f) Text("${(zoom*100).roundToInt()}%",style = type.labelSmall)
            else Icon(icons.ZoomIn,null)
        }
        IconButton(help) { Icon(icons.Gesture,tr("Gesture guide")) }
        IconButton(toggle) { Icon(icons.Fullscreen,tr("Hide controls")) }
    }
}

@Composable
private fun WaitingForScreen(d: Desktop,back: () -> Unit) {
    val ready = d.sharing == ScreenPhase.Ready || d.sharing == ScreenPhase.Streaming
    Column(Modifier.fillMaxSize().background(Ink).verticalScroll(rememberScrollState()).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
        Spacer(Modifier.weight(1f))
        CircularProgressIndicator(Modifier.size(40.dp))
        Spacer(Modifier.height(24.dp))
        Text(if (ready) tr("Connecting…") else trf("Check %s",d.name),style = type.headlineSmall,color = Ivory)
        Text(if (ready) tr("Starting the video stream") else tr("Choose a display in the sharing window on your computer."),
            style = type.bodyLarge,color = Ivory.copy(.8f),textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        FilledTonalButton(back,shape = form.action) { Text(tr("Cancel")) }
        Spacer(Modifier.weight(1f))
    }
}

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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

enum class ScreenPhase(val phone: Boolean = false) {
    Idle, Choosing, Ready, Streaming, Invited(true), Casting(true);

    companion object {
        fun from(wire: String, screen: Boolean, mirror: Boolean) = entries.firstOrNull {
            it.name.equals(wire,ignoreCase = true) && (if (it.phone) mirror else screen)
        } ?: Idle
    }
}

@Composable
internal fun ColumnScope.ShareDesktop(s: HubState, a: Actions) {
    val d = s.desktop
    val design = form
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f,if (design.style == Design.Material) spring(.7f,210f)
            else tween(design.duration,easing = design.curve))
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 180.dp).clip(design.shape(design.dialog)).background(Ink)) {
        if (d?.wallpaper != null) Image(d.wallpaper,null,Modifier.matchParentSize(),contentScale = ContentScale.Crop)
        else Cover(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Ink.copy(.25f),Ink.copy(.06f),Ink.copy(.95f)))))
        Column(Modifier.padding(20.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Mark(32)
                Spacer(Modifier.weight(1f))
                Icon(icons.DesktopWindows,null,Modifier.size(34.dp),tint = Ivory)
                Icon(icons.Smartphone,null,Modifier.offset(x = (-7).dp,y = 6.dp).graphicsLayer {
                    translationX = (1f-enter.value)*(-18).dp.toPx()
                }.size(23.dp).background(Ink,design.panel),tint = Ivory)
            }
            Spacer(Modifier.height(45.dp))
            Text(s.selected?.name ?: tr("Your desktop"),style = type.headlineLarge,color = Ivory,
                maxLines = 1,overflow = TextOverflow.Ellipsis)
            Text(if (d == null) tr("Not connected") else d.route + "  ·  " + when {
                !d.screen -> tr("Sharing is off")
                !d.input -> tr("View only")
                d.directTouch -> tr("Touch and trackpad")
                else -> tr("Trackpad")
            },style = type.bodyMedium,color = Ivory)
        }
    }
    if (d == null) {
        ConnectionHint(s,a)
        return
    }
    if (!d.screen) {
        Panel {
            Item(icons.DesktopAccessDisabled,tr("Allow desktop sharing"),
                trf("On %s, open Super + K → Phone → Mirror screen → Desktop to phone, then turn on Share desktop.",d.name))
            Item(icons.TouchApp,tr("Want to control it too?"),
                tr("Enable Trackpad & keyboard in the same place. You can leave it off to just watch."))
        }
    } else {
        val phase = d.sharing
        if (phase.phone) {
            Panel { Item(icons.CastConnected,tr("Phone sharing is open"),tr("End the session in Phone to desktop first.")) }
            return
        }
        Action(if (phase == ScreenPhase.Ready) tr("View desktop") else tr("Begin sharing"), icons.CastConnected) { a.open(Page.Viewer) }
        Text(when (phase) {
            ScreenPhase.Ready -> tr("Your display is ready. Leaving Hub ends the session.")
            ScreenPhase.Choosing -> trf("The display picker is open on %s.",d.name)
            else -> trf("The display picker will open on %s. Choose a display there to start.",d.name)
        },style = type.bodyMedium,color = colors.onSurfaceVariant)
        Section(tr("Picture"))
        Sections(listOf(tr("Balanced"),tr("Sharper")),if (s.sharp) 1 else 0) { a.quality(it == 1) }
        AnimatedContent(s.sharp) { sharp ->
            Text(if (sharp) tr("Up to 1080p at 60 fps. Best on fast Wi-Fi.")
                else tr("Up to 720p at 30 fps. Uses less bandwidth."),
                style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        if (!d.input) Panel { Item(icons.Visibility,tr("View only"),tr("For control, enable Trackpad & keyboard in Super + K → Phone → Access → Remote.")) }
    }
    var guide by remember { mutableStateOf(false) }
    Panel { Item(icons.Gesture,tr("Gestures"),tr("Tap, scroll, zoom and type"),{ guide = true }) }
    if (guide) GestureGuide { guide = false }
}

@Composable
internal fun GestureGuide(close: () -> Unit) {
    AlertDialog(onDismissRequest = close,shape = form.shape(form.dialog),title = { Text(tr("On the desktop")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf(tr("Tap to click. Hold to drag. Slide to move the pointer or pan a zoomed view."),
                    tr("Tap to right-click. Slide to scroll. Pinch to zoom."),
                    tr("Tap for the keyboard. Slide to pan when zoomed in."),
                    tr("Tap to hide or show controls.")).forEachIndexed { index, hint ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(38.dp).background(colors.primaryContainer,form.action),contentAlignment = Alignment.Center) {
                            Text((index+1).toString(),style = type.titleMedium,color = colors.onPrimaryContainer)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (index == 0) tr("One finger") else listOf("",tr("Two fingers"),tr("Three fingers"),tr("Four fingers"))[index],
                                style = type.titleMedium)
                            Text(hint,style = type.bodyMedium)
                        }
                    }
                }
                Text(tr("Touch points at what you tap. Trackpad moves the pointer from anywhere. With multiple displays, use Trackpad."),
                    style = type.bodySmall,color = colors.onSurfaceVariant)
            }
        },confirmButton = { TextButton(close) { Text(tr("Got it")) } })
}

package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

@Composable
internal fun Trackpad(s: HubState, a: Actions) {
    val desktop = s.desktop
    val focus = remember { FocusRequester() }
    val ime = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header("Trackpad",a::back) {
            if (desktop?.input == true) Glyph(icons.Keyboard,"Show keyboard") {
                focus.requestFocus()
                ime?.show()
            }
        }
        if (desktop == null) {
            ConnectionHint(s,a)
            return@Column
        }
        if (!desktop.input) {
            Panel { Item(icons.Lock,"Allow trackpad and keyboard",
                "On ${desktop.name}, open Super + K → Phone and turn on Trackpad and keyboard while the computer is unlocked.") }
            return@Column
        }
        s.pad.error?.let { message ->
            Panel {
                Item(icons.ErrorOutline,message) {
                    IconButton({ a.pad(PadEvent.Dismiss) }) { Icon(icons.Close,"Dismiss") }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val tall = maxHeight >= 165.dp
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (tall) TouchSurface(Modifier.fillMaxWidth().weight(1f),desktop.name,a::pad)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClickButton(false,a)
                    ClickButton(true,a)
                }
            }
        }
        key(s.selected?.id) { TypeOnComputer(desktop.name,s.pad,focus,a::pad) }
    }
}

@Composable
internal fun RowScope.ClickButton(right: Boolean, a: Actions) {
    val haptic = LocalHapticFeedback.current
    FilledTonalButton({
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
        a.pad(PadEvent.Click(right))
    },Modifier.weight(1f).heightIn(min=50.dp),shape = form.action,
        contentPadding = PaddingValues(horizontal = 6.dp,vertical = 9.dp)) {
        if (!right) Icon(icons.Mouse,null,Modifier.size(19.dp))
        Text(if (right) "Right click" else "Left click",Modifier.padding(horizontal = 8.dp),style = type.labelLarge)
        if (right) Icon(icons.Mouse,null,Modifier.size(19.dp))
    }
}

@Composable
internal fun TypeOnComputer(name: String, pad: PadState, focus: FocusRequester, send: (PadEvent) -> Unit) {
    var draft by remember { mutableStateOf("") }
    var acknowledged by remember(pad.sent) { mutableStateOf(false) }
    LaunchedEffect(pad.sent) {
        if (pad.sent == 0) return@LaunchedEffect
        draft = ""
        acknowledged = true
        delay(1400)
        acknowledged = false
    }
    val ready = !pad.typing && draft.isNotEmpty()
    fun enterText() { if (ready) send(PadEvent.Type(draft)) }
    OutlinedTextField(draft, { text ->
        if (text.length <= 512 && text.none { it.isISOControl() }) draft = text
    }, Modifier.fillMaxWidth().focusRequester(focus),readOnly = pad.typing,
        singleLine = true, shape = form.panel,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { enterText() }),
        placeholder = { Text(if (acknowledged) "Typed on $name" else "Type on $name",
            overflow = TextOverflow.Ellipsis,maxLines = 1) },
        leadingIcon = { Icon(if (acknowledged) icons.Check else icons.Keyboard,null) },
        trailingIcon = {
            IconButton(::enterText,enabled = ready) {
                if (pad.typing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Outlined.Send,"Send text")
            }
        })
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),verticalAlignment = Alignment.CenterVertically) {
        @Composable fun Key(key: String, label: String, icon: ImageVector? = null) {
            Surface(onClick = { send(PadEvent.Key(key)) }, shape = form.panel,
                color = colors.surfaceContainer,modifier = Modifier.sizeIn(minWidth = 48.dp,minHeight = 48.dp)) {
                Box(Modifier.padding(horizontal = 10.dp),contentAlignment = Alignment.Center) {
                    if (icon == null) Text(label,style=type.labelLarge)
                    else Icon(icon,label,Modifier.size(20.dp))
                }
            }
        }
        Key("Escape","Esc")
        Key("Tab","Tab")
        Key("BackSpace","Backspace",Icons.AutoMirrored.Outlined.Backspace)
        Key("Return","Enter",Icons.AutoMirrored.Outlined.KeyboardReturn)
        Key("Left","Left",Icons.AutoMirrored.Outlined.KeyboardArrowLeft)
        Key("Up","Up",icons.KeyboardArrowUp)
        Key("Down","Down",icons.KeyboardArrowDown)
        Key("Right","Right",Icons.AutoMirrored.Outlined.KeyboardArrowRight)
        Key("Home","Home")
        Key("End","End")
        Key("Delete","Del")
    }
}

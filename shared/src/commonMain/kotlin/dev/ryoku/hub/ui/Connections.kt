package dev.ryoku.hub.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun Connections(s: HubState, a: Actions) {
    val computer = s.selected ?: return
    var consent by remember(computer.id) { mutableStateOf(false) }
    Section("With ${computer.name}")
    Panel {
        Toggle(icons.Devices,"Stay connected",
            if (s.reconnecting) "Reconnecting to ${computer.name}…"
            else "Get file and camera requests when Hub is closed.",s.connected,a::connection)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Toggle(icons.ContentPaste,"Sync clipboard",
            when {
                s.autoCopy == AutoCopy.Active -> "Share new text while both devices are unlocked."
                s.syncing && !s.connected -> "Sync while Hub is open. Turn on Stay connected for Shizuku options."
                else -> "Share new text while Hub is open or on a quick return."
            },s.syncing,a::sync)
    }
    AnimatedVisibility(s.connected && s.syncing) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val enabled = s.autoCopy == AutoCopy.Active || s.autoCopy == AutoCopy.Starting
            Panel {
                Toggle(icons.ContentCopy,"Background clipboard", when (s.autoCopy) {
                    AutoCopy.Starting -> "Connecting to Shizuku…"
                    AutoCopy.Active -> "Shizuku is active for this connection."
                    AutoCopy.Unavailable -> "Start Shizuku on your phone, then try again."
                    AutoCopy.PermissionRequired -> "Allow Ryoku Hub in Shizuku to continue."
                    AutoCopy.Unsupported -> "This device can sync while Hub is open."
                    AutoCopy.Off -> "Optional · Requires Shizuku on this phone."
                },enabled) { if (it) consent = true else a.enhanced(false) }
            }
            if (s.autoCopy == AutoCopy.Unavailable) {
                Text("Start Shizuku with wireless debugging or a USB connection. You can keep sharing without it.",
                    style = type.bodyMedium,color = colors.onSurfaceVariant)
            }
        }
    }
    if (consent && s.connected && s.syncing) {
        Confirm("Share copied text with ${computer.name}?",
            "Shizuku gives Hub elevated access to read new text in other apps. Copies marked sensitive are skipped, but some apps leave passwords and codes unmarked. Disconnect to stop.",
            "Continue",{ consent = false }) { a.enhanced(true) }
    }
}

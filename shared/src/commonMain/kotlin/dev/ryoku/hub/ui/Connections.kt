package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun Connections(s: HubState, a: Actions) {
    val computer = s.selected ?: return
    var consent by remember(computer.id) { mutableStateOf(false) }
    Section(trf("With %s",computer.name))
    Panel {
        Toggle(icons.Devices,tr("Stay connected"),
            s.connectionDetail ?: tr("Get files, camera requests and Ryoni alerts when Hub is closed."),s.connected,a::connection)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Toggle(icons.ContentPaste,tr("Sync clipboard"),
            if (s.desktop?.clipboard == false) tr("On Ryoku, open Super + K → Phone → Access → Share and enable Clipboard.")
            else if (s.autoCopy == AutoCopy.Active) tr("Share new text while both devices are unlocked.")
            else tr("Share new text while Hub is open."),s.syncing,a::sync)
    }
    if (!s.connected || !s.syncing) {
        Text(trf("Shizuku lets you copy in any app and paste on %s without switching to Hub. Turn on both switches above to set it up.",computer.name),
            style = type.bodyMedium, color = colors.onSurfaceVariant)
    }
    AnimatedVisibility(s.connected && s.syncing) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val enabled = s.autoCopy == AutoCopy.Active || s.autoCopy == AutoCopy.Starting
            Panel {
                Toggle(icons.ContentCopy,tr("Sync with Shizuku"), when (s.autoCopy) {
                    AutoCopy.Starting -> tr("Waiting for Shizuku…")
                    AutoCopy.Active -> tr("Background clipboard is on. You can leave Hub.")
                    AutoCopy.Missing -> tr("Install and start Shizuku, then turn this switch on.")
                    AutoCopy.Unavailable -> tr("Start Shizuku on your phone, then turn this switch on.")
                    AutoCopy.PermissionRequired -> tr("In Shizuku, open Authorized apps and allow Ryoku Hub. Then try again.")
                    AutoCopy.Unsupported -> tr("Use Shizuku 13 or later in ADB mode on the main phone profile.")
                    AutoCopy.Failed -> tr("Clipboard service stopped. Restart Shizuku and try again.")
                    AutoCopy.Off -> trf("Copy text in any app and paste it on %s, even when Hub is closed.",computer.name)
                },enabled) { if (it) consent = true else a.enhanced(false) }
            }
            if (!enabled && s.autoCopy != AutoCopy.Off) {
                Action(if (s.autoCopy == AutoCopy.Missing) tr("Get Shizuku") else tr("Open Shizuku"),
                    Icons.AutoMirrored.Outlined.OpenInNew, filled = false, onClick = a::openShizuku)
            }
        }
    }
    if (consent && s.connected && s.syncing) {
        Confirm(trf("Share copied text with %s?",computer.name),
            tr("Shizuku gives Hub elevated access to read new text in other apps. Copies marked sensitive are skipped, but some apps leave passwords and codes unmarked. Disconnect to stop."),
            tr("Continue"),{ consent = false }) { a.enhanced(true) }
    }
}

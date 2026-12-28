package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// One shared thing the phone keeps until its computer has it. lapsed words are too old to go by themselves.
data class KeptShare(val id: String, val peer: String, val computer: String, val title: String, val file: Boolean,
                     val age: String, val state: PendingState, val reason: String = "", val lapsed: Boolean = false)

// What the share card says about a share the phone holds and that has not failed.
fun keptSentence(computer: String, desktop: Desktop?, text: Boolean, removed: Boolean = false): String =
    // It answered, and said no: only pairing again sends what is kept for it.
    if (removed) trf("Kept on this phone. It goes when %s is paired again.",computer)
    else if (desktop?.locked == true) trf("Kept on this phone. It goes when %s is unlocked.",computer)
    else if (desktop != null && !(if (text) desktop.clipboard else desktop.files))
        trf("Kept on this phone. It goes when %s allows sharing.",computer)
    else trf("Kept on this phone. It goes to %s when it answers.",computer)

internal fun keptLine(share: KeptShare): String = when (share.state) {
    PendingState.Sending -> tr("Sending…")
    PendingState.Unsure -> trf("%s may have this already.",share.computer)
    PendingState.Failed -> share.reason
    else -> trf("Waiting for %s · %s",share.computer,share.age)
}

val KeptShare.stuck get() = state == PendingState.Failed || state == PendingState.Unsure

@Composable
internal fun KeptShares(s: HubState, a: Actions) {
    if (s.waiting.isEmpty()) return
    var removing by remember { mutableStateOf<KeptShare?>(null) }
    Panel {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp,end = 8.dp,top = 12.dp,bottom = 4.dp)) {
            Text(tr("Waiting to send"),style = type.titleMedium)
            for (share in s.waiting) key(share.id) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(when {
                        share.stuck -> icons.ErrorOutline
                        share.file -> icons.AttachFile
                        else -> icons.Schedule
                    },null,Modifier.padding(top = 2.dp).size(20.dp),
                        tint = if (share.stuck) colors.primary else colors.onSurfaceVariant)
                    Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(share.title,style = type.bodyLarge,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        Text(keptLine(share),style = type.bodyMedium,
                            color = if (share.stuck) colors.primary else colors.onSurfaceVariant)
                        if (share.lapsed) Text(tr("Older than a week, so it waits for Send now."),
                            style = type.bodyMedium,color = colors.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End) {
                    if (share.state != PendingState.Sending) TextButton({ a.sendKept(share.id) },
                        Modifier.heightIn(min = 48.dp),shape = form.action) {
                        Text(if (share.stuck) tr("Send again") else tr("Send now"))
                    }
                    TextButton({ removing = share },Modifier.heightIn(min = 48.dp),shape = form.action) { Text(tr("Remove")) }
                }
            }
        }
    }
    removing?.let { share ->
        Confirm(tr("Remove it?"),tr("Its words and files are only on this phone."),tr("Remove"),
            { removing = null }) { a.removeKept(share.id) }
    }
}

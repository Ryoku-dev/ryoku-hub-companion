package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.*

@Composable
internal fun PlaybackDevices(s: HubState,hub: Actions) {
    val a = hub.tunes
    val song by remember(a) { a.playback.map { it.current }.distinctUntilChanged() }
        .collectAsState(a.playback.value.current)
    val peer = s.selected
    val d = s.desktop
    fun close() { a.sheets.connecting = false }
    fun open(page: Page) {
        a.sheets.reset()
        hub.open(page)
    }
    MusicSheet(::close) {
        Text(tr("Connect"),Modifier.padding(horizontal = 20.dp),style = type.headlineSmall)
        Item(icons.Headphones,tr("Audio output"),tr("Phone, speakers or headphones"),{
            close()
            a.chooseOutput()
        })
        HorizontalDivider(color = colors.outlineVariant)
        if (peer != null) {
            Row(Modifier.padding(start = 18.dp,end = 8.dp,top = 10.dp),verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(peer.name,style = type.titleLarge)
                    Text(if (d == null) tr("Offline") else trf("Connected · %s",d.route),style = type.bodyMedium,
                        color = colors.onSurfaceVariant)
                }
                IconButton(hub::refresh) { Icon(icons.Refresh,tr("Refresh connection")) }
            }
            if (d != null) {
                d.inbox.filter { it.tune != null }.forEach { offer ->
                    val track = offer.tune ?: return@forEach
                    Item(icons.PlayCircle,track.title.ifBlank { offer.name },
                        trf("Continue on phone at %s",ryoTime(track.positionMs)),{
                            a.sheets.reset()
                            hub.playHere(offer.id)
                        })
                }
                Item(icons.Computer,tr("Control desktop music"),
                    d.track.ifBlank { tr("Open desktop music controls") },{
                        a.sheets.reset()
                        hub.controlDesktop()
                    })
                song?.let { track ->
                    if (track.canContinue) Item(icons.Computer,tr("Continue on desktop"),
                        track.title,{ a.sendToDesktop(track) })
                    else if (!track.online) Item(icons.Send,tr("Send audio file to PC"),
                        track.title,{ a.sendToDesktop(track) })
                }
            }
            s.computers.filter { it != peer }.forEach { other ->
                Item(icons.SwapHoriz,trf("Switch to %s",other.name),action = { hub.select(other.id) })
            }
        }
        Item(icons.QrCodeScanner,if (peer == null) tr("Pair a Ryoku desktop") else tr("Pair another computer"),
            tr("Scan the code in Super + K → Phone"),{ open(Page.Pair) })
    }
}

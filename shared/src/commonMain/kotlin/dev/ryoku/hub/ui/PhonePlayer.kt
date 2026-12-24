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

private fun time(ms: Long) = "${ms / 60_000}:${(ms / 1000 % 60).toString().padStart(2,'0')}"

@Composable
internal fun TuneOffer(file: Incoming, a: Actions) {
    val song = file.tune ?: return
    Item(icons.Headphones, song.title.ifBlank { file.name },
        listOf(song.artist,trf("Continue at %s",time(song.positionMs)),if (song.youtubeId.isNotEmpty()) "YouTube Music" else fileSize(file.bytes))
            .filter(String::isNotBlank).joinToString(" · "), { a.playHere(file.id) }) {
        IconButton({ a.playHere(file.id) }) { Icon(icons.PlayCircle,tr("Play on this phone"), tint = colors.primary) }
    }
}

@Composable
internal fun PhonePlayer(player: LocalPlayback, a: Actions) {
    val song = player.song
    var scrub by remember(song.title) { mutableStateOf<Float?>(null) }
    Surface(color = colors.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                Icon(icons.Headphones,null,tint = colors.primary)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(song.title, style = type.titleMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    Text(if (player.preparing) tr("Starting on this phone…") else
                        listOf(song.artist,time(scrub?.toLong() ?: song.positionMs) + " / " + time(player.durationMs))
                            .filter(String::isNotBlank).joinToString(" · "),
                        style = type.bodyMedium,color = colors.onSurfaceVariant,maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
                IconButton(a::toggleSong, enabled = !player.preparing) {
                    Icon(if (player.playing) icons.Pause else icons.PlayArrow,if (player.playing) tr("Pause") else tr("Play"))
                }
                IconButton(a::stopSong) { Icon(icons.Close,tr("Stop listening")) }
            }
            if (player.durationMs > 0) Slider(scrub ?: song.positionMs.toFloat(), { scrub = it },
                Modifier.fillMaxWidth(),enabled = !player.preparing,valueRange = 0f..player.durationMs.toFloat(),
                onValueChangeFinished = { scrub?.let { a.seekSong(it.toLong()) }; scrub = null })
        }
    }
}

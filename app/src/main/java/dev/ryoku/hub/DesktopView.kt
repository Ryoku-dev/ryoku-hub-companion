package dev.ryoku.hub

import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.link.Status
import dev.ryoku.hub.ui.*

internal fun Peer.entry() = Computer(id,name)
internal fun String.design() = Design.entries.firstOrNull { it.name.equals(this,true) } ?: Design.Material
internal fun Status.view(previous: Desktop?): Desktop {
    val before = previous?.vitals?.history.orEmpty()
    val history = if (cpu < 0) before else (before + cpu).takeLast(32)
    val stats = if (preview) Vitals(cpu, history, memoryUsed, memoryTotal, diskUsed, diskTotal) else null
    val image = previous?.takeIf { preview && it.revision == wallpaper }?.wallpaper
    return Desktop(name, style.design(), dark, accent, files, clipboard, controls, volume,
        muted, battery, nowPlaying, artist, playing, inbox.map {
            Incoming(it.id,it.name,it.size,it.tune?.let { t -> Song(t.title,t.artist,t.positionMs,t.youtubeId) })
        },
        hasPlayer, canLaunchTunes && !locked, route, stats, image, wallpaper, music, input, downloads, bots, updates, tailscale, screen, directTouch, binder, mirror, ryoni, reviews, ScreenPhase.from(screenPhase,screen,mirror), locked = locked)
}

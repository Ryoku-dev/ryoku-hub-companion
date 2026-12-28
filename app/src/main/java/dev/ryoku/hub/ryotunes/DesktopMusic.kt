package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.runtime.*
import androidx.lifecycle.viewModelScope
import dev.ryoku.hub.HubModel
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.library.library
import dev.ryoku.hub.library.musicPath
import dev.ryoku.hub.library.playback
import dev.ryoku.hub.ryotunes.library.DesktopCopies
import dev.ryoku.hub.ryotunes.library.desktopPage
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject
import dev.ryoku.hub.Pc

internal fun RyoTrack.handoffBody(positionMs: Long): JSONObject = JSONObject().apply {
    val video = youtubeId
    if (video != null) put("youtubeId",video).put("title",title.take(200)).put("artist",artist.take(200))
    else put("copyId",requireNotNull(desktopCopyId))
    put("positionMs",positionMs.coerceIn(0,100_000_000_000L))
}

internal fun JSONObject.syncedShelf(offset: Int): DesktopShelf {
    val rows = library()
    val items = rows.mapIndexed { index, entry ->
        val id = getJSONArray("items").getJSONObject(index).optString("youtubeId")
        val song = if (!entry.playlist && dev.ryoku.hub.ryotunes.youtube.video.matches(id)) {
            val link = "https://music.youtube.com/watch?v=$id"
            RyoTrack("youtube:$id",link,entry.title,entry.artist,art = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                durationMs = entry.durationMs,link = link)
        } else null
        DesktopSong(entry,song)
    }
    return DesktopShelf(items,if (optBoolean("more") && rows.isNotEmpty()) offset + rows.size else null)
}

internal fun RyoLibrary.hasSavedCopy(id: String) = tracks.any { it.id == id && it.downloaded }

internal class DesktopMusic(
    private val hub: HubModel,
    private val app: HubApp,
    private val sheets: RyoSheets,
    private val connect: () -> Unit
) : DesktopLibrary {
    private val scope = hub.viewModelScope
    private val progress = mutableStateMapOf<String,Int>()
    private var handingOff = false
    override val computer get() = hub.state.selected
    override val musicAccess get() = hub.state.desktop?.music == true
    override val reachable get() = if (hub.state.desktop != null) true else if (hub.state.offlineReason != null) false else null
    override val locked get() = hub.state.desktop?.locked == true
    override val removed get() = hub.state.removed
    override val canOpenDesktop get() = hub.state.desktop?.controls == true
    override val unavailable get() = downloadsNote(hub.state.desktop)

    override fun openDesktop(computer: Computer) {
        if (canOpenDesktop && musicAccess && computer == this.computer) hub.control("openTunes")
    }

    override suspend fun page(computer: Computer, offset: Int): DownloadPage {
        val peer = hub.peer?.takeIf { it.id == computer.id } ?: throw LinkException(tr("Reconnect to this desktop."))
        return hub.client.onDesktop(peer) { json("music/downloads?offset=$offset").desktopPage(offset) }
    }

    override suspend fun shelf(computer: Computer, kind: Shelf, playlist: String?, offset: Int): DesktopShelf {
        val peer = hub.peer?.takeIf { it.id == computer.id } ?: throw LinkException(tr("Reconnect to this desktop."))
        return hub.client.onDesktop(peer) { json(musicPath(kind,playlist,offset)).syncedShelf(offset) }
    }

    override fun playOnDesktop(computer: Computer, entry: MusicItem) {
        val peer = hub.peer?.takeIf { it.id == computer.id } ?: return
        scope.launch {
            try {
                hub.client.onDesktop(peer) { playback(MusicEvent.Choose(entry)) }
                sheets.message = trf("Playing on %s",peer.name)
            } catch (e: LinkException) { sheets.message = e.message }
        }
    }

    override fun progress(id: String) = progress[id]

    override fun save(computer: Computer, item: DesktopDownload) {
        val peer = hub.peer?.takeIf { it.id == computer.id } ?: return
        val id = item.track.id
        if (id in progress || app.collection.state.value.hasSavedCopy(id)) return
        progress[id] = 0
        scope.launch {
            try {
                hub.client.onDesktop(peer) {
                    DesktopCopies(app).save(this,item) { bytes,total ->
                        val percent = (bytes * 100 / total).toInt()
                        scope.launch { if (id in progress) progress[id] = percent }
                    }
                }
                app.collection.refresh()
                sheets.message = trf("Saved %s on this phone",item.track.title)
            } catch (e: LinkException) {
                sheets.message = e.message
            } finally { progress.remove(id) }
        }
    }

    fun resume(track: RyoTrack) {
        val peer = hub.peer ?: run { connect(); return }
        val desktop = hub.state.desktop ?: run { connect(); return }
        if (desktop.locked) { sheets.message = tr("Unlock the computer for handoff."); return }
        if (!desktop.music || !desktop.controls) {
            sheets.message = trf("Turn on %s.", if (desktop.music) Pc.controls else Pc.music)
            return
        }
        if (handingOff) return
        handingOff = true
        scope.launch {
            try {
                val current = app.player.state.value.takeIf { it.current?.id == track.id }
                val body = track.handoffBody(current?.positionMs ?: 0)
                sheets.message = trf("Opening on %s…",peer.name)
                hub.client.onDesktop(peer) { json("music/continue",body) }
                val now = app.player.state.value
                if (current?.playing == true && now.playing && now.current?.id == track.id) app.player.toggle()
                sheets.message = trf("Playing on %s",peer.name)
            } catch (e: LinkException) {
                sheets.message = e.message
            } finally { handingOff = false }
        }
    }
}

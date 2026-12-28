package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

internal class DownloadRequest(
    val tracks: List<RyoTrack>,
    val loadAll: (suspend () -> List<RyoTrack>)? = null
)

internal fun RyoTrack.canDownload() = online && !radio && !isDesktopPreview && (youtubeId != null || original.isNotEmpty())

internal fun RyoLibrary.toDownload(tracks: List<RyoTrack>): List<RyoTrack> {
    val skip = this.tracks.filter { it.downloaded }.mapTo(mutableSetOf()) { it.id }
    skip.addAll(downloading.keys)
    pending.filterNot { it.id in failed }.mapTo(skip) { it.id }
    return tracks.filter { it.canDownload() && skip.add(it.id) }
}

@Composable
internal fun DownloadButton(a: RyoSession,songs: List<RyoTrack>,loadAll: (suspend () -> List<RyoTrack>)? = null) {
    if (loadAll == null && songs.none { it.canDownload() }) return
    IconButton({ a.sheets.downloads = DownloadRequest(songs,loadAll) }) {
        Icon(icons.Download,if (songs.size == 1 && loadAll == null) tr("Download song") else tr("Download all"))
    }
}

@Composable
internal fun ConfirmDownloads(a: RyoSession,data: RyoLibrary,request: DownloadRequest) {
    var loaded by remember(request) { mutableStateOf(request.tracks.takeIf { request.loadAll == null }) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(request,retry) {
        val load = request.loadAll ?: return@LaunchedEffect
        error = false
        try { loaded = load() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    val queue = remember(loaded,data) { data.toDownload(loaded.orEmpty()) }
    fun close() { a.sheets.downloads = null }
    AlertDialog(onDismissRequest = ::close,shape = form.shape(form.dialog),
        title = { Text(tr("Save to this phone?")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    error -> Text(tr("Couldn’t load the whole playlist. Nothing was queued."))
                    loaded == null -> {
                        Text(tr("Checking all songs…"))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    queue.isEmpty() -> Text(tr("No new songs to download."))
                    else -> {
                        Text(if (queue.size == 1) queue.first().title else songCount(queue.size),style = type.titleMedium)
                        Text(tr("Only save music you have permission to download."),color = colors.onSurfaceVariant)
                    }
                }
            }
        }, dismissButton = { TextButton(::close) { Text(if (queue.isEmpty()) tr("Close") else tr("Cancel")) } },
        confirmButton = {
            if (error) TextButton({ retry++ }) { Text(tr("Retry")) }
            else if (queue.isNotEmpty()) Button({
                if (queue.size == 1) a.download(queue.first()) else a.downloadAll(queue)
                close()
            },shape = form.action) { Text(tr("Download")) }
        })
}

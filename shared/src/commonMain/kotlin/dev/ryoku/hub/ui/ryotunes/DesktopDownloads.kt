package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val copyId = Regex("[a-f0-9]{32}")
val RyoTrack.desktopCopyId: String? get() = id.takeIf { it.startsWith("ryoku:") }
    ?.removePrefix("ryoku:")?.takeIf(copyId::matches)
val RyoTrack.isDesktopPreview get() = uri.startsWith("ryoku-preview:")
val RyoTrack.canContinue get() = youtubeId != null || desktopCopyId != null

data class DesktopDownload(val track: RyoTrack, val bytes: Long)
data class DownloadPage(val items: List<DesktopDownload>, val next: Int?)

interface DesktopLibrary {
    val computer: Computer?
    val unavailable: String?
    // The desktop grants RyoTunes and window control separately, and the library needs only the first.
    val musicAccess: Boolean
    val canOpenDesktop: Boolean
    fun openDesktop(computer: Computer)
    suspend fun shelf(computer: Computer, kind: Shelf, playlist: String?, offset: Int): DesktopShelf
    fun playOnDesktop(computer: Computer, entry: MusicItem)
    suspend fun page(computer: Computer, offset: Int): DownloadPage
    fun save(computer: Computer, item: DesktopDownload)
    fun progress(id: String): Int?
}

@Composable
internal fun desktopDownloads(a: RyoSession, local: List<RyoTrack>, query: String, order: RyoOrder): LazyListScope.() -> Unit {
    val library = a.desktopLibrary
    val pc = library.computer ?: return {
        item { Item(icons.Computer,tr("Connect a desktop"),tr("Save your RyoTunes downloads on this phone."),a::connectDevices) }
    }
    val unavailable = library.unavailable
    val scope = rememberCoroutineScope()
    var page by remember(pc,unavailable) { mutableStateOf(DownloadPage(emptyList(),null)) }
    var loading by remember(pc,unavailable) { mutableStateOf(false) }
    var error by remember(pc,unavailable) { mutableStateOf<String?>(null) }
    suspend fun load(start: Int) {
        if (loading || unavailable != null) return
        loading = true
        error = null
        try {
            val result = library.page(pc,start)
            val items = if (start == 0) result.items else page.items + result.items
            page = result.copy(items = items.distinctBy { it.track.id })
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (e: Exception) { error = e.message ?: tr("Check your connection and try again.") }
        finally { loading = false }
    }
    LaunchedEffect(pc,unavailable) { load(0) }
    val remaining = remember(page,local,query,order) {
        val saved = local.mapTo(mutableSetOf()) { it.id }
        val missing = page.items.filterNot { it.track.id in saved }.associateBy { it.track }
        missing.keys.toList().results(query,order).map(missing::getValue)
    }
    return {
        item("desktop") {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp,end = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                Icon(icons.Computer,null,tint = colors.primary)
                Spacer(Modifier.width(12.dp))
                Text(pc.name,Modifier.weight(1f),style = type.titleLarge)
                if (loading) CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp),strokeWidth = 2.dp)
                else if (unavailable == null) IconButton({ scope.launch { load(0) } }) {
                    Icon(icons.Refresh,tr("Refresh desktop downloads"))
                }
            }
            val note = unavailable ?: error ?: when {
                loading || remaining.isNotEmpty() || page.next != null -> null
                query.isNotBlank() -> trf("No matching downloads on %s.",pc.name)
                page.items.isEmpty() -> trf("No downloads available from %s.",pc.name)
                else -> tr("All downloads are on this phone.")
            }
            if (note != null) Text(note,Modifier.padding(horizontal = 18.dp,vertical = 8.dp),
                style = type.bodyMedium,color = colors.onSurfaceVariant)
        }
        items(remaining,key = { "desktop/${it.track.id}" }) { entry ->
            val percent = library.progress(entry.track.id)
            val save = { library.save(pc,entry) }
            val detail = listOf(entry.track.artist,fileSize(entry.bytes)).filter(String::isNotBlank).joinToString(" · ")
            Item(icons.PlayCircle,entry.track.title,detail, {
                val queue = remaining.map { item ->
                    item.track.copy(uri = "ryoku-preview://${pc.id}/${item.track.desktopCopyId}")
                }
                a.play(queue,remaining.indexOf(entry),false)
            }) {
                if (percent != null) Text("$percent%",style = type.labelLarge,color = colors.primary)
                else FilledTonalIconButton(save) { Icon(icons.CloudDownload,trf("Save %s on this phone",entry.track.title)) }
            }
        }
        page.next?.let { next ->
            item("desktop-more") {
                TextButton({ scope.launch { load(next) } },Modifier.padding(horizontal = 16.dp),enabled = !loading) {
                    Text(trf("More from %s",pc.name))
                }
            }
        }
    }
}

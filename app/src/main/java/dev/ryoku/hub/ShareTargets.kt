package dev.ryoku.hub

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.util.Size
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.drawable.Icon
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.link.MAX_FILE
import dev.ryoku.hub.link.uploadInfo
import dev.ryoku.hub.ui.Outgoing
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun publishComputers(context: Context, computers: List<Peer>) = withContext(Dispatchers.IO) {
    val shortcuts = context.getSystemService(ShortcutManager::class.java)
    try {
        val slots = (shortcuts.maxShortcutCountPerActivity - shortcuts.manifestShortcuts.size).coerceAtLeast(0)
        val visible = computers.take(slots)
        val ids = visible.map { it.id }
        val existing = shortcuts.dynamicShortcuts
        if (existing.sortedBy { it.rank }.map { it.id to it.shortLabel.toString() } ==
            visible.map { it.id to it.name }) return@withContext
        val stale = existing.map { it.id }.filterNot(ids::contains)
        if (stale.isNotEmpty()) shortcuts.removeDynamicShortcuts(stale)
        val entries = visible.mapIndexed { index, peer ->
            val open = Intent(context,MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                .putExtra(Intent.EXTRA_SHORTCUT_ID,peer.id)
            ShortcutInfo.Builder(context,peer.id)
                .setShortLabel(peer.name)
                .setIcon(Icon.createWithResource(context,R.mipmap.launcher))
                .setCategories(setOf("dev.ryoku.hub.COMPUTER"))
                .setRank(index).setIntent(open).build()
        }
        shortcuts.dynamicShortcuts = entries
    } catch (_: IllegalStateException) {
        // The user profile can lock while Android updates the share sheet.
    }
}

internal fun Uri.externalContent(context: Context): Boolean {
    val provider = authority?.substringAfterLast('@') ?: return false
    return scheme == "content" && provider.isNotEmpty() && !provider.startsWith(context.packageName + ".")
}

internal suspend fun Context.previewFiles(files: List<Uri>) = withContext(Dispatchers.IO) {
    val edge = if (files.size == 1) 720 else 180
    files.mapIndexed { index, uri ->
        ensureActive()
        val info = try { contentResolver.uploadInfo(uri) }
            catch (_: Exception) { return@mapIndexed Outgoing(trf("File %d",index+1),-1,issue = tr("Can’t read this file. Choose it again.")) }
        if (info.size > MAX_FILE) return@mapIndexed Outgoing(info.name,info.size,issue = tr("Over the 512 MB limit"))
        val thumbnail = if (index < 12) try {
            val media = contentResolver.getType(uri)?.substringBefore('/')
            if (media == "image" || media == "video")
                contentResolver.loadThumbnail(uri,Size(edge,edge),null).asImageBitmap()
            else null
        } catch (_: Exception) { null }
          catch (_: OutOfMemoryError) { null }
        else null
        Outgoing(info.name,info.size,thumbnail)
    }
}

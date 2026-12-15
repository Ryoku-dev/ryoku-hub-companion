package dev.ryoku.hub

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.drawable.Icon
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.link.safeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun publishComputers(context: Context, computers: List<Peer>) = withContext(Dispatchers.IO) {
    val shortcuts = context.getSystemService(ShortcutManager::class.java)
    try {
        val visible = computers.take(shortcuts.maxShortcutCountPerActivity)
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

internal suspend fun Uri.displayName(context: Context): String? = withContext(Dispatchers.IO) {
    runCatching {
        val key = OpenableColumns.DISPLAY_NAME
        context.contentResolver.query(this@displayName,arrayOf(key),null,null,null)?.use {
            if (it.moveToFirst()) it.getString(0)?.let(::safeName) else null
        }
    }.getOrNull()
}

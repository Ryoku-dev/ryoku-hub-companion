package dev.ryoku.hub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ClipDescription
import android.content.Context
import android.os.SystemClock.elapsedRealtime
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class Clipboard(context: Context, private val client: LinkClient) {
    private val manager = context.getSystemService(ClipboardManager::class.java)
    private val mutex = Mutex()
    private val changes = ClipChanges()
    private var generation = 0

    fun pause() { generation++ }

    fun reset() {
        pause()
        changes.reset()
    }

    private fun ClipDescription.shareable() = hasMimeType("text/plain") &&
        extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true

    private fun safe(text: String?) = text?.takeUnless {
        it.isBlank() || it.trimStart().startsWith("ryokuhub://",ignoreCase = true) || it.length > 262144
    }

    private fun local(description: ClipDescription? = manager.primaryClipDescription): String? {
        if (description?.shareable() != true) return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount != 1 || !clip.description.shareable() || clip.description.timestamp != description.timestamp) return null
        return safe(clip.getItemAt(0).text?.toString())
    }

    private fun put(text: String) = manager.setPrimaryClip(ClipData.newPlainText("Ryoku Hub",text))

    suspend fun transfer(peer: Peer, send: Boolean) = mutex.withLock {
        val current = generation
        if (send) {
            val description = manager.primaryClipDescription
            val stamp = description?.timestamp ?: 0L
            val text = local(description) ?: throw LinkException(tr("Copy some shareable text on your phone first."))
            client.setClipboard(peer,text)
            if (generation == current) changes.observe(stamp,text,elapsedRealtime())
        } else {
            val text = safe(client.clipboard(peer)) ?: throw LinkException(tr("No shareable text on the computer."))
            if (generation != current) return@withLock
            put(text)
            changes.observe(manager.primaryClipDescription?.timestamp ?: 0L,text,elapsedRealtime())
        }
    }

    suspend fun tick(peer: Peer): Boolean? = mutex.withLock {
        val current = generation
        val remote = try { safe(client.clipboard(peer)) } catch (error: LinkException) {
            if (error.code == 422) null else throw error
        }
        if (generation != current) return@withLock null
        val description = manager.primaryClipDescription
        if (description != null && !description.shareable()) {
            changes.reset()
            return@withLock null
        }
        val stamp = description?.timestamp ?: 0L
        when (changes.observe(stamp,remote,elapsedRealtime())) {
            ClipChanges.Move.Send -> {
                if (description?.label == "Ryoku Hub") return@withLock null
                val text = local(description) ?: return@withLock null
                if (text == remote) return@withLock null
                client.setClipboard(peer,text)
                if (generation != current) return@withLock null
                changes.observe(stamp,text,elapsedRealtime())
                true
            }
            ClipChanges.Move.Receive -> {
                put(checkNotNull(remote))
                changes.observe(manager.primaryClipDescription?.timestamp ?: 0L,remote,elapsedRealtime())
                false
            }
            ClipChanges.Move.None -> null
        }
    }
}

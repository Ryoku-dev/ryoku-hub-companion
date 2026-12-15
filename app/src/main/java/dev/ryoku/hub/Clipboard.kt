package dev.ryoku.hub

import android.content.ClipData
import android.content.ClipboardManager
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

    private fun sensitive() = manager.primaryClipDescription?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true

    private fun safe(text: String?) = text?.takeUnless {
        it.isBlank() || it.trimStart().startsWith("ryokuhub://",ignoreCase = true) || it.length > 262144
    }

    private fun local(): String? {
        if (sensitive()) return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount != 1 || clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return null
        return safe(clip.getItemAt(0).text?.toString())
    }

    private fun put(text: String) = manager.setPrimaryClip(ClipData.newPlainText("Ryoku Hub",text))

    suspend fun transfer(peer: Peer, send: Boolean) = mutex.withLock {
        val current = generation
        val text = if (send) {
            val text = local() ?: throw LinkException("Copy some shareable text on your phone first.")
            client.setClipboard(peer,text)
            text
        } else {
            val text = safe(client.clipboard(peer)) ?: throw LinkException("No shareable text on the computer.")
            if (generation != current) return@withLock
            put(text)
            text
        }
        if (generation == current) changes.observe(text,text,elapsedRealtime())
    }

    suspend fun tick(peer: Peer) = mutex.withLock {
        val current = generation
        val remote = try { safe(client.clipboard(peer)) } catch (error: LinkException) {
            if (error.code == 422) null else throw error
        }
        if (generation != current) return@withLock
        if (sensitive()) {
            changes.reset()
            return@withLock
        }
        val phone = local()
        when (changes.observe(phone, remote, elapsedRealtime())) {
            ClipChanges.Move.Send -> {
                client.setClipboard(peer,checkNotNull(phone))
                if (current == generation) changes.observe(phone,phone,elapsedRealtime())
            }
            ClipChanges.Move.Receive -> {
                put(checkNotNull(remote))
                changes.observe(remote,remote,elapsedRealtime())
            }
            ClipChanges.Move.None -> Unit
        }
    }
}

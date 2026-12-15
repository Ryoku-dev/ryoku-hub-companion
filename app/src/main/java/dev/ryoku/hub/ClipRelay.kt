package dev.ryoku.hub

import java.security.MessageDigest
import dev.ryoku.hub.link.MAX_CLIP

internal class ClipRelay {
    private var marker: String? = null
    private var latest: ByteArray? = null
    private var protected = false
    private var generation = 0L

    fun suspendSync() {
        marker = null
        latest = null
        generation++
    }

    fun protect() {
        protected = true
        suspendSync()
    }

    fun local(text: String): Long? {
        protected = false
        if (text.isBlank() || text.trimStart().startsWith("ryokuhub://",ignoreCase = true) ||
            text.toByteArray().size > MAX_CLIP) {
            protect()
            return null
        }
        val hash = digest(text)
        if (hash.contentEquals(latest)) return null
        latest = hash
        return ++generation
    }

    fun changed(revision: String): Long? {
        val old = marker
        marker = revision.ifBlank { null }
        return if (protected || old == null || marker == null || old == marker) null else generation
    }

    fun current(ticket: Long) = !protected && generation == ticket

    fun receive(ticket: Long, text: String): Boolean {
        if (!current(ticket) || text.isBlank() || text.trimStart().startsWith("ryokuhub://",ignoreCase = true)) return false
        val hash = digest(text)
        if (hash.contentEquals(latest)) return false
        latest = hash
        return true
    }

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
}

package dev.ryoku.hub

import java.security.MessageDigest

internal class ClipChanges {
    enum class Move { Send, Receive, None }
    private var last: Pair<List<Byte>?,List<Byte>?>? = null
    private var at = 0L
    private val sha = MessageDigest.getInstance("SHA-256")
    private fun fingerprint(text: String?) = text?.let { sha.digest(it.toByteArray()).asList() }

    fun reset() { last = null }

    fun observe(phone: String?, desktop: String?, now: Long): Move {
        val old = last?.takeIf { now - at < 120_000 }
        val current = fingerprint(phone) to fingerprint(desktop)
        last = current
        at = now
        return when {
            old == null || phone == desktop -> Move.None
            phone != null && old.first != current.first && old.second == current.second -> Move.Send
            desktop != null && old.first == current.first && old.second != current.second -> Move.Receive
            else -> Move.None
        }
    }
}

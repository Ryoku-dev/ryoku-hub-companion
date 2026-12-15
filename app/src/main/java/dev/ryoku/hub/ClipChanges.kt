package dev.ryoku.hub

import java.security.MessageDigest

internal class ClipChanges {
    enum class Move { Send, Receive, None }
    private var last: Pair<Long, List<Byte>?>? = null
    private var at = 0L
    private val sha = MessageDigest.getInstance("SHA-256")

    fun reset() { last = null }

    fun observe(stamp: Long, desktop: String?, now: Long): Move {
        val old = last?.takeIf { now - at < 120_000 }
        val current = stamp to desktop?.let { sha.digest(it.toByteArray()).asList() }
        last = current
        at = now
        return when {
            old == null -> Move.None
            old.first != stamp -> if (stamp > 0 && old.second == current.second) Move.Send else Move.None
            desktop != null && old.second != current.second -> Move.Receive
            else -> Move.None
        }
    }
}

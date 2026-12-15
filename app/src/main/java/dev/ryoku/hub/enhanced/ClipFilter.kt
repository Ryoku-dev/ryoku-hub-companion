package dev.ryoku.hub.enhanced

import dev.ryoku.hub.link.MAX_CLIP

internal class ClipFilter(private var timestamp: Long?, private val unlocked: () -> Boolean) {
    sealed interface Event {
        data object Ignore : Event
        data object Protect : Event
        class Text(val value: String) : Event
    }

    fun change(at: Long?, protected: Boolean, fromHub: Boolean, read: () -> String?): Event {
        val previous = timestamp
        timestamp = at
        if (protected || at == null || !unlocked()) return Event.Protect
        // Android can report a second change after classifying the same clip.
        if (fromHub || at == previous) return Event.Ignore
        val text = read() ?: return Event.Protect
        if (!unlocked() || text.length > MAX_CLIP || text.isBlank() || text.toByteArray().size > MAX_CLIP ||
            text.trimStart().startsWith("ryokuhub://", ignoreCase = true)
        ) return Event.Protect
        return Event.Text(text)
    }
}

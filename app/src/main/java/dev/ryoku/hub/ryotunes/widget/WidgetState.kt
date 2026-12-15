package dev.ryoku.hub.ryotunes.widget

import dev.ryoku.hub.ui.RyoPlayback
import dev.ryoku.hub.ui.RyoRepeat
import dev.ryoku.hub.ui.RyoTrack

internal enum class WidgetAction {
    Play, Pause, Previous, Next;
    val action get() = "dev.ryoku.hub.ryotunes.widget.$name"
}

internal data class WidgetState(
    val track: RyoTrack? = null,
    val active: Boolean = false,
    val loading: Boolean = false,
    val error: Boolean = false,
    val previous: Boolean = false,
    val next: Boolean = false,
    val resume: Boolean = false
) {
    val primary get() = when {
        track == null && !resume -> null
        active -> WidgetAction.Pause
        else -> WidgetAction.Play
    }

    fun forHost(keyguard: Boolean) = if (keyguard && !active && track != null) WidgetState(resume = true) else this

    fun accepts(action: WidgetAction) = when (action) {
        WidgetAction.Previous -> previous
        WidgetAction.Next -> next
        else -> primary == action
    }
}

internal fun RyoPlayback.widgetState(): WidgetState {
    val song = current ?: return WidgetState()
    val wrap = repeat == RyoRepeat.All
    return WidgetState(song,playing || loading,loading,error != null,
        previous = !song.radio || index > 0 || wrap, next = index < queue.lastIndex || wrap)
}

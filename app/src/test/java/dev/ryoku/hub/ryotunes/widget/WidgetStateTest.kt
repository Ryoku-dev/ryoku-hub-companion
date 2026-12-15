package dev.ryoku.hub.ryotunes.widget

import dev.ryoku.hub.ui.RyoPlayback
import dev.ryoku.hub.ui.RyoRepeat
import dev.ryoku.hub.ui.RyoTrack
import org.junit.Assert.*
import org.junit.Test

class WidgetStateTest {
    private val song = RyoTrack("one", "content://music/1", "Northern lights", "Echo")
    private val radio = RyoTrack("live", "https://example.org/live", "Sunday radio", radio = true)
    private val paused = RyoPlayback(queue = listOf(song))

    @Test fun emptyOrStaleQueueCannotStartAnyTransport() {
        for (playback in listOf(RyoPlayback(), paused.copy(index = 4))) {
            val idle = playback.widgetState()
            assertNull(idle.primary)
            assertFalse(WidgetAction.entries.any(idle::accepts))
        }
    }

    @Test fun progressDoesNotInvalidateArtworkOrControls() {
        val active = paused.copy(playing = true)
        assertEquals(active.widgetState(), active.copy(positionMs = 31_000, durationMs = 99_000).widgetState())
        assertNotEquals(active.widgetState(), paused.widgetState())
    }

    @Test fun lockScreenRedactsPausedTrackButCanResume() {
        val state = paused.widgetState()
        assertEquals(song, state.forHost(false).track)
        val hidden = state.forHost(true)
        assertNull(hidden.track)
        assertEquals(WidgetAction.Play, hidden.primary)
        assertFalse(hidden.previous)
        assertEquals(song, paused.copy(playing = true).widgetState().forHost(true).track)
    }

    @Test fun delayedPlayOrPauseCannotReverseNewerPlayerState() {
        for (state in listOf(paused.copy(loading = true), paused.copy(playing = true))) {
            assertTrue(state.widgetState().accepts(WidgetAction.Pause))
            assertFalse(state.widgetState().accepts(WidgetAction.Play))
        }
        val failed = paused.copy(error = "Offline").widgetState()
        assertTrue(failed.error)
        assertTrue(failed.accepts(WidgetAction.Play))
        assertFalse(failed.accepts(WidgetAction.Pause))
    }

    @Test fun radioHasNoRestartAndQueueEdgesObserveRepeatAll() {
        val queue = RyoPlayback(queue = listOf(radio, song))
        assertFalse(queue.widgetState().previous)
        assertTrue(queue.widgetState().next)
        assertTrue(queue.copy(repeat = RyoRepeat.All).widgetState().previous)
        assertTrue(queue.copy(index = 1).widgetState().previous)
        assertFalse(queue.copy(index = 1, repeat = RyoRepeat.One).widgetState().next)
        assertTrue(queue.copy(index = 1, repeat = RyoRepeat.All).widgetState().next)
    }
}

package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ui.RyoLine
import dev.ryoku.hub.ui.RyoTrack
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val song = RyoTrack("youtube:1","", "Nova - Hi & Bye (Official Music Video)", "Nova - Topic", durationMs = 120000)

    @Test fun matchesTheRecordingAndReusesTimedLinesOffline() {
        var calls = 0
        val cache = LyricCache(folder.root) { query ->
            assertEquals("track_name=Hi+%26+Bye&artist_name=Nova",query)
            calls++
            """[
                {"trackName":"Hi & Bye","artistName":"Other","duration":120,"syncedLyrics":"[00:01]wrong"},
                {"trackName":"Hi & Bye","artistName":"Nova","duration":90,"syncedLyrics":"[00:02]short"},
                {"trackName":"Hi & Bye","artistName":"Nova","duration":120,"plainLyrics":"plain"},
                {"trackName":"Hi & Bye","artistName":"NOVA","duration":121,"syncedLyrics":"[00:03]matched"}
            ]"""
        }
        repeat(2) { assertEquals(listOf(RyoLine("matched",3000)), cache.lookup(song)) }
        assertEquals(1,calls)
    }

    @Test fun skipsRadioAndFilePathsAndFallsBackToPlainLyrics() {
        var calls = 0
        val cache = LyricCache(folder.root) {
            calls++
            """[{"trackName":"Hi & Bye","artistName":"Nova","syncedLyrics":null,"plainLyrics":"plain"}]"""
        }
        assertTrue(cache.lookup(song.copy(radio=true)).isEmpty())
        assertTrue(cache.lookup(song.copy(title="content://files/123")).isEmpty())
        assertTrue(cache.lookup(song.copy(title="Different")).isEmpty())
        assertEquals(listOf(RyoLine("plain")),cache.lookup(song))
        assertEquals(2,calls)
    }
}

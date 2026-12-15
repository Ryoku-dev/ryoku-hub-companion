package dev.ryoku.hub.ui

import kotlin.test.*

class PlayerTest {
    @Test fun predictsBetweenSamplesButNeverKeepsPlayingPastAStall() {
        val head = PlaybackHead()
        assertEquals(3000.0, head.frame(3000, 80, 1.5f))
        assertEquals(3024.0, head.frame(3000, 96, 1.5f))
        assertEquals(3450.0, head.frame(3450, 380, 1.5f))
        assertEquals(4350.0, head.frame(3450, 1850, 1.5f))
        assertEquals(4350.0, head.frame(3450, 1866, 1.5f))
        assertEquals(120.0, head.frame(120, 1882, 1.5f))
        assertEquals(74100.0, head.frame(74100, 1898, 1.5f))
    }

    private val songs = listOf("A","B","A","C","D").map { RyoTrack(it, "content://music/$it", it) }

    @Test fun playNextMovesTheSelectedOccurrenceAcrossTheCurrentSong() {
        val player = RyoPlayback(songs, index = 2, shuffle = true)
        assertEquals(2, player.playNextSlot(0))
        assertEquals(3, player.playNextSlot(4))
        assertNull(player.playNextSlot(2))
        assertNull(player.playNextSlot(3))
        assertNull(player.playNextSlot(5))
        assertEquals(4, player.copy(index = 4).playNextSlot(1))
    }

    @Test fun nextOnlyWrapsInRepeatAll() {
        val last = RyoPlayback(songs, index = songs.lastIndex)
        assertFalse(last.canSkip)
        assertFalse(last.copy(repeat = RyoRepeat.One).canSkip)
        assertTrue(last.copy(repeat = RyoRepeat.All).canSkip)
        assertTrue(last.copy(index = 0).canSkip)
        assertFalse(RyoPlayback(repeat = RyoRepeat.All).canSkip)
    }

    @Test fun lyricsFollowSeeksAndWaitForTheFirstTimestamp() {
        val lines = listOf(RyoLine("Verse", 1000), RyoLine("Chorus", 4500), RyoLine("Outro", 9000))
        assertEquals(-1, lines.lyricAt(999))
        assertEquals(1, lines.lyricAt(4500))
        assertEquals(2, lines.lyricAt(9001))
        assertEquals(0, lines.lyricAt(2300))
        assertEquals(-1, listOf(RyoLine("Plain text")).lyricAt(8000))
    }
}

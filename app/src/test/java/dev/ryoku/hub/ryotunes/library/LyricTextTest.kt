package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ui.RyoLine
import org.junit.Assert.*
import org.junit.Test

class LyricTextTest {
    @Test fun lrcUnderstandsChorusesOrderingEnhancedTagsAndOffset() {
        val lyrics = """
            [ar:Ryoku]
            [00:02.01][00:04.002]New <00:02.400>day
            [00:00.1]Morning
            [offset:+200]
        """.trimIndent()
        assertEquals(listOf(RyoLine("Morning", 0), RyoLine("New day", 1810),
            RyoLine("New day", 3802)), parseLyrics(lyrics))
        assertEquals(62500L, parseLyrics("[offset:-500]\n[1:02]Night").single().timeMs)
    }

    @Test fun plainTextKeepsHeadingsAndRejectsBinaryAndOversizedFiles() {
        val plain = "\uFEFF[Verse 1]\r\n\r\n海"
        assertEquals(listOf(RyoLine("[Verse 1]"), RyoLine("海")), parseLyrics(plain.byteInputStream().lyricText()))
        assertThrows(IllegalArgumentException::class.java) { "x\u0000".byteInputStream().lyricText() }
        assertThrows(IllegalArgumentException::class.java) { "a".repeat(262145).byteInputStream().lyricText() }
        assertTrue(parseLyrics("[ti:Untitled]\n[00:02]").isEmpty())
    }

    @Test fun usltDecodesUtf8AndLittleEndianUtf16() {
        val utf8 = "\u0003engdesc\u0000[00:09.00]朝".toByteArray()
        assertEquals(RyoLine("朝", 9000), id3Lyrics("USLT", utf8).single())
        val utf16 = "\u0001eng".toByteArray() + "\uFEFFnote\u0000\uFEFFÉté".toByteArray(Charsets.UTF_16LE)
        assertEquals(RyoLine("Été"), id3Lyrics("USLT", utf16).single())
    }

    @Test fun syltDecodesMillisecondFramesAndIgnoresTruncation() {
        val data = "\u0003eng\u0002\u0001\u0000Sea\u0000".toByteArray() + byteArrayOf(0, 0, 3, -24) +
            "Sky\u0000".toByteArray() + byteArrayOf(0, 0, 7, -48)
        val lines = listOf(RyoLine("Sea", 1000), RyoLine("Sky", 2000))
        assertEquals(lines, id3Lyrics("SYLT", data))
        assertEquals(lines.take(1), id3Lyrics("SYLT", data.copyOf(data.size - 1)))
        for (n in 0..data.size) id3Lyrics("SYLT", data.copyOf(n))
        assertTrue(id3Lyrics("APIC", data).isEmpty())
    }
}

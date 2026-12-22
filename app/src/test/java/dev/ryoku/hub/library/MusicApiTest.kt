package dev.ryoku.hub.library

import dev.ryoku.hub.ui.Shelf
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicApiTest {
    @Test fun pagesUseOnlyTheBridgeHandle() {
        assertEquals("music/liked?offset=0", musicPath(Shelf.Liked, null, 0))
        assertEquals("music/downloads?offset=40", musicPath(Shelf.Downloads, null, 40))
        assertEquals("music/playlists?offset=0", musicPath(Shelf.Playlists, null, 0))
        assertEquals("music/playlist?offset=40&id=p_-1", musicPath(Shelf.Playlists, "p_-1", 40))
        listOf("../status", "/clipboard", "a&offset=3", "", "https://host", "#slug").forEach {
            assertThrows(IllegalArgumentException::class.java) { musicPath(Shelf.Playlists, it, 0) }
        }
    }

    @Test fun playlistsAndTracksPreserveUnicodeAndOptionalArtwork() {
        val rows = JSONObject("""{"items":[
          {"kind":"playlist","title":"夏の雨","id":"p","count":1,"art":"../clipboard"},
          {"kind":"track","title":"I","artist":"S","id":"t","art":"cover","durationMs":105000}
        ]}""").library()
        assertTrue(rows.first().playlist)
        assertEquals("夏の雨", rows.first().title)
        assertEquals(1, rows.first().count)
        assertEquals("", rows.first().art)
        assertFalse(rows.last().playlist)
        assertEquals("cover", rows.last().art)
        assertEquals(105000L, rows.last().durationMs)
        assertTrue(JSONObject("""{"items":[]}""").library().isEmpty())
    }

    @Test fun currentTrackUsesTheHandleWhenTwoRecordingsHaveTheSameTitle() {
        val item = JSONObject("""{"items":[{"kind":"track","id":"A","title":"Intro","artist":"S"}]}""")
            .library().single()
        val now = JSONObject("""{"id":"A","title":"Intro","artist":"S"}""").nowPlaying()!!
        assertTrue(now.matches(item))
        assertFalse(now.matches(item.copy(id = "B")))
        assertFalse(now.matches(item.copy(playlist = true)))
        assertTrue(now.copy(id = "").matches(item))
    }

    @Test fun idleIsDistinctFromAnUnseekableStream() {
        assertNull(JSONObject("""{"title":"","playing":false}""").nowPlaying())
        val stream = JSONObject("""{"title":"Radio","positionMs":94000,"playing":true}""").nowPlaying()!!
        assertEquals(0L, stream.durationMs)
        assertEquals(94000L, stream.positionMs)
        assertTrue(stream.playing)
        val track = JSONObject("""{"title":"Intro","positionMs":9001,"durationMs":9000}""").nowPlaying()!!
        assertEquals(9000L, track.positionMs)
    }

    @Test fun missingSignalStaysSilentAndLevelsStayBounded() {
        assertEquals(0, JSONObject().bands().size)
        val bands = JSONObject("""{"levels":[-1,0.25,null,2,"NaN"]}""").bands()
        assertArrayEquals(floatArrayOf(0f, .25f, 0f, 1f, 0f), bands, .0001f)
    }

    @org.junit.Test fun optionalVolume() {
        val j = org.json.JSONObject().put("title", "Water")
        org.junit.Assert.assertNull(j.nowPlaying()!!.volume)
        for (v in listOf(0,35,100)) org.junit.Assert.assertEquals(v,j.put("volume",v).nowPlaying()!!.volume)
        for (v in listOf(-1,101,2.5,"40")) org.junit.Assert.assertNull(j.put("volume",v).nowPlaying()!!.volume)
    }
}

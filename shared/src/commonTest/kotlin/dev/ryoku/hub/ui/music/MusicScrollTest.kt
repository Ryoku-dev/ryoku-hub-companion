package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MusicScrollTest {
    private val rain = MusicItem("rain", "「AMV」- The Rain", "Yuno AMVs", "", 195000, false, -1)
    private val love = MusicItem("love", "Want To Love (Just Raw Loop)", "Aloboi", "", 82000, false, -1)
    private val list = MusicItem("list", "Loop play", "", "", 0, true, 12)

    @Test fun currentSongKeepsItsPlaceInTheVisibleList() {
        val items = listOf(rain, love)
        val now = NowPlaying("love", love.title, love.artist, "", true, 19000, 82000)
        assertEquals(1, items.indexOfNow(now))
        assertEquals(0, items.indexOfNow(now.copy(id = "rain", title = rain.title, artist = rain.artist)))
        assertEquals(-1, items.indexOfNow(now.copy(id = "missing", title = "Other", artist = "Band")))
        assertEquals(-1, listOf(list).indexOfNow(now.copy(id = "list", title = list.title, artist = "")))
        assertEquals(-1, items.indexOfNow(null))
    }

    @Test fun followLoadsAnotherPageOnlyAfterSuccessfulAppend() {
        val now = NowPlaying(love.id, love.title, love.artist, "", true, 19000, 82000)
        val page = MusicState(items = listOf(rain), more = true, now = now)
        val current = page.items.indexOfNow(now)

        assertTrue(page.shouldLoadMoreForFollow(follow = true, current = current))
        assertFalse(page.copy(error = "Connection lost").shouldLoadMoreForFollow(follow = true, current = current))
    }
}

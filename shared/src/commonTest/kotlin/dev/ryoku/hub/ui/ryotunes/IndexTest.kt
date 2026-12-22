package dev.ryoku.hub.ui

import kotlin.test.*

class IndexTest {
    @Test fun progressUpdatesReuseTheIndexButLibraryChangesInvalidateIt() {
        val index = RyoIndex(data)
        assertTrue(index.matches(data.copy(loading = true, downloading = mapOf("1" to 25))))
        assertFalse(index.matches(data.copy(likes = emptySet())))
        assertFalse(index.matches(data.copy(tracks = data.tracks.drop(1))))
        assertFalse(index.matches(data.copy(recent = listOf("4","2","1"))))
    }

    private val first = RyoTrack("1","content://a","Sunday","Hana","Rain","A",trackNumber = 1,added = 2)
    private val second = first.copy(id = "2",title = "April",trackNumber = 2,added = 3)
    private val other = first.copy(id = "3",artist = "Rin",albumId = "B",folder = "Music/Acoustic")
    private val live = RyoTrack("radio:4","https://example.org","Radio",radio = true)
    private val data = RyoLibrary(listOf(second,first,other,live),likes = setOf("radio:4","2"),
        playlists = listOf(RyoPlaylist("p","Mix",listOf("1","radio:4","unknown","2"))),
        recent = listOf("radio:4","1","2"),plays = mapOf("1" to 7,"radio:4" to 2))

    @Test fun deviceGroupsExcludeStreamsAndKeepAlbumIdentityAndTrackOrder() {
        val index = RyoIndex(data)
        assertEquals(3,index.local.size)
        assertEquals(2,index.albums.size)
        assertEquals(listOf(first,second),index.albums.single { it.id == "A" }.songs)
        assertEquals(listOf(first,live,second),index.playlists.single().songs)
        assertEquals(live,index.recent.first())
        assertEquals(first,index.top.first())
        assertTrue(live in index.liked)
        assertEquals(second,index.newest.first())
    }

    @Test fun playlistSleevesUseDistinctAlbumsAndRespectTrackOrder() {
        val stream = live.copy(id = "online",art = "cover.jpg")
        val tracks = listOf(first,second,other,stream,stream.copy(id = "another"),live,first.copy(albumId = "C"))
        assertEquals(listOf(first,other,stream,live),playlistCovers(tracks))
        assertEquals(listOf(first),playlistCovers(listOf(first,second)))
        assertTrue(playlistCovers(emptyList()).isEmpty())
    }

    @Test fun termsMaySpanTagsAndSortingDoesNotChangePlaybackSource() {
        assertEquals(listOf(first),data.tracks.results("HANA sun",RyoOrder.Title))
        assertEquals(listOf(other),data.tracks.results("acoustic",RyoOrder.Latest))
        assertEquals(listOf(second,first),data.tracks.results("rain hana",RyoOrder.Title))
        assertEquals("1:01:02",ryoTime(3_662_000))
        assertEquals("0:00",ryoTime(-100))
    }

    @Test fun shrinkingListsNeverHideAnActiveFilter() {
        assertTrue(keepFilter("song",8,9))
        assertTrue(keepFilter("jazz",0,6))
        assertFalse(keepFilter("",5,6))
    }

    @Test fun openingAnExternalDestinationDismissesPlayerAndPlaylistMenus() {
        val sheets = RyoSheets()
        sheets.expanded = true
        sheets.naming = true
        sheets.adding = listOf(first)
        sheets.menu = other
        sheets.currentMenu = true
        sheets.reset()
        assertFalse(sheets.expanded || sheets.naming)
        assertNull(sheets.menu)
        assertFalse(sheets.currentMenu)
        assertNull(sheets.adding)
    }

    @Test fun musicReplacesTheHubNavigation() {
        assertEquals(listOf(Page.Home,Page.Ryoni,Page.RyoTunes),workspaces)
        assertEquals(listOf(Page.Home,Page.Files,Page.DesktopMusic,Page.Remote,Page.Kit),Page.entries.filter { it.hubTab })
        assertEquals(listOf("Listen","Search","Library","Downloads"),MusicTab.entries.map { it.name })
        assertFalse(Page.RyoTunes.hubTab)
    }
}

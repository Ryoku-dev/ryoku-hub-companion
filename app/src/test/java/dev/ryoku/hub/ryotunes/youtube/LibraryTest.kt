package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.ui.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private val artist = """{"runs":[{"text":"Sora","navigationEndpoint":{"browseEndpoint":{"browseId":"UCartist_1"}}}]}"""
    private val song = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"ABCDEFGHIJK"},
        "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Breeze"}]}}}]}}"""

    @Test fun defaultSearchIncludesTheTopArtistAndNestedSongResults() {
        val response = JSONObject("""{"contents":{"sectionListRenderer":{"contents":[
          {"musicCardShelfRenderer":{"title":$artist,"subtitle":{"simpleText":"Artist • 100 subscribers"},
             "contents":[$song]}},
          {"itemSectionRenderer":{"contents":[${song.replace("ABCDEFGHIJK","ABCDEFGHIJL")}]}},
          {"itemSectionRenderer":{"contents":[{"musicResponsiveListItemRenderer":{"title":$artist}}]}}
        ]}}}""")
        val page = parseCatalog(response)
        assertEquals("UCartist_1",page.top?.id)
        assertEquals("Sora",page.top?.title)
        assertEquals("100 subscribers",page.top?.subtitle)
        assertEquals(listOf("ABCDEFGHIJK","ABCDEFGHIJL"),page.songs.map { it.youtubeId })
        assertEquals("Sora",page.songs.first().artist)
        assertEquals("",page.songs.last().artist)
        assertTrue(page.shelves.isEmpty())
    }

    @Test fun aTypeLabelOrTimeIsNeverMistakenForAnArtist() {
        val row = JSONObject(song).getJSONObject("musicResponsiveListItemRenderer")
        row.put("subtitle",JSONObject("""{"runs":[{"text":"Song"},{"text":" • "},{"text":"3:56"}]}"""))
        val result = parseCatalog(JSONObject("""{"contents":[{"musicCardShelfRenderer":{"title":$artist,
            "contents":[{"musicResponsiveListItemRenderer":$row}]}}]}""")).songs.single()
        assertEquals("Sora",result.artist)
        assertEquals(236000L,result.durationMs)
    }

    @Test fun artistsCanBeIdentifiedFromAnInlineTitleLink() {
        val response = JSONObject("""{"contents":[{"musicShelfRenderer":{"contents":[
          {"musicResponsiveListItemRenderer":{"flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":$artist}}]}}
        ]}}]}""")
        val card = parseCatalog(response).shelves.single().cards.single()
        assertTrue(card.artist)
        assertEquals("Sora",card.title)
        assertEquals(YouTubeSection.Collection to card.id,youtubeRequest(YouTubeSection.Collection,card.id))
    }

    @Test fun desktopBatchesIncludeEveryPageOnceAndRejectACursorLoop() {
        val first = RyoTrack("a","","Song A")
        val second = RyoTrack("b","","Song B")
        val page = YouTubeLibrary(listOf(first),next = "next")
        val results = runBlocking {
            page.allSongs { if (it == "next") YouTubeLibrary(next = "last") else YouTubeLibrary(listOf(first,second)) }
        }
        assertEquals(listOf(first,second),results)
        assertThrows(IllegalStateException::class.java) { runBlocking { page.allSongs { page } } }
    }
}

package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.ui.*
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

    @Test fun likedVideosAndPlaylistEntriesUseTheVideoIdAndNeverThePrivateItemId() {
        val response = JSONObject("""{"items":[
          {"id":"ABCDEFGHIJK","snippet":{"title":"Morning","channelTitle":"Sora - Topic"},
            "contentDetails":{"duration":"PT1H2M3S"}},
          {"id":"hidden","snippet":{"title":"After dark","resourceId":{"videoId":"ABCDEFGHIJL"},
            "videoOwnerChannelTitle":"Mao"}},
          {"id":"bad/id","snippet":{"title":"Broken"}},
          {"id":"ABCDEFGHIJM","snippet":{"title":"Private video"}}
        ],"nextPageToken":"next"}""")
        val page = parseLibrary(response,false)
        assertEquals(listOf("ABCDEFGHIJK","ABCDEFGHIJL"),page.songs.map { it.youtubeId })
        assertEquals("Sora",page.songs.first().artist)
        assertEquals("Mao",page.songs.last().artist)
        assertEquals(3723000L,page.songs.first().durationMs)
        assertEquals("next",page.next)
    }

    @Test fun privatePlaylistsStayOnTheAuthenticatedApi() {
        val response = JSONObject("""{"items":[{"id":"PL123","snippet":{"title":"Late"},
            "contentDetails":{"itemCount":1}},{"id":"../bad","snippet":{"title":"Broken"}}]}""")
        val card = parseLibrary(response,true).playlists.single()
        val url = libraryUrl(Shelf.Playlists,card.id,"abc&redirect=bad")
        assertEquals("youtube.googleapis.com",url.host)
        assertEquals("/youtube/v3/playlistItems",url.path)
        assertTrue(url.query.contains("playlistId=PL123"))
        assertTrue(url.query.endsWith("pageToken=abc%26redirect%3Dbad"))
        assertThrows(IllegalStateException::class.java) { libraryUrl(Shelf.Playlists,"bad&x=y",null) }
    }

    @Test fun emptyDesktopLibraryHasNoNextPage() {
        assertEquals(YouTubeLibrary(),desktopLibrary(JSONObject("""{"items":null,"more":true}"""),0))
    }

    @Test fun desktopOffsetsCountUnplayableTracksAndIgnoreOpaqueBridgeIds() {
        val response = JSONObject("""{"items":[
          {"id":"opaque12345","kind":"track","title":"Other service"},
          {"id":"wrong","kind":"track","title":"Invalid song","youtubeId":"abc?x=1"},
          {"id":"opaque","kind":"track","title":"Morning","youtubeId":"ABCDEFGHIJK"},
          {"id":"list1","kind":"playlist","title":"Sources","count":2}
        ],"more":true}""")
        val page = desktopLibrary(response,10)
        assertEquals("14",page.next)
        assertEquals("ABCDEFGHIJK",page.songs.single().youtubeId)
        assertEquals("list1",page.playlists.single().id)
    }
}

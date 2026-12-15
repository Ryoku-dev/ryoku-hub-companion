package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.ryotunes.library.coverAddress
import dev.ryoku.hub.ryotunes.playback.*
import dev.ryoku.hub.ryotunes.shareText
import dev.ryoku.hub.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.EOFException

class YouTubeTest {
    private val id = "aB-1_234567"
    private val url = "https://music.youtube.com/watch?v=$id"
    private val row = """{"musicResponsiveListItemRenderer":{
        "playlistItemData":{"videoId":"$id"},
        "flexColumns":[
          {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Way home"}]}}},
          {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
            {"text":"Hana","navigationEndpoint":{"browseEndpoint":{"browseId":"UC1234"}}},
            {"text":" • "},{"text":"Morning","navigationEndpoint":{"browseEndpoint":{"browseId":"MPRE123"}}},
            {"text":" • "},{"text":"1:02:04"}]}}}
        ]}}"""

    @Test fun searchRowsHaveStableIdsAndIgnoreRecommendationsHiddenInMenus() {
        val response = """{"contents":{"musicShelfRenderer":{"contents":[$row,$row,
            ${row.replace(id,"bad/id")},{"menu":${row.replace(id,"abcdefghijk")}}]}}}"""
        val song = parseCatalog(JSONObject(response)).songs.single()
        assertEquals(id,song.youtubeId)
        assertEquals("Hana",song.artist)
        assertEquals("UC1234",song.artistId)
        assertEquals("MPRE123",song.albumId)
        assertEquals("Morning",song.album)
        assertEquals(3724000L,song.durationMs)
        assertTrue(song.online && song.playable())
        val saved = PlayQueue.decode(PlayQueue(listOf(song)).encode()).tracks.single()
        assertEquals(url,saved.uri)
        assertEquals("Way home — Hana\n$url",saved.copy(link = "https://private.invalid/").shareText())
        assertFalse(saved.copy(uri = "https://mismatch.example/").playable())
    }

    @Test fun browseAndRadioHaveDifferentRows() {
        val page = parseCatalog(JSONObject("""{"contents":[
          {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{
             "title":{"runs":[{"text":"Playlists"}]}}},"contents":[{"musicTwoRowItemRenderer":{
             "title":{"runs":[{"text":"Evening"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"VLabc"}}}}]}},
          {"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"Late"}]},
             "longBylineText":{"runs":[{"text":"Tom"}]},"lengthText":{"runs":[{"text":"3:21"}]}}}]}"""))
        assertEquals("Playlists",page.shelves.single().title)
        assertEquals("Evening",page.shelves.single().cards.single().title)
        assertEquals(201000L,page.songs.single().durationMs)
        assertEquals("Tom",page.songs.single().artist)
    }

    @Test fun acceptsOnlyKnownYouTubeLinksAndArtwork() {
        assertEquals(YouTubeSection.Radio to id,youtubeLink("$url&si=123"))
        assertEquals(YouTubeSection.Radio to id,youtubeLink("https://youtu.be/$id?t=12"))
        assertEquals(YouTubeSection.Collection to "VLPLabc",youtubeLink("https://www.youtube.com/playlist?list=PLabc"))
        assertNull(youtubeLink("https://music.youtube.com.example/watch?v=$id"))
        assertNull(youtubeLink("https://user@youtu.be/$id"))
        assertNull(youtubeLink("https://youtu.be/!"))
        assertEquals("https://yt3.googleusercontent.com/abc=w544-h544-l90-rj",
            coverAddress("https://yt3.googleusercontent.com/abc=w120-h120-l90-rj",900).toString())
        assertNull(coverAddress("https://yt3.googleusercontent.com.evil.test/abc",320))
    }

    @Test fun linksNeverFallThroughToTextSearch() {
        val songs = YouTubeSection.Songs
        for (value in listOf("https://example.invalid/path?x=1","https://youtu.be/bad",
            "example.org/share?id=1","content://media/12","Title https://example.invalid/song","https://bad url")) {
            assertThrows(InvalidYouTubeLink::class.java) { youtubeRequest(songs,value) }
        }
        assertEquals(songs to "AC/DC",youtubeRequest(songs," AC/DC "))
        assertEquals(songs to "Bach: Suite 1",youtubeRequest(songs,"Bach: Suite 1"))
        assertEquals(YouTubeSection.Radio to id,youtubeRequest(songs,"$url&si=123"))
        assertEquals(YouTubeSection.Collection to "VLPLabc",
            youtubeRequest(songs,"https://www.youtube.com/playlist?list=PLabc"))
    }

    @Test fun phoneShareUsesOnlyTheYouTubeId() {
        assertEquals(url,sharedYouTubeLink("https://youtu.be/$id?si=ignored"))
        assertEquals("https://music.youtube.com/playlist?list=PLabc",
            sharedYouTubeLink("https://www.youtube.com/playlist?list=PLabc&feature=share"))
        assertNull(sharedYouTubeLink("https://example.org/watch?v=$id"))
        assertNull(sharedYouTubeLink("$url second link"))
        assertNull(sharedYouTubeLink("title only"))
    }

    @Test fun unavailableOrProtectedSongsNeverProduceStreams() {
        val audio = "https://r1.googlevideo.com/videoplayback?x=1"
        val response = """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[
            {"mimeType":"video/mp4","url":"$audio","contentLength":"36","bitrate":2000},
            {"mimeType":"audio/mp4","itag":140,"url":"$audio","contentLength":"10000"}]}}"""
        assertEquals(PlaybackStream(audio,10000),JSONObject(response).audioStream())
        assertNull(JSONObject(response.replace("OK","LOGIN_REQUIRED")).audioStream())
        assertNull(JSONObject(response.replace("r1.googlevideo.com","example.org")).audioStream())
        assertNull(JSONObject(response.replace("\"itag\":140","\"drmFamilies\":[\"widevine\"]")).audioStream())
        assertNull(JSONObject(response.replace("https:","http:")).audioStream())
    }

    @Test fun largeAudioAndSeeksUseBoundedRangesThroughTheLastByte() {
        val size = 1_650_125L
        var remaining = streamLength(size,1024,-1)
        val requests = mutableListOf<Long>()
        while (remaining > 0) {
            val range = nextRange(remaining)
            assertTrue(range in 1..1_048_576L)
            requests.add(range)
            remaining -= range
        }
        assertEquals(size - 1024,requests.sum())
        assertEquals(10L,streamLength(size,size - 10,100))
        assertEquals(0L,streamLength(size,size,-1))
        assertThrows(EOFException::class.java) { streamLength(size,size+1,-1) }
    }
}

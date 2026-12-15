package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.ryotunes.playback.PlayQueue
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class CatalogDetailsTest {
    private fun videoRow(id: String, length: String) = """{"musicResponsiveListItemRenderer":{
        "videoId":"$id","title":{"simpleText":"Late night edit"},
        "subtitle":{"runs":[{"text":"Video"},{"text":" • "},{"text":"Remixer"},{"text":"$length"}]}
    }}"""

    @Test fun albumKeepsOfficialVideosWithDurationInMobileColumns() {
        fun row(id:String,time:String) = """{"musicResponsiveListItemRenderer":{
            "playlistItemData":{"videoId":"$id"},
            "navigationEndpoint":{"watchEndpoint":{"watchEndpointMusicSupportedConfigs":{
                "watchEndpointMusicConfig":{"musicVideoType":"MUSIC_VIDEO_TYPE_OMV"}}}},
            "flexColumns":[
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Album track"}]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"67M plays"}]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$time"}]}}}
            ]
        }}"""
        val page = parseCatalog(JSONObject("""{"contents":[${row("yWeuUwpEQfs","2:17")},${row("abcdefghi12","30:01")}]}"""))
        val track = page.songs.single()
        assertEquals("yWeuUwpEQfs",track.youtubeId)
        assertEquals(137000L,track.durationMs)
    }

    @Test fun includesUnofficialVideosUpToThirtyMinutes() {
        val page = parseCatalog(JSONObject("""{"contents":[${videoRow("abcde123456","30:00")},
            ${videoRow("abcde123457","30:01")},${videoRow("abcde123458","1:00:00")}]}"""))
        val track = page.songs.single()
        assertEquals("Remixer",track.artist)
        assertTrue(track.video)
        assertEquals(1_800_000L,track.durationMs)
        val saved = PlayQueue.decode(PlayQueue(listOf(track)).encode()).tracks.single()
        assertTrue(saved.video)
        assertEquals("abcde123456",saved.videoId)
    }

    @Test fun findAlbumInTheMenuOrAnAlternateColumnEvenWithASubtitle() {
        val menu = """{"menuRenderer":{"items":[{"menuNavigationItemRenderer":{
            "icon":{"iconType":"ALBUM"},"text":{"simpleText":"Go to album"},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"MPRE123"}}}}]}}"""
        fun row(endpoint: String) = parseCatalog(JSONObject("""{"contents":{"musicResponsiveListItemRenderer":{
            "videoId":"abcde123456","title":{"simpleText":"Yellow"},"subtitle":{"runs":[{"text":"Coldplay"}]},
            "menu":$menu,"flexColumns":[{},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
                {"text":"Coldplay"},{"text":" • "},{"text":"Parachutes"$endpoint},{"text":" • "},{"text":"4:27"}]}}}]
        }}}""")).songs.single()
        assertEquals("Parachutes",row("").album)
        assertEquals("MPRE123",row("").albumId)
        val alternate = row(""","navigationEndpoint":{"browseEndpoint":{"browseId":"VLOLAK123"}}""")
        assertEquals("Parachutes",alternate.album)
        assertEquals("VLOLAK123",alternate.albumId)
    }

    @Test fun albumUsesItsOwnCoverAndChannelInsteadOfVideoThumbnail() {
        val header = """{"musicResponsiveHeaderRenderer":{
            "title":{"simpleText":"Stardust"},"subtitle":{"simpleText":"Album • 2020"},
            "straplineTextOne":{"runs":[{"text":"Night","navigationEndpoint":{"browseEndpoint":{"browseId":"UC1234"}}}]},
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
              {"url":"https://lh3.googleusercontent.com/cover","width":512}]}}}
        }}"""
        val track = parseCatalog(JSONObject("""{"contents":{"twoColumnBrowseResultsRenderer":{
            "tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$header]}}}}],
            "secondaryContents":{"musicResponsiveListItemRenderer":{"videoId":"abcde123456",
                "title":{"simpleText":"Rain"},"thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/frame"}]}}}
        }}}""")).songs.single()
        assertEquals("Stardust",track.album)
        assertEquals("Night",track.artist)
        assertEquals("UC1234",track.artistId)
        assertEquals("https://lh3.googleusercontent.com/cover",track.art)
    }

    @Test fun importAndDownloadFollowContinuationAndDeduplicate() = runBlocking {
        val cursor = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"more"}}}}"""
        val row = videoRow("abcdefghijk","4:01")
        val first = parseCatalog(JSONObject("""{"contents":[$row,$cursor]}"""))
        val next = parseCatalog(JSONObject("""{"onResponseReceivedActions":[{"appendContinuationItemsAction":{
            "continuationItems":[$row,${videoRow("abcde123456","3:00")}]}}]}"""))
        val songs = allSongs(first) { assertEquals("more",it); next }
        assertEquals(listOf("abcdefghijk","abcde123456"),songs.map { it.youtubeId })
        assertTrue(runCatching { allSongs(first) { first } }.exceptionOrNull() is IOException)
        assertTrue(runCatching { allSongs(first) { YouTubePage() } }.exceptionOrNull() is IOException)
    }

    @Test fun playlistLinksAcceptWatchAndShortLinksWithoutOpeningArbitraryUrls() {
        val id = "VLPL_ab-123"
        assertEquals(id,playlistId("https://music.youtube.com/playlist?list=PL_ab-123&si=123"))
        assertEquals(id,playlistId("https://www.youtube.com/watch?v=abcdefghijk&list=PL_ab-123"))
        assertEquals(id,playlistId("https://youtu.be/abcdefghijk?list=PL_ab-123"))
        assertNull(playlistId("https://youtu.be/abcdefghijk"))
        assertNull(playlistId("https://youtube.com.example.org/playlist?list=PL_ab-123"))
        assertNull(playlistId("https://youtube.com/playlist?list=PL/invalid"))
    }

    @Test fun emptyChartsFallBackToAnAvailablePlaylistInAnotherShelf() = runBlocking {
        val charts = YouTubePage(shelves = listOf(YouTubeShelf("Charts",listOf(YouTubeCard("VLdaily","Daily Top","","")))))
        val holiday = YouTubeCard("VLholiday","Holidays","","")
        val hits = YouTubeCard("VLhits","Hits","","")
        val home = YouTubePage(shelves = listOf(YouTubeShelf("Holiday",listOf(holiday)),YouTubeShelf("Hits",listOf(hits))))
        val visited = mutableListOf<String>()
        val page = homeFeed(charts,home) {
            visited.add(it)
            if (it == hits.id) YouTubePage(listOf(RyoTrack("1","url","Song"))) else YouTubePage()
        }
        assertEquals(listOf("VLdaily","VLholiday","VLhits"),visited)
        assertEquals("Hits",page.heading)
        assertEquals("Song",page.songs.single().title)
        assertEquals(3,page.shelves.size)
    }

    @Test fun allSearchPrioritizesSongsWithoutHidingUnofficialVideos() {
        val video = RyoTrack("video","url","Remix",video = true)
        val song = RyoTrack("audio","url","Original")
        assertEquals(listOf(song,video),songFirst(listOf(video,song),emptyList()))
        assertEquals(listOf(song,video),songFirst(listOf(video),listOf(song,video)))
    }

    @Test fun explicitVideoKeepsItsIdAndRespectsTheDurationLimit() = runBlocking {
        val track = RyoTrack("youtube:abcde123456","url","Song",video = true,videoId = "</script>")
        assertEquals("abcde123456",track.videoForPlayback { error("already a video") })
        assertNull(track.copy(durationMs = 1_800_001L).videoForPlayback { error("too long") })
        assertNull(track.copy(id = "local").videoForPlayback { error("local song") })
    }

    @Test fun preferAMatchingVideoOverAThumbnailFromTheAlbumVersion() = runBlocking {
        val track = RyoTrack("youtube:abcde123456","url","Song","Artist",art = "https://i.ytimg.com/vi/abcde123456/hqdefault.jpg")
        val clip = track.copy(id = "youtube:other123456",video = true,durationMs = 120_000L)
        assertEquals("other123456",track.videoForPlayback { listOf(clip) })
        assertEquals("abcde123456",track.videoForPlayback { emptyList() })
        assertNull(track.copy(art = "").videoForPlayback { listOf(clip.copy(artist = "Unrelated")) })
    }
}

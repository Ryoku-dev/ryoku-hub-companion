package dev.ryoku.hub.ui

import kotlin.test.*

class QuickDialTest {
    private val tracks = List(40) { i ->
        val id = "abcde" + i.toString().padStart(6,'0')
        RyoTrack("youtube:$id","https://music.youtube.com/watch?v=$id","Track $i")
    }

    @Test fun threePagesBlendPersonalHistoryWithFeedWithoutRepeats() {
        val preview = RyoTrack("desktop","ryoku-preview:file","Remote")
        val library = RyoLibrary(tracks + preview,recent = listOf(preview.id,tracks[5].id),
            likes = setOf(tracks[7].id),plays = mapOf(tracks[6].id to 19))
        val result = quickDial(RyoIndex(library),tracks)
        assertEquals(27,result.distinctBy { it.id }.size)
        assertEquals(listOf(tracks[5],tracks[6],tracks[7],tracks[0]),result.take(4))
        assertFalse(preview in result)
        val updated = library.copy(recent = listOf(tracks[8].id))
        assertEquals(tracks[8],quickDial(RyoIndex(updated),tracks).first())
        assertTrue(quickDial(RyoIndex(RyoLibrary()),emptyList()).isEmpty())
    }

    @Test fun radioUsesTheLibraryWhenChartsHaveNoSongs() {
        val library = RyoLibrary(listOf(tracks[1]),likes = setOf(tracks[1].id))
        assertEquals(tracks[1],dialSeed(RyoIndex(library),emptyList()))
        assertEquals(tracks[1],dialSeed(RyoIndex(library),tracks))
        assertNull(dialSeed(RyoIndex(RyoLibrary()),emptyList()))
    }

    @Test fun lateRecommendationsDoNotReplaceOrReorderVisibleTargets() {
        val first = tracks.take(9)
        val full = fillDial(first,tracks.reversed())
        assertEquals(first,full.take(9))
        assertEquals(27,full.size)
        assertEquals(full,fillDial(full,tracks))
    }

    @Test fun albumArtAndCreditsFollowTheRecordingButLeaveThePlayingSourceAlone() {
        val song = tracks[0].copy(title = "Night - Rain (Official Video)",artist = "NightVEVO",
            art = "https://i.ytimg.com/vi/frame",durationMs = 200_000,video = true,videoId = tracks[0].youtubeId.orEmpty())
        val album = tracks[1].copy(title = "Rain",artist = "Night",album = "Moon",albumId = "MPRE123",
            artistId = "UC1234",art = "https://lh3.googleusercontent.com/cover")
        assertEquals(song,album.matchingVideo(listOf(song.copy(artist = "Cover artist"),song.copy(durationMs = 1_800_001L),song)))
        val updated = song.withCredits(listOf(album))
        assertEquals(album.art,updated.art)
        assertEquals(album.artistId,updated.artistId)
        assertEquals(album.albumId,updated.albumId)
        assertEquals(song.uri,updated.uri)
        assertEquals(song.videoId,updated.videoId)
        assertEquals(song,song.withCredits(listOf(album.copy(artist = "Somebody else"),album.copy(title = "Rain (Remix)"))))
    }

    @Test fun queueExcludesLocalPreviewSavedAndPendingTracks() {
        val saved = tracks[0].copy(uri = "content://audio/1")
        val library = RyoLibrary(listOf(saved),pending = listOf(tracks[1]),downloading = mapOf(tracks[2].id to 1))
        val preview = tracks[4].copy(uri = "ryoku-preview:file")
        assertEquals(saved,RyoIndex(library).preferSaved(tracks[0]))
        assertEquals(tracks[1],RyoIndex(library).preferSaved(tracks[1]))
        assertTrue(saved.downloaded)
        assertFalse(saved.online)
        assertEquals(listOf(tracks[3]),library.toDownload(tracks.take(4) + tracks[3] + preview +
            RyoTrack("local","content://audio/2","Local")))
    }
}

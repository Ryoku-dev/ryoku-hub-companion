package dev.ryoku.hub.ui

import kotlin.test.*

class FailedDownloadTest {
    private val song = RyoTrack("youtube:ABCDEFGHIJK","https://music.youtube.com/watch?v=ABCDEFGHIJK","Sky",videoId = "ABCDEFGHIJK")

    @Test fun downloadAllTakesAFailedSongAgainButNotOneStillWaiting() {
        assertEquals(emptyList(),RyoLibrary(pending = listOf(song)).toDownload(listOf(song)))
        assertEquals(listOf(song),RyoLibrary(pending = listOf(song),failed = mapOf(song.id to "No room")).toDownload(listOf(song)))
    }
}

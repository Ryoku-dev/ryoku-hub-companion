package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ryotunes.playback.PlayQueue
import dev.ryoku.hub.ryotunes.playback.playable
import dev.ryoku.hub.ui.RyoTrack
import org.junit.Assert.*
import org.junit.Test

class SongDownloadsTest {
    private val url = "https://music.youtube.com/watch?v=ABCDEFGHIJK"
    private val song = RyoTrack("youtube:ABCDEFGHIJK",url,"Sky",artistId = "UC1234",video = true,videoId = "ABCDEFGHIJK")
    private val copy = song.copy(uri = "content://media/external/audio/media/28",original = "m4a")

    @Test fun aBatchKeepsOrderAndSkipsDuplicatesInvalidSourcesRadioAndSavedSongs() {
        val original = RyoTrack("audius:ab2","https://api.audius.co/v1/tracks/ab2/stream","Sea",original = "mp3")
        val unknown = original.copy(id = "audius:ab3",original = "")
        val radio = RyoTrack("radio:1","https://radio.example/stream","Radio",radio = true)
        val invalid = song.copy(id = "youtube:ABCDEFGHIJL")
        val list = listOf(song,song.copy(title = "Sky again"),radio,invalid,original,unknown)
        assertEquals(listOf(song,original),downloadSelection(list,emptySet()))
        assertEquals(listOf(original),downloadSelection(list,setOf(song.id)))
        assertTrue(downloadSelection(listOf(copy),emptySet()).isEmpty())
    }

    @Test fun downloadedMusicKeepsArtistAndVideoMetadataWhilePlayingTheLocalSource() {
        assertTrue(copy.playable() && copy.downloaded && !copy.online)
        assertTrue(copy.copy(uri = "content://media/external_primary/audio/media/28").playable())
        assertFalse(copy.copy(uri = copy.uri + "?a=b").playable())
        assertFalse(copy.copy(uri = "content://untrusted/audio/28").playable())
        assertFalse(copy.copy(uri = "content://media/external/images/media/28").playable())
        val queue = PlayQueue(listOf(song)).offline(listOf(copy))
        assertEquals(copy, PlayQueue.decode(queue.encode()).tracks.single())
    }
}

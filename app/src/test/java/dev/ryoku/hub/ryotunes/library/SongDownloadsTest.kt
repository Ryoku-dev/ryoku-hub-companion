package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ryotunes.playback.PlayQueue
import dev.ryoku.hub.ryotunes.playback.playable
import dev.ryoku.hub.ryotunes.playback.toTrackJson
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SongDownloadsTest {
    private val url = "https://music.youtube.com/watch?v=ABCDEFGHIJK"
    private val song = RyoTrack("youtube:ABCDEFGHIJK",url,"Sky",artistId = "UC1234",video = true,videoId = "ABCDEFGHIJK")
    private val copy = song.copy(uri = "content://media/external/audio/media/28",original = "m4a")

    @Test fun playlistDownloadsKeepTheLocalFileWhenFillingInMissingAlbumCredits() = runBlocking {
        val restored = copy.downloadCredits { section, query ->
            when (section) {
                YouTubeSection.Songs -> YouTubePage(listOf(song.copy(albumId = "MPRE123")))
                YouTubeSection.Collection -> {
                    assertEquals("MPRE123",query)
                    YouTubePage(heading = "Horizons")
                }
                else -> error("Unexpected lookup")
            }
        }
        assertEquals(copy.copy(album = "Horizons",albumId = "MPRE123"),restored)
        assertEquals(restored,restored.downloadCredits { _,_ -> fail("Already has an album"); YouTubePage() })
        assertEquals(copy,copy.downloadCredits { _,_ -> error("Offline") })
        assertEquals(copy,copy.downloadCredits { _,_ -> YouTubePage(listOf(song.copy(id = "youtube:01234567890",album = "Wrong"))) })
    }

    @Test fun removingDownloadsKeepsStreamableLikesAndPlaylists() {
        val records = LibraryRecords().create("Songs",listOf(copy.id)).like(copy.id).remember(listOf(copy))
        val library = LibraryRecords.decode(records.encode()).publish(RyoLibrary(),emptyList())
        assertEquals(url,library.tracks.single().uri)
        assertFalse(library.tracks.single().downloaded)
        assertEquals(copy.id,library.likes.single())
        assertEquals(copy.id,library.playlists.single().tracks.single())
        val original = RyoTrack("audius:ab2","content://downloads/all_downloads/1","Sea",original = "mp3")
        val favorite = LibraryRecords().like(original.id).remember(listOf(original))
        assertEquals("https://api.audius.co/v1/tracks/ab2/stream?app_name=RyokuHub",favorite.online.single().uri)
        assertTrue(LibraryRecords().like("audius:../bad").remember(listOf(original.copy(id = "audius:../bad"))).online.isEmpty())
    }

    @Test fun storedFileMustMatchTheRequestedTrackAndExactMediaUri() {
        val row = copy.toTrackJson().put("bytes",100)
        assertTrue(row.matchesFile(copy))
        assertFalse(row.matchesFile(copy.copy(uri = copy.uri + "1")))
        assertFalse(row.matchesFile(copy.copy(id = "youtube:01234567890")))
        assertFalse(row.matchesFile(song))
    }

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

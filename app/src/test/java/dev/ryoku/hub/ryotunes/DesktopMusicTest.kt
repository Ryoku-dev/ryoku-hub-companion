package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.link.pending
import dev.ryoku.hub.ryotunes.library.desktopPage
import dev.ryoku.hub.ryotunes.playback.playable
import dev.ryoku.hub.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DesktopMusicTest {
    private val key = "cab1".repeat(8)

    @Test fun continueUsesOnlyTheSelectedVideoAndPlaybackPosition() {
        val track = RyoTrack("youtube:abc123_DEF-","https://example.org/untrusted","Night dance","Artist")
        val request = track.handoffBody(13570)
        assertEquals("abc123_DEF-",request.getString("youtubeId"))
        assertEquals(13570L,request.getLong("positionMs"))
        assertFalse(request.toString().contains("untrusted"))
        assertFalse(track.copy(id = "youtube:../playlist").canContinue)
        assertFalse(track.copy(id = "audio:1").canContinue)
        assertFalse(track.copy(id = "ryoku:/home/song").canContinue)
    }

    @Test fun onlySafeAudioCopiesCanBeSavedAndPlayedOffline() {
        val page = JSONObject("""{"items":[
            {"title":"Song","artist":"Band","copyId":"$key","extension":".opus","bytes":200},
            {"title":"Bad path","copyId":"../song","extension":".wav","bytes":200},
            {"title":"Bad format","copyId":"$key","extension":".apk","bytes":200},
            {"title":"Too large","copyId":"$key","extension":".opus","bytes":134217729}
        ],"more":true}""").desktopPage(40)
        assertEquals(44,page.next)
        val remote = page.items.single().track
        assertFalse(remote.downloaded)
        assertFalse(remote.playable())
        val saved = remote.copy(uri = "content://media/external/audio/media/10")
        assertTrue(saved.downloaded)
        assertTrue(saved.playable())
        assertFalse(saved.online)
        val request = saved.handoffBody(2345)
        assertEquals(key,request.getString("copyId"))
        assertFalse(request.has("youtubeId"))
        assertFalse(request.has("uri"))
    }

    @Test fun incomingStreamIsAnOfferWithNoAudioPayload() {
        fun offers(video: String) = JSONObject("""{"inbox":[{"id":"$key","name":"RyoTunes","size":0,
            "tune":{"title":"Song","youtubeId":"$video","positionMs":7150}}]}""").pending()
        val track = offers("abc123_DEF-").single().tune!!
        assertEquals("abc123_DEF-",track.youtubeId)
        assertEquals(7150L,track.positionMs)
        assertTrue(offers("../playlist").isEmpty())
    }

    @Test fun previewRequiresThePairedComputerAndExactCopyReference() {
        val pc = "ef19".repeat(8)
        val track = RyoTrack("ryoku:$key","ryoku-preview://$pc/$key","Song","Band")
        assertTrue(track.playable())
        assertTrue(track.isDesktopPreview)
        assertFalse(track.copy(id = "ryoku:$pc").playable())
        assertFalse(track.copy(id = "youtube:abc123_DEF-").playable())
        for (bad in listOf("https://pc/$key","ryoku-preview://pc/$key","ryoku-preview://$pc/../$key",
            "ryoku-preview://$pc/$key?token=bad","ryoku-preview://$pc/$key#fragment")) {
            assertFalse(bad,track.copy(uri = bad).playable())
        }
    }

    @Test fun libraryKeepsDesktopOnlyEntriesAndPaginatesUsingAllRows() {
        val shelf = JSONObject("""{"items":[
            {"kind":"track","id":"a","title":"Local","youtubeId":"LOCAL:music"},
            {"kind":"track","id":"b","title":"Shared","artist":"Artist","youtubeId":"q0fxW7hK38s"},
            {"kind":"playlist","id":"c","title":"Mix","youtubeId":"q0fxW7hK38s"}
        ],"more":true}""").syncedShelf(35)
        assertEquals(38,shelf.next)
        assertNull(shelf.items[0].playable)
        assertEquals("q0fxW7hK38s",shelf.items[1].playable?.youtubeId)
        assertTrue(shelf.items[1].playable!!.playable())
        assertTrue(shelf.items[2].entry.playlist)
        assertNull(shelf.items[2].playable)
    }

    @Test fun playingADesktopPreviewDoesNotDisableItsDownloadButton() {
        val track = RyoTrack("ryoku:$key","ryoku-preview://$key/$key","Song","Band")
        val history = dev.ryoku.hub.ryotunes.library.LibraryRecords().played(track.id).remember(listOf(track))
        val before = history.publish(RyoLibrary(),emptyList())
        assertEquals(track,before.tracks.single())
        assertFalse(before.hasSavedCopy(track.id))
        val saved = track.copy(uri = "content://media/external/audio/media/10")
        assertTrue(history.publish(before,listOf(saved)).hasSavedCopy(track.id))
    }

    @Test fun downloadsStopOnRepeatedCursor() {
        val shelf = DesktopShelf(emptyList(),2)
        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { shelf.collectPlayable { shelf } }
        }
    }
}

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
}

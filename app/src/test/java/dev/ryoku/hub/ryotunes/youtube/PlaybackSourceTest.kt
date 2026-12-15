package dev.ryoku.hub.ryotunes.youtube

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException

class PlaybackSourceTest {
    private val url = "https://music.youtube.com/watch?v=ABCDEFGHIJK"
    private fun stream(size: Int = 2000, itag: Int = 140) = JSONObject("""{
        "playabilityStatus":{"status":"OK"},"streamingData":{"expiresInSeconds":"120","adaptiveFormats":[
        {"mimeType":"audio/mp4","itag":$itag,"url":"https://r1.googlevideo.com/videoplayback?public=1","contentLength":"$size"}]}}""")

    @Test fun repeatedSeeksReuseTheUrlUntilItExpires() {
        var calls = 0
        var now = 100L
        val resolver = SongResolver({ now }) { _,_ -> calls++; stream() }
        val first = resolver.resolve(url)
        repeat(40) { now += 250; assertSame(first,resolver.resolve(url)) }
        assertEquals(1,calls)
        now += 120_000
        assertNotSame(first,resolver.resolve(url))
        assertEquals(2,calls)
    }

    @Test fun temporaryFailureSwitchesClientAndNeverStitchesDifferentEncodings() {
        val tried = mutableListOf<MusicClient>()
        val resolver = SongResolver { _,client ->
            tried.add(client)
            when (tried.size) {
                1 -> throw IOException()
                3 -> stream(size = 2200)
                4 -> stream(itag = 139)
                else -> stream()
            }
        }
        val first = resolver.resolve(url)
        assertEquals(2,tried.distinct().size)
        val refreshed = resolver.resolve(url,first)
        assertEquals(2000L,refreshed.size)
        assertEquals(140,refreshed.itag)
        assertNotEquals(tried[1],tried[2])
        assertSame(refreshed,resolver.resolve(url))
    }

    @Test fun cancellationAndPrivateTracksDoNotStartARetryLoop() {
        var attempts = 0
        val denied = SongResolver { _,_ ->
            attempts++
            JSONObject("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
        }
        assertThrows(SongUnavailable::class.java) { denied.resolve(url) }
        assertEquals(1,attempts)
        val interrupted = SongResolver { _,_ -> attempts++; throw InterruptedIOException() }
        assertThrows(InterruptedIOException::class.java) { interrupted.resolve(url) }
        assertEquals(2,attempts)
        assertThrows(SongUnavailable::class.java) { denied.resolve("https://example.org/video") }
        assertEquals(2,attempts)
    }
}

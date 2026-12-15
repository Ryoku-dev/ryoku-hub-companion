package dev.ryoku.hub.ryotunes.youtube

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException

class VideoStreamTest {
    private val id = "aB-1_234567"
    private val endpoint = "https://r1.googlevideo.com/videoplayback"
    private val audio = """{"mimeType":"audio/mp4","itag":140,"url":"$endpoint?audio","contentLength":"2200"}"""
    private fun picture(height: Int, itag: Int, codec: String = "avc1.4D401F") = """
        {"height":$height,"itag":$itag,"mimeType":"video/mp4; codecs=\"$codec\"",
         "url":"$endpoint?$itag","contentLength":"8000"}"""
    private val hd = picture(720,136)
    private val sd = picture(480,135)
    private val muxed = picture(360,18,"avc1.42001E, mp4a.40.2")
    private fun response(formats: String, combined: String = "", seconds: Int = 1800) = JSONObject("""{
        "playabilityStatus":{"status":"OK"},"videoDetails":{"videoId":"$id","lengthSeconds":"$seconds"},
        "streamingData":{"adaptiveFormats":[$formats],"formats":[$combined]}}""")

    @Test fun switchingToVideoReusesThePlayingTracksStreamsUntilExpiry() {
        var clock = 0L
        var calls = 0
        val resolver = SongResolver({ clock }) { _,_ -> calls++; response("$hd,$audio") }
        val song = resolver.resolve("https://music.youtube.com/watch?v=$id")
        val clip = checkNotNull(resolver.cachedVideo(id))
        assertSame(song,clip.sound)
        assertEquals(136,clip.picture.itag)
        assertEquals(1,calls)
        assertNull(resolver.cachedVideo("other123456"))
        clock = 901_000L
        assertNull(resolver.cachedVideo(id))
        val long = SongResolver { _,_ -> response("$hd,$audio",seconds = 1801) }
        long.resolve("https://music.youtube.com/watch?v=$id")
        assertNull(long.cachedVideo(id))
    }

    @Test fun nativePlaybackPicksAnAndroidCompatiblePairAndCapsResolution() {
        val selected = resolveVideo(id) { _,_ -> response("$sd,$hd,${picture(1080,137)},$audio",muxed) }
        assertEquals(136,selected.picture.itag)
        assertEquals(140,selected.sound?.itag)
        val fallback = resolveVideo(id) { _,_ -> response("${picture(720,398,"av01")},$sd,$audio") }
        assertEquals(135,fallback.picture.itag)
    }

    @Test fun noSeparateAudioUsesTheCombinedFormatAndNeverReturnsASilentTrack() {
        val selected = resolveVideo(id) { _,_ -> response(hd,muxed) }
        assertEquals(18,selected.picture.itag)
        assertNull(selected.sound)
        assertThrows(IOException::class.java) { resolveVideo(id) { _,_ -> response(hd,sd) } }
    }

    @Test fun muxedFormatsWithoutLengthNeedAWorkingRangeRequest() {
        val data = response("",muxed)
        data.getJSONObject("streamingData").getJSONArray("formats").getJSONObject(0).remove("contentLength")
        val selected = resolveVideo(id,rangeSize = { url ->
            assertEquals("$endpoint?18",url)
            123456L
        }) { _,_ -> data }
        assertEquals(123456L,selected.picture.size)
        var calls = 0
        assertThrows(IOException::class.java) {
            resolveVideo(id,rangeSize = { calls++; throw SongUnavailable() }) { _,_ -> data }
        }
        assertEquals(1,calls)
    }

    @Test fun restrictedOrUnverifiedVideosStopBeforeTryingOtherClients() {
        var calls = 0
        assertThrows(IOException::class.java) { resolveVideo("bad ID") { _,_ -> calls++; response("$hd,$audio") } }
        assertEquals(0,calls)
        for (status in listOf("LOGIN_REQUIRED","AGE_CHECK_REQUIRED","CONTENT_CHECK_REQUIRED","UNPLAYABLE")) {
            assertThrows(IOException::class.java) {
                resolveVideo(id) { _,_ ->
                    calls++
                    JSONObject("""{"playabilityStatus":{"status":"$status"}}""")
                }
            }
            assertEquals(1,calls)
            calls = 0
        }
        for ((key,value) in listOf("isPrivate" to true,"isLive" to true,"isLiveContent" to true,"videoId" to "other",
                "lengthSeconds" to 0,"lengthSeconds" to 1801)) {
            val data = response("$hd,$audio")
            data.getJSONObject("videoDetails").put(key,value)
            assertThrows(IOException::class.java) { resolveVideo(id) { _,_ -> calls++; data } }
            assertEquals(1,calls)
            calls = 0
        }
    }

    @Test fun stopAndReportWhenYouTubeRequiresConfirmation() {
        var calls = 0
        val error = assertThrows(SongUnavailable::class.java) {
            resolveVideo(id) { _,_ ->
                calls++
                JSONObject("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
            }
        }
        assertTrue(error.requiresConfirmation)
        assertEquals(1,calls)
    }

    @Test fun protectedAndOffSiteStreamsAreIgnored() {
        for (invalid in listOf(hd.replace(endpoint,"http://r1.googlevideo.com/videoplayback"),
                hd.replace(endpoint,"https://r1.googlevideo.com.evil.example/videoplayback"),
                hd.replace("url","signatureCipher"),hd.replace("8000","0"),
                hd.replace("{","{\"drmFamilies\":[\"WIDEVINE\"],"))) {
            assertThrows(IOException::class.java) { resolveVideo(id) { _,_ -> response("$invalid,$audio") } }
        }
    }

    @Test fun staleSourcesMustKeepTheirExactEncodingAndLengthEvenIfHigherQualityIsAvailable() {
        val first = resolveVideo(id) { _,_ -> response("$sd,$audio") }
        val clients = mutableListOf<MusicClient>()
        val renewed = resolveVideo(id,first.picture) { _,client ->
            clients += client
            when (clients.size) {
                1 -> response("$hd,$audio")
                2 -> response("${sd.replace("8000","8001")},$audio")
                else -> response("$hd,${sd.replace("?135","?fresh")},$audio")
            }
        }
        assertEquals(3,clients.size)
        assertNotEquals(first.picture.client,clients.first())
        assertTrue(first.picture.sameFormat(renewed.picture))
        assertEquals("$endpoint?fresh",renewed.picture.uri)
        assertThrows(IOException::class.java) { resolveVideo(id,first.picture) { _,_ -> response("$hd,$audio") } }
    }

    @Test fun transientFailuresCanSwitchClientsButCancellationStopsImmediately() {
        var calls = 0
        val selected = resolveVideo(id) { _,_ ->
            if (++calls == 1) throw IOException()
            response("$hd,$audio")
        }
        assertEquals(2,calls)
        assertEquals(MusicClient.entries[1],selected.picture.client)
        assertEquals(selected.picture.client,selected.sound?.client)
        assertThrows(InterruptedIOException::class.java) {
            resolveVideo(id) { _,_ -> calls++; throw InterruptedIOException() }
        }
        assertEquals(3,calls)
    }
}

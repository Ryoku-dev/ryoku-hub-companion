package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.ui.RyoSource
import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    @Test fun discoverStationsByNameOrGenreThroughWorkingMirrors() {
        val urls = radioUrls("Jazz & Pop",null)
        assertTrue(urls.first().startsWith("https://all.api.radio-browser.info/"))
        assertTrue(urls.all { it.endsWith("&name=Jazz+%26+Pop") })
        assertFalse(urls.any { "nl1." in it || "at1." in it })
        assertTrue(radioUrls("","lofi").all { it.endsWith("&tag=lofi") })
    }

    @Test fun onlyPublicStreamableTracksCanBeQueued() {
        val rows = """{"data":[
            {"id":"abc","title":" A ","user":{"name":"B"},"duration":38,"is_streamable":true},
            {"id":"abc","title":"A","is_streamable":true},
            {"id":"paid","title":"Paid","is_streamable":true,"is_stream_gated":true},
            {"id":"private","title":"Private","is_streamable":true,"is_unlisted":true},
            {"id":"../bad","title":"Bad id","is_streamable":true},
            {"id":"no","title":"Not streamable","is_streamable":false}
        ]}"""
        val track = parseDiscovery(RyoSource.Audius,rows).single()
        assertEquals("audius:abc",track.id)
        assertEquals("A",track.title)
        assertEquals("B",track.artist)
        assertEquals(38_000L,track.durationMs)
        assertTrue(track.online && !track.radio)
        assertTrue(track.uri.startsWith("https://api.audius.co/v1/tracks/abc/stream?"))
    }

    @Test fun radioNeedsAValidSecureStream() {
        val rows = """[
            {"stationuuid":"one","name":"Live","url_resolved":"http://insecure","url":"https://fm.example/live"},
            {"stationuuid":"two","name":"Broken","url":"http://fm.example"},
            {"stationuuid":"three","name":"Private","url":"https://a:b@fm.example"},
            {"stationuuid":"four","name":"Local","url":"content://audio"}
        ]"""
        val track = parseDiscovery(RyoSource.Radio,rows).single()
        assertEquals("https://fm.example/live",track.uri)
        assertTrue(track.radio && track.online)
    }
}

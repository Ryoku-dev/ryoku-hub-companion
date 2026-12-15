package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.ui.RyoTrack
import org.junit.Assert.*
import org.junit.Test

class MusicShareTest {
    private val local = RyoTrack("audio:1","content://media/1","Sun","Hana",folder = "/storage/Music")
    private val song = RyoTrack("audius:xyz","https://api.audius.co/v1/tracks/xyz/stream",
        "Sun","Hana",link = "/hana/sun")

    @Test fun sharesCanonicalAudiusPageWithoutStreamOrDownloadUris() {
        val share = "Sun — Hana\nhttps://audius.co/hana/sun"
        assertEquals(share,song.shareText())
        assertEquals(share,song.copy(uri = "content://downloads/3",link = "https://audius.co/hana/sun").shareText())
        for (link in listOf("","//other.org/track","https://other.org/track","/hana/../secret","/hana/sun?key=secret"))
            assertEquals("Sun — Hana",song.copy(link = link).shareText())
    }

    @Test fun excludesSensitiveOrLocalStationLinks() {
        val radio = RyoTrack("radio:station","https://station.example.org:8443/live","Radio",radio = true)
        assertEquals("Radio\nhttps://station.example.org:8443/live",radio.shareText())
        for (link in listOf("http://station.example.org","https://user:pass@station.example.org",
            "https://192.168.0.1/live","https://server.local/","https://station.example.org/live?token=private"))
            assertEquals("Radio",radio.copy(uri = link).shareText())
    }

    @Test fun playlistTextIncludesOnlyDisplayNamesAndPublicUrls() {
        val result = musicListText("Road trip",listOf(local, song, local.copy(title = "/storage/Music/secret.mp3",
            artist = "content://provider/123")))
        assertEquals("Road trip\n1. Sun — Hana\n2. Sun — Hana\nhttps://audius.co/hana/sun\n3. RyoTunes",result)
        val large = musicListText("All",List(8000) { song })
        assertTrue(large.length < 32768)
        assertTrue(large.endsWith(" more"))
    }
}

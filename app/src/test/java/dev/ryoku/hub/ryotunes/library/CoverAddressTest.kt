package dev.ryoku.hub.ryotunes.library

import org.junit.Assert.*
import org.junit.Test

class CoverAddressTest {
    private val path = "/content/abcdefghijklmnopqrstuvwxyz/1000x1000.jpg"

    @Test fun usesSmallerArtWhenBrowsing() {
        val url = "https://node.example.org$path"
        assertEquals(url.replace("1000x1000", "480x480"), coverAddress(url, 320).toString())
        assertEquals(url, coverAddress(url, 1024).toString())
    }

    @Test fun rejectsLocalFilesCredentialsAndNonArtworkTargets() {
        val hosts = listOf("content://media", "http://example.org", "file:///", "https://192.168.1.2",
            "https://localhost", "https://user@example.org", "https://example.org:8080")
        for (host in hosts) assertNull(coverAddress(host + path, 320))
        assertNull(coverAddress("https://host.example.org/admin", 320))
        assertNull(coverAddress("https://host.example.org$path?url=elsewhere", 320))
    }
}

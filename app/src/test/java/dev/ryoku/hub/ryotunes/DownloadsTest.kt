package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.ryotunes.library.*
import dev.ryoku.hub.ryotunes.playback.*
import dev.ryoku.hub.ui.*
import org.junit.Assert.*
import org.junit.Test

class DownloadsTest {
    private val row = """{"id":"test","is_streamable":true,"title":"../A/B","user":{"name":"Artist"},
        "is_downloadable":true,"is_download_gated":false,"is_original_available":true,"orig_filename":"A.MP3"}"""

    private fun decode(json: String) = parseDiscovery(RyoSource.Audius,"""{"data":[$json]}""").single()

    @Test fun originalRequiresAllArtistPermissionsAndAnAudioFile() {
        val song = decode(row)
        assertEquals("https://api.audius.co/v1/tracks/test/download?app_name=RyokuHub",song.originalUrl())
        assertFalse(song.audioName().contains('/'))
        assertTrue(song.audioName().endsWith(".mp3"))
        for (flag in listOf("is_downloadable","is_original_available","is_download_gated")) {
            assertNull(decode(row.replace(flag,"missing")).originalUrl())
        }
        assertNull(decode(row.replace("false","true")).originalUrl())
        assertNull(decode(row.replace("MP3","APK")).originalUrl())
        assertNull(song.copy(id = "audius:../b").originalUrl())
        assertNull(song.copy(radio = true).originalUrl())
    }

    @Test fun localCopyReplacesTheStreamInPlaylistsAndRestoredQueues() {
        val online = decode(row)
        val file = online.copy(uri = "content://downloads/all_downloads/1")
        val other = online.copy(id = "audius:two")
        val records = LibraryRecords().create("Mixed",listOf(online.id)).like(online.id).remember(listOf(online))
        val library = records.publish(RyoLibrary(),listOf(file))
        assertEquals(listOf(file),library.tracks)
        assertTrue(file.id in library.likes)
        assertEquals(file.id,library.playlists.single().tracks.single())
        assertFalse(file.online)
        assertTrue(file.playable())
        val queue = PlayQueue(listOf(online,other),listOf(1,0)).offline(listOf(file))
        assertEquals(listOf(other,file),PlayQueue.decode(queue.encode()).visible)
    }
}

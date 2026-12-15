package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ui.RyoLibrary
import dev.ryoku.hub.ui.RyoTrack
import org.junit.Assert.*
import org.junit.Test

class LibraryRecordsTest {
    private val song = RyoTrack("audio:7", "content://media/external/audio/media/7", "Frost")
    private val station = RyoTrack("radio:1", "https://example.org/fm", "FM", radio = true)
    private val stream = RyoTrack("audius:test", "https://example.org/song", "Cloud", durationMs = 9000)

    @Test fun missingMediaHidesWithoutErasingAndReturnsWithPermission() {
        val saved = LibraryRecords().like(song.id).played(song.id)
            .create("  Night  ", listOf(song.id, song.id))
        val hidden = saved.publish(RyoLibrary(), emptyList())
        assertTrue(hidden.likes.isEmpty() && hidden.recent.isEmpty() && hidden.plays.isEmpty())
        assertTrue(hidden.playlists.single().tracks.isEmpty())
        val restored = LibraryRecords.decode(saved.encode()).publish(hidden, listOf(song))
        assertEquals(setOf(song.id), restored.likes)
        assertEquals("Night", restored.playlists.single().name)
        assertEquals(listOf(song.id), restored.playlists.single().tracks)
        assertEquals(listOf(song.id), restored.recent)
        assertEquals(1, restored.plays[song.id])
    }

    @Test fun onlineSongsSurviveRestartsAndRetainPlaybackType() {
        val saved = LibraryRecords().played(station.id).like(stream.id)
            .create("Road", listOf(stream.id, station.id)).remember(listOf(station, stream, station))
        val loaded = LibraryRecords.decode(saved.encode())
        assertEquals(saved, loaded)
        val library = loaded.publish(RyoLibrary(), emptyList())
        assertEquals(listOf(station, stream), library.tracks)
        assertEquals(listOf(stream.id, station.id), library.playlists.single().tracks)
        assertEquals(listOf(station.id), library.recent)
        assertEquals(setOf(stream.id), library.likes)
    }

    @Test fun forgottenPlaylistEntriesNoLongerKeepOrphanedStreams() {
        val saved = LibraryRecords().create("   ", emptyList()).create("Mix", listOf(stream.id))
            .remember(listOf(stream))
        val id = saved.playlists.single().id
        val renamed = saved.edit(id) { copy(name = "After dark") }.remember(emptyList())
        assertEquals("After dark", renamed.playlists.single().name)
        assertEquals(listOf(stream), renamed.online)
        val removed = renamed.edit(id) { null }.remember(emptyList())
        assertTrue(removed.playlists.isEmpty() && removed.online.isEmpty())
    }

    @Test fun recentIsBoundedDistinctAndIndependentOfCount() {
        var record = LibraryRecords()
        repeat(103) { record = record.played(it.toString()) }
        record = record.played("7").played("7")
        assertEquals(100, record.recent.size)
        assertEquals(listOf("7", "102"), record.recent.take(2))
        assertEquals(1, record.recent.count { it == "7" })
        assertEquals(3, record.plays["7"])
        assertEquals(1, record.plays["0"])
    }

    @Test fun untrustedOnlineSchemesAreNeverRestored() {
        val records = LibraryRecords().played(station.id)
        val targets = listOf("content://media/external/audio/media/7", "http://example.org", "https://x@y.org")
        for (uri in targets) {
            val invalid = station.copy(uri = uri)
            assertTrue(records.remember(listOf(invalid)).online.isEmpty())
            assertTrue(LibraryRecords.decode(records.copy(online = listOf(invalid)).encode()).online.isEmpty())
        }
    }
}

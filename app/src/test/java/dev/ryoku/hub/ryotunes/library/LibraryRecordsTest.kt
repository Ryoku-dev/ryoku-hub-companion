package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ui.RyoLibrary
import dev.ryoku.hub.ui.RyoTrack
import org.junit.Assert.*
import org.junit.Test

class LibraryRecordsTest {
    @Test fun exclusionsRespectPathAndVolumeBoundaries() {
        val excluded = setOf("primary:Music/A")
        assertTrue(hiddenFolder("primary:Music/A", excluded))
        assertTrue(hiddenFolder("primary:Music/A/B", excluded))
        for (folder in listOf("primary:Music/AB", "sd:Music/A", "")) assertFalse(hiddenFolder(folder, excluded))
        assertFalse(hiddenFolder("primary:Music/A", emptySet()))
        assertTrue(hiddenFolder("primary:Music/A", setOf("primary:")))
        assertFalse(hiddenFolder("primary-sd:Music/A", setOf("primary:")))
        assertFalse(hiddenFolder("primary:Music/A:other", setOf("primary:Music/A:")))
    }

    @Test fun externalStorageRowsMustBeDirectChildrenOnTheSameVolume() {
        assertEquals("primary:Music/A", storageChild("primary:Music", "PRIMARY:Music/A"))
        assertEquals("primary:Music", storageChild("primary:", "primary:Music"))
        for (child in listOf("SD:Music/A", "primary:Music", "primary:Music/A/B", "primary:Musician/A",
            "primary:Music/../A", "primary:/Music/A", "primary:Music\\A", "raw:/tmp/x", "primary:Music/")) {
            assertTrue(child, runCatching { storageChild("primary:Music", child) }.isFailure)
        }
    }

    @Test fun resolveOnlyUnambiguousLocalNamesInPlaylistOrder() {
        val a = song.copy(folder = "primary:Music/A")
        val b = song.copy(id = "audio:9", folder = "sd:Music/BA")
        val files = mapOf("track.mp3" to listOf(a, b))
        assertEquals(listOf(b, a), resolveM3u(listOf("Music/BA/track.mp3", "A/track.mp3"), files))
        for (path in listOf("track.mp3", "missing.mp3", "C/track.mp3")) {
            assertTrue(runCatching { resolveM3u(listOf("A/track.mp3", path), files) }.isFailure)
        }
    }

    @Test fun folderScansRefreshImportedPlaylistsAndPreserveRenames() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
        val other = "content://com.android.externalstorage.documents/tree/primary%3AOther"
        val idA = scannedPlaylistId(tree, "primary:Music/A/list.m3u")
        val idB = scannedPlaylistId(tree, "primary:Music/B/list.m3u")
        val idOther = scannedPlaylistId(other, "primary:Other/list.m3u")
        val saved = LibraryRecords().create("Mine", listOf("user"))
            .scanTree(tree, listOf(ScannedPlaylist(idA, "List", listOf("old")),
                ScannedPlaylist(idB, "B", listOf("b"))), emptySet())
            .scanTree(other, listOf(ScannedPlaylist(idOther, "Other", listOf("o"))), emptySet())
            .edit(idA) { copy(name = "Custom") }
            .scanTree(tree, listOf(ScannedPlaylist(idA, "List", listOf("new", "new"))), emptySet())
        assertEquals(listOf("Mine", "Custom", "Other"), saved.playlists.map { it.name })
        assertEquals(listOf("new"), saved.playlists[1].tracks)
        val ignored = saved.scanTree(tree, listOf(ScannedPlaylist(idA, "List", listOf("new")),
            ScannedPlaylist(idB, "B", listOf("b"))), setOf(idB))
        assertTrue(ignored.playlists.none { it.id == idB })
        val forgotten = saved.forgetTree(tree)
        assertTrue(forgotten.playlists.none { it.id.startsWith(playlistTreePrefix(tree)) })
        assertEquals(listOf("Mine", "Other"), forgotten.playlists.map { it.name })
    }

    @Test fun folderPlaylistsResolveBesideAndBelowTheirFolder() {
        val a = song.copy(id = "audio:1", folder = "primary:Music/A")
        val b = song.copy(id = "audio:2", folder = "primary:Music/A/sub")
        val files = mapOf("A/one.mp3" to a, "A/sub/two.mp3" to b)
        assertEquals(listOf(a, b), resolveFolderM3u(listOf("one.mp3", "sub/two.mp3"), "A", files))
        assertEquals(listOf(b, a), resolveFolderM3u(listOf("two.mp3", "A/one.mp3"), "A/sub", files))
        assertTrue(resolveFolderM3u(listOf("missing.mp3"), "A", files).isEmpty())
    }

    @Test fun exclusionsHideSongsButKeepSavedMembership() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
        val id = scannedPlaylistId(tree, "primary:Music/list.m3u")
        val records = LibraryRecords().like(song.id).create("A", listOf(song.id))
            .scanTree(tree, listOf(ScannedPlaylist(id, "From folder", listOf(song.id))), emptySet())
        val hidden = records.publish(RyoLibrary(), emptyList(), setOf(song.id))
        assertEquals(listOf("A", "From folder"), hidden.playlists.map { it.name })
        assertTrue(hidden.playlists.all { it.tracks.isEmpty() })
        val restored = LibraryRecords.decode(records.encode()).publish(hidden, listOf(song))
        assertEquals(records.playlists, restored.playlists)
        assertEquals(setOf(song.id), restored.likes)
    }

    @Test fun legacyFolderPlaylistsAreDroppedWhenDecoded() {
        val legacy = """{"playlists":[{"id":"tree:1","name":"Old folder","tracks":["audio:7"]}]}"""
        assertTrue(LibraryRecords.decode(legacy).playlists.isEmpty())
    }

    @Test fun interchange() {
        val names = listOf("one.m4a", "Café/雪.mp3")
        assertEquals(names, readM3u(writeM3u(names)))
        assertEquals(names, readM3u("\uFEFF#EXTM3U\r\n#EXTINF:1,A\r\n./one.m4a\nCafé\\雪.mp3".encodeToByteArray()))
        for (s in listOf("", "../x", "A/../x", "A//x", "/tmp/x", "C:\\music", "content://x", "https://x", "x\u0000y", "\u0000x",
            "#ext-x-targetduration:5\nx", "x\n".repeat(5001))) {
            assertTrue(runCatching { readM3u(s.encodeToByteArray()) }.isFailure)
        }
        assertTrue(runCatching { readM3u(byteArrayOf(-1)) }.isFailure)
        assertTrue(runCatching { readM3u(ByteArray(12 * 1024 * 1024 + 1)) }.isFailure)
        assertTrue(runCatching { writeM3u(listOf("one.mp3\ntwo.mp3")) }.isFailure)
    }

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

package dev.ryoku.hub.music

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.file.Files

class TuneCacheTest {
    @get:Rule val temp = TemporaryFolder()
    private val id = "0a".repeat(16)

    @Test fun validatesPrivateNonEmptyFileBoundToOneTransfer() {
        val songs = TuneCache(temp.root)
        assertThrows(IllegalArgumentException::class.java) { songs.target("../private") }
        val file = songs.target(id)
        file.createNewFile()
        assertFalse(songs.accepts(file, id))
        file.writeText("sample")
        assertTrue(songs.accepts(file, id))
        assertFalse(songs.accepts(file, "ef".repeat(16)))
        RandomAccessFile(file, "rw").use { it.setLength(128L * 1024 * 1024 + 1) }
        assertFalse(songs.accepts(file, id))
    }

    @Test fun duplicateDownloadsDoNotOverwriteEachOtherOrFollowSymlinks() {
        val songs = TuneCache(temp.root)
        val first = songs.target(id).apply { writeText("playing") }
        val duplicate = songs.target(id).apply { writeText("new") }
        songs.discard(duplicate)
        assertEquals("playing", first.readText())
        val outside = temp.newFile().apply { writeText("untouched") }
        Files.createSymbolicLink(duplicate.toPath(), outside.toPath())
        assertFalse(songs.accepts(duplicate, id))
        assertFalse(songs.accepts(outside, id))
        songs.clear()
        assertFalse(first.exists())
        assertEquals("untouched", outside.readText())
    }
}

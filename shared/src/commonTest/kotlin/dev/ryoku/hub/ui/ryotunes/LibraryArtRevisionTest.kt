package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertSame

class LibraryArtRevisionTest {
    @Test fun queuedArtworkUsesNewRevisionOnlyForTheSameSource() {
        val queued = RyoTrack("audio:7", "content://media/7", "Frost", artRevision = 1)
        val updated = queued.copy(artRevision = 2)
        assertSame(updated, RyoIndex(RyoLibrary(listOf(updated))).artTrack(queued))
        val different = updated.copy(uri = "content://media/8")
        assertSame(queued, RyoIndex(RyoLibrary(listOf(different))).artTrack(queued))
        assertSame(queued, RyoIndex(RyoLibrary()).artTrack(queued))
    }
}

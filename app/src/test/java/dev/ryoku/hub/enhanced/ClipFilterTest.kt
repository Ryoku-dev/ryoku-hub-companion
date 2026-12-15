package dev.ryoku.hub.enhanced

import dev.ryoku.hub.enhanced.ClipFilter.Event
import dev.ryoku.hub.link.MAX_CLIP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ClipFilterTest {
    @Test fun ignoresCurrentContentsAndClassifierCallbacks() {
        val filter = ClipFilter(12) { true }
        assertSame(Event.Ignore, filter.change(12, false, false) { error("Existing clip") })
        val event = filter.change(13, false, false) { "Blue" }
        assertEquals("Blue", (event as Event.Text).value)
        assertSame(Event.Ignore, filter.change(13, false, false) { error("Duplicate clip") })
    }

    @Test fun checksHubLockBeforeAndAfterReadingInTheWorker() {
        var unlocked = false
        val filter = ClipFilter(null) { unlocked }
        assertSame(Event.Protect, filter.change(1, false, false) { error("Locked") })
        unlocked = true
        assertSame(Event.Protect, filter.change(2, false, false) {
            unlocked = false
            "Locked while reading"
        })
        unlocked = true
        assertSame(Event.Ignore, filter.change(2, false, false) { error("Old copy") })
        assertEquals("New", (filter.change(3, false, false) { "New" } as Event.Text).value)
    }

    @Test fun neverReadsProtectedOrSelfWrittenClips() {
        val filter = ClipFilter(null) { true }
        assertSame(Event.Protect, filter.change(1, true, false) { error("Protected") })
        assertSame(Event.Ignore, filter.change(2, false, true) { error("Echo") })
        assertSame(Event.Protect, filter.change(null, false, false) { error("Cleared") })
    }

    @Test fun blocksUnusableTextPairingInvitationsAndOversizedUtf8() {
        val filter = ClipFilter(null) { true }
        listOf(null, "  ", "  RyokuHub://pair", "鹿".repeat(MAX_CLIP / 3 + 1)).forEachIndexed { i, text ->
            assertSame(Event.Protect, filter.change(i.toLong(), false, false) { text })
        }
        val limit = "a".repeat(MAX_CLIP)
        assertEquals(limit, (filter.change(9, false, false) { limit } as Event.Text).value)
    }
}

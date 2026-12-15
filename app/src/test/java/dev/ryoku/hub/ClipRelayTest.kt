package dev.ryoku.hub

import org.junit.Assert.*
import org.junit.Test

class ClipRelayTest {
    @Test fun firstObservationAndReconnectNeverPasteOldContent() {
        val r = ClipRelay()
        assertNull(r.changed("old"))
        assertNull(r.changed("old"))
        val move = r.changed("new")!!
        r.suspendSync()
        assertFalse(r.receive(move,"late response"))
        assertNull(r.changed("new"))
        assertNull(r.changed(""))
        assertNull(r.changed("next"))
    }

    @Test fun localChangeWinsOverInFlightReadAndNoEcho() {
        val r = ClipRelay()
        r.changed("one")
        val old = r.changed("two")!!
        val upload = r.local("hello")!!
        assertTrue(r.current(upload))
        assertFalse(r.receive(old,"outdated"))
        assertFalse(r.receive(r.changed("three")!!,"hello"))
        assertTrue(r.receive(r.changed("four")!!,"world"))
        assertNull(r.local("world"))
    }

    @Test fun protectCancelsReadsAndRejectsInvitesAndOversizedText() {
        val r = ClipRelay()
        r.changed("one")
        val a = r.changed("two")!!
        r.protect()
        assertFalse(r.receive(a,"test"))
        assertNull(r.changed("three"))
        assertNull(r.local(" ryokuhub://pair"))
        assertNull(r.local("家".repeat(100000)))
        assertNotNull(r.local("regular"))
    }
}

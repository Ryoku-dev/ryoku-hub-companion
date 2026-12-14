package dev.ryoku.hub

import dev.ryoku.hub.ClipChanges.Move.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipChangesTest {
    @Test fun initialAndConflictingCopiesStayLocal() {
        val c = ClipChanges()
        assertEquals(None, c.observe("a","b",0))
        assertEquals(None, c.observe("different","changed",200))
        assertEquals(None, c.observe("different","changed",500))
        assertEquals(Receive, c.observe("different","other",600))
        assertEquals(None, c.observe("other","other",700))
        assertEquals(Send, c.observe("desk","other",1500))
    }

    @Test fun expireAfterTwoMinutesAndResetOnPeerChange() {
        val c = ClipChanges()
        c.observe("a",null,0)
        assertEquals(None,c.observe("later",null,120000))
        c.reset()
        assertEquals(None,c.observe("new","computer",120100))
        assertEquals(None,c.observe(null,"computer",120200))
    }
}

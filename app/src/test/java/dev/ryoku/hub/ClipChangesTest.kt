package dev.ryoku.hub

import dev.ryoku.hub.ClipChanges.Move.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipChangesTest {
    @Test fun onlyOneReadForANewCopy() {
        val c = ClipChanges()
        repeat(20) { assertEquals(None,c.observe(42,"desk",it.toLong())) }
        assertEquals(Send,c.observe(43,"desk",21))
        repeat(20) { assertEquals(None,c.observe(43,"desk",22L+it)) }
    }

    @Test fun conflictClearAndLocalEchoDoNotSend() {
        val c = ClipChanges()
        assertEquals(None,c.observe(1,"a",0))
        assertEquals(None,c.observe(2,"b",100))
        assertEquals(None,c.observe(0,"b",200))
        assertEquals(Receive,c.observe(0,"other",300))
        c.observe(3,"other",301)
        assertEquals(None,c.observe(3,"other",400))
        assertEquals(Send,c.observe(4,"other",500))
        c.observe(4,"new",501)
        assertEquals(None,c.observe(4,"new",600))
    }

    @Test fun expireAfterTwoMinutesAndResetOnPeerChange() {
        val c = ClipChanges()
        c.observe(1,null,0)
        assertEquals(None,c.observe(2,null,120000))
        c.reset()
        assertEquals(None,c.observe(3,"computer",120100))
    }
}

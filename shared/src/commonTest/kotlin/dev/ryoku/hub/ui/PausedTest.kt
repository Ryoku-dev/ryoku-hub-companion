package dev.ryoku.hub.ui

import kotlin.test.*

class PausedTest {
    private val off = Desktop("desktop",Design.Material,true,"",false,false,false,
        0,false,-1,"","",false,emptyList(),false,false,"LAN",null,null,"")

    @Test fun aLockedComputerIsNamedAsTheReason() {
        val locked = off.copy(locked = true)
        assertEquals("desktop is locked",controlsPaused(locked).first)
        assertTrue(controlsPaused(locked).second.startsWith("Unlock it"))
        assertTrue("Allow controls while locked" in controlsPaused(locked).second)
        assertEquals("desktop is locked",trackpadOff(locked).first)
        assertTrue("Unlock desktop" in trackpadOff(locked).second)
        assertEquals("Computer locked",trackpadHint(locked))
    }

    @Test fun aSwitchThatIsOffKeepsItsOwnWords() {
        assertEquals("Controls paused",controlsPaused(off).first)
        assertEquals("Allow trackpad and keyboard",trackpadOff(off).first)
        assertEquals("Set up access",trackpadHint(off))
        assertEquals("Mouse & keyboard",trackpadHint(off.copy(input = true)))
    }
}

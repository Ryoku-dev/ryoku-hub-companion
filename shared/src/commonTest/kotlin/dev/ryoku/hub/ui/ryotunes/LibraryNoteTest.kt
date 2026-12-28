package dev.ryoku.hub.ui

import kotlin.test.*

class LibraryNoteTest {
    @Test fun aComputerThatIsOffIsNotBlamedOnAccess() {
        assertEquals("desktop is not reachable",libraryNote("desktop",false,false))
    }

    @Test fun accessIsNamedOnlyWhenTheComputerAnswers() {
        assertTrue("RyoTunes library" in libraryNote("desktop",true,false)!!)
        assertNull(libraryNote("desktop",true,true))
        assertFalse("Turn on" in libraryNote("desktop",null,false)!!)
    }

    @Test fun aLockedComputerIsNotBlamedOnAccess() {
        assertEquals("desktop is locked",libraryNote("desktop",true,false,locked = true))
        assertNull(libraryNote("desktop",true,true,locked = true))
    }

    @Test fun aComputerThatRemovedThePhoneDidAnswer() {
        assertEquals("This computer removed your phone. Pair it again.",libraryNote("desktop",false,false,removed = true))
    }

    @Test fun theMusicPageAndTheDownloadsShelfSayLockedToo() {
        val off=Desktop("desktop",Design.Material,true,"",false,false,false,
            0,false,-1,"","",false,emptyList(),false,false,"LAN",null,null,"")
        val locked=off.copy(locked = true)
        assertEquals("desktop is locked" to "",libraryOff(locked))
        assertEquals("desktop is locked",downloadsNote(locked))
        assertTrue("RyoTunes library" in libraryOff(off).second)
        assertEquals("Turn on Super + K → Phone → Access → Share → RyoTunes library.",downloadsNote(off))
        assertEquals("Turn on Super + K → Phone → Access → Share → Files.",downloadsNote(off.copy(music = true)))
        assertNull(downloadsNote(off.copy(music = true,files = true)))
    }
}

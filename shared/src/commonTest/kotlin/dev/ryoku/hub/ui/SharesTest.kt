package dev.ryoku.hub.ui

import kotlin.test.*

class SharesTest {
    private val share = KeptShare("1","a","desktop","https://example.org",false,"2h",PendingState.Waiting)

    @Test fun aKeptShareSaysWhoItWaitsForAndHowLong() {
        assertEquals("Waiting for desktop · 2h",keptLine(share))
        assertFalse(share.stuck)
    }

    @Test fun aShareInDoubtOrRefusedSaysSoInsteadOfWaiting() {
        val doubt = share.copy(state = PendingState.Unsure)
        assertEquals("desktop may have this already.",keptLine(doubt))
        assertTrue(doubt.stuck)
        assertEquals("No room",keptLine(share.copy(state = PendingState.Failed,reason = "No room")))
    }

    @Test fun aComputerThatAnswersButDoesNotAllowSharingIsNotCalledSilent() {
        val there = Desktop("desktop",Design.Material,true,"",false,false,false,
            0,false,-1,"","",false,emptyList(),false,false,"LAN",null,null,"")
        assertTrue("allows sharing" in keptSentence("desktop",there,true))
        assertTrue("allows sharing" in keptSentence("desktop",there.copy(clipboard = true),false))
        assertTrue("when it answers" in keptSentence("desktop",null,true))
        assertTrue("is unlocked" in keptSentence("desktop",there.copy(locked = true),true))
    }

    @Test fun aComputerThatRemovedThisPhoneIsNotWaitedFor() {
        assertEquals("Kept on this phone. It goes when desktop is paired again.",
            keptSentence("desktop",null,true,removed = true))
    }
}

package dev.ryoku.hub.ui

import kotlin.test.*

class ThreadActionsTest {
    // A thread with no access of its own follows a setting this phone is never told, which may be full.
    @Test fun anExistingThreadOnTheDefaultSaysWhatThatMayDo() {
        assertEquals("Uses the access set in Ryoni. It may run commands without asking.",threadAccessNote(Access.Default))
        assertEquals(accessNote(Access.Ask),threadAccessNote(Access.Ask))
    }

    private fun thread(state:String) = ThreadItem("1","Topic","a",state,"","","")

    @Test fun aRowAndItsPageOfferOneListInOneOrder() {
        assertEquals(listOf("rename","access","settle","snooze","delete"),thread("idle").moves(2))
        assertEquals(listOf("rename","access","settle","wake","delete"),thread("snoozed").moves(2))
        assertEquals(listOf("rename","access","reopen","delete"),thread("settled").moves(2))
        assertEquals(listOf("rename","access","snooze","delete"),thread("working").moves(2))
        assertEquals(listOf("rename","access","delete"),thread("attention").moves(2))
    }

    @Test fun anOlderDesktopIsNotOfferedWhatItCannotDo() {
        assertEquals(listOf("rename","settle","snooze"),thread("idle").moves(1))
    }

    @Test fun aBrokenTurnSendsItsWordsAgainOrGoesOn() {
        fun chat(error:String,busy:Boolean=false,vararg turns:Turn) = Transcript(turns.toList(),busy,"","",false,
            emptyList(),false,ProgressInfo(error=error))
        val asked=Turn("1",true,"Fix the timer","")
        val half=Turn("2",false,"I changed one file","")
        assertEquals("Fix the timer",chat("No key",turns=arrayOf(asked)).again())
        assertEquals("Continue",chat("No key",turns=arrayOf(asked,half)).again())
        assertEquals("Continue",chat("No key",turns=arrayOf(asked.copy(text="a".repeat(24001)))).again())
        assertNull(chat("",turns=arrayOf(asked)).again())
        assertNull(chat("No key",true,asked).again())
        assertNull(chat("No key").again())
    }

    @Test fun shorteningIsOfferedPastSeventyPercent() {
        assertFalse(ProgressInfo(used=70,limit=100).filling())
        assertTrue(ProgressInfo(used=71,limit=100).filling())
        assertFalse(ProgressInfo(used=71).filling())
    }

    @Test fun aRunningThreadKeepsItsNameItsAccessAndItsPlace() {
        for (state in listOf("working","attention")) for (move in listOf("rename","access","delete"))
            assertTrue(thread(state).holds(move),"$state $move")
        assertFalse(thread("working").holds("snooze"))
        assertFalse(thread("idle").holds("delete"))
    }

    // The bridge writes "▧ name" above the words of a turn with a picture; sent again that is only a
    // line of text, so the chat, which still holds the picture, is told to go on.
    @Test fun aPictureTurnIsNotSentAgainAsItsName() {
        val chat=Transcript(listOf(Turn("1",true,"▧ shot.png\nWhat is wrong here?","")),false,"","",false,
            emptyList(),false,ProgressInfo(error="No key"))
        assertEquals("Continue",chat.again())
    }

    @Test fun aRequestOnThePageTakesSnoozeAway() {
        assertFalse("snooze" in thread("idle").asOpen(false,true).moves(2))
        assertFalse("snooze" in thread("working").asOpen(true,true).moves(2))
        assertEquals("working",thread("idle").asOpen(true,false).state)
        assertEquals("snoozed",thread("snoozed").asOpen(true,true).state)
    }

    @Test fun aNameOverTheLimitIsSaidNotCut() {
        assertEquals("",renameFault("x".repeat(120)+"  "))
        assertEquals("Use up to 120 characters.",renameFault("x".repeat(121)))
    }
}

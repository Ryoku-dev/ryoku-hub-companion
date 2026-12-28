package dev.ryoku.hub.ui

import kotlin.test.*

class NewTaskTest {
    private val projects=listOf(Project("local","No project",true),Project("p","atlas",false))
    private val engines=listOf(EngineChoice("m","codex","gpt",true,listOf("low","high"),"low"),
        EngineChoice("n","omp","mini",false))

    private fun NewChoice.on(version:Int=2,approvals:Boolean=true,list:List<EngineChoice>?=engines) =
        fitted(projects,list,version,approvals)

    @Test fun aRememberedChoiceThatIsStillThereStays() {
        val kept=NewChoice("p","m","gpt","high",Access.Full)
        assertEquals(kept,kept.on())
    }

    @Test fun whatIsGoneFallsBackToTheDefault() {
        assertEquals("local",NewChoice("removed").on().project)
        assertEquals("local",NewChoice().on().project)
        assertEquals(NewChoice("local"),NewChoice("local","old","Old model","high").on())
        // The model is there and no longer offers that effort.
        assertEquals("",NewChoice("p","n","mini","high").on().effort)
    }

    @Test fun aListThatHasNotComeKeepsTheChosenModel() {
        val kept=NewChoice("p","m","gpt","high")
        assertEquals(kept,kept.on(list=null))
        assertEquals(kept,kept.on(list=emptyList()))
    }

    @Test fun aComputerShowsAndSendsOnlyWhatItCanTake() {
        val asked=NewChoice("p","m","gpt","high",Access.Ask)
        assertEquals(NewChoice("p","m","gpt"),asked.on(version=1))
        assertEquals(Access.Default,asked.on(approvals=false).access)
        assertEquals("high",asked.on(approvals=false).effort)
    }

    // One name for "nothing chosen", and the real value once the computer says what that gives.
    @Test fun theDefaultSaysWhatItIs() {
        val told=ThreadDefault("Atlas Large","high","full")
        assertEquals("Atlas Large",told.modelWord())
        assertEquals("Atlas Large · High",told.modelLine())
        assertEquals("Full access",told.accessWord(Access.Default))
        assertEquals("Ask first",told.accessWord(Access.Ask))
        assertTrue(told.accessLine().startsWith("Full access. "))
        val old=ThreadDefault()
        assertEquals("Desktop default",old.modelWord())
        assertEquals("",old.modelLine())
        assertEquals("Desktop default",old.accessWord(Access.Default))
        assertEquals("Desktop default",accessTitle(Access.Default))
    }

    @Test fun accessGoesOutUnderTheDesktopsIds() {
        assertEquals(listOf("","ask","full"),Access.entries.map { it.id })
    }
}

class WaitingTest {
    private fun job(id:String,state:PendingState,project:String="p",text:String="Words $id\nmore",files:Int=0) =
        WaitingJob(PendingTurn(id,text,files,state,"desktop"),project,"atlas")

    @Test fun whatNeedsThePersonStandsFirstAndTheRestKeepsItsOrder() {
        val rows=listOf(job("a",PendingState.Waiting),job("b",PendingState.Failed),job("c",PendingState.Sending),
            job("d",PendingState.Unsure))
        assertEquals(listOf("b","d","a","c"),rows.shown("","").map { it.turn.id })
    }

    @Test fun theProjectAndTheSearchNarrowTheGroup() {
        val rows=listOf(job("a",PendingState.Waiting),job("b",PendingState.Waiting,project="q"))
        assertEquals(listOf("a"),rows.shown("p","").map { it.turn.id })
        assertEquals(listOf("b"),rows.shown(""," words b ").map { it.turn.id })
        assertEquals(2,rows.shown("","atlas").size)
    }

    @Test fun aRowIsNamedByItsFirstLineOrByWhatItCarries() {
        assertEquals("Words a",job("a",PendingState.Waiting).title())
        assertEquals("2 files",job("a",PendingState.Waiting,text="",files=2).title())
    }
}

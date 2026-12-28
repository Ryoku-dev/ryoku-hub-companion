package dev.ryoku.hub.ui

import kotlin.test.*

class ThreadActivityTest {
    private fun tool(id:String,name:String,state:String="completed") =
        Turn(id,false,"","",listOf(WorkStep(name,state)))

    @Test fun consecutiveToolMessagesFoldAtPresentationOnly() {
        val turns = listOf(tool("a","edit"),tool("b","read"),tool("c","read","failed"),
            Turn("d",true,"Continue",""),tool("e","bash"),Turn("f",false,"Ready","",listOf(WorkStep("test","done"))),
            tool("g","read"),tool("h","wait","running"))
        val rows = turns.transcriptRows()
        assertEquals(listOf("a","d","e","f","g"),rows.map { it.id })
        assertEquals(turns.flatMap { it.tools },rows.flatMap { it.tools })
        assertEquals(turns.filter { it.text.isNotBlank() },rows.filter { it.text.isNotBlank() })
        assertEquals(1,turns.first().tools.size)
        assertEquals(3,rows.first().tools.size)
        assertEquals("failed",rows.first().tools.last().state)
    }

    @Test fun groupedStepsKeepOrderAndSeparateStatusChanges() {
        val read=WorkStep("read","done")
        val fail=WorkStep("read","error")
        val shell=WorkStep("bash","running")
        assertEquals(listOf(read to 2,fail to 1,read to 1,shell to 1),
            listOf(read,read,fail,read,shell).stepRuns())
    }

    @Test fun summariesKeepFailuresAndRunningStepsVisible() {
        val completed=List(8) { WorkStep("read","done") }+List(5) { WorkStep("grep","done") }
        assertEquals("8 reads  ·  5 searches",completed.activitySummary())
        val running=completed+WorkStep("editing","running")
        assertEquals("Running · editing",running.activitySummary())
        assertEquals("1 failed",(running+WorkStep("test","failed")).activitySummary())
    }

    // The engine says running from the call on, also while the command waits to be approved.
    @Test fun aToolThatWaitsForThePersonIsNotCalledRunning() {
        val shell=listOf(WorkStep("bash","running"))
        assertEquals("Waiting for you",shell.held(true).activitySummary())
        assertFalse(shell.held(true).single().active)
        assertEquals("Running",shell.held(false).activitySummary())
        val done=listOf(WorkStep("read","done"))
        assertEquals(done,done.held(true))
    }

    @Test fun foldedToolMessagesKeepTheStopMark() {
        val rows=listOf(tool("a","edit"),tool("b","bash").copy(stopped=true)).transcriptRows()
        assertTrue(rows.single().stopped)
    }

    // A step the person said no to did not run: it is not counted as one of the things done.
    @Test fun aRefusedStepIsSaidToBeRefused() {
        val no=WorkStep("bash","denied")
        assertFalse(no.done || no.active || no.failed)
        assertEquals("Refused",listOf(no).activitySummary())
        assertEquals("1 refused",listOf(no,WorkStep("read","complete")).activitySummary())
    }
}

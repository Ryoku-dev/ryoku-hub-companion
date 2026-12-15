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
}

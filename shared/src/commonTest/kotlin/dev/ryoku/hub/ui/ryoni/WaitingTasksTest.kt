package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class WaitingTasksTest {
    // A task from before the board could drive it has no button, so its sheet says where to start it.
    @Test fun aPlannedTaskWithoutAFlowSaysWhereItStarts() {
        val planned=WorkItem("Draft","","Pip","planned")
        assertEquals(true,planned.startsElsewhere)
        assertEquals(true,planned.copy(state="ready").startsElsewhere)
        assertEquals(false,planned.copy(flow=true).startsElsewhere)
        for (state in listOf("waiting","working","review","done")) assertEquals(false,planned.copy(state=state).startsElsewhere)
    }

    private fun job(id:String,state:PendingState,task:Boolean=true) =
        WaitingJob(PendingTurn(id,"Words $id",0,state,"desktop"),"","New task",task=task,peer="p")

    // A task the computer has not taken is a task row like the others, refused ones included: "Needs you"
    // holds only what Review counts too. Messages and new threads stay off the board.
    @Test fun aWaitingTaskIsCountedOnTheBoard() {
        val board=boardTasks(listOf(WorkItem("Ran","","Scout","work")),
            listOf(job("1",PendingState.Waiting),job("2",PendingState.Failed),job("3",PendingState.Waiting,task=false)))
        assertEquals(listOf("Words 1","Words 2","Ran"),board.map { it.title })
        assertEquals(listOf("Queued","Queued","Running"),board.map { it.lane })
        assertEquals("Waiting for desktop",board.first().detail)
    }
}

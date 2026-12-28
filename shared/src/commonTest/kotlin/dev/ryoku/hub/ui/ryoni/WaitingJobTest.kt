package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class WaitingJobTest {
    private val turn=PendingTurn("1","Words",0,PendingState.Waiting,"desktop")

    // A message whose thread is not listed opens here too. Edit would put it on the New task page and
    // start a second thread with the words meant for this one.
    @Test fun aWaitingMessageCannotBeTurnedIntoANewThread() {
        assertEquals(listOf("send","copy","remove"),WaitingJob(turn,"local","Notes",thread="t").options())
        assertEquals(listOf("send","edit","copy","remove"),WaitingJob(turn,"local","No project").options())
        assertEquals(listOf("send","edit","copy","remove"),WaitingJob(turn,"","New task",task=true).options())
    }

    @Test fun nothingIsOfferedToGoNowWhileItsComputerDoesNotAnswer() {
        assertEquals(listOf("edit","copy","remove"),WaitingJob(turn,"local","No project",away=true).options())
    }
}

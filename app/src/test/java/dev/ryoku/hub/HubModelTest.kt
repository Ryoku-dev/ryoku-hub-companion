package dev.ryoku.hub

import dev.ryoku.hub.ryoni.JobKind
import dev.ryoku.hub.ryoni.JobState
import dev.ryoku.hub.ryoni.OutboxJob
import dev.ryoku.hub.ui.Design
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HubModelTest {
    private val saved = mapOf("look-a" to "Lithic|#ff8800|true", "look-none" to "Fluent|#0067c0|false")

    @Test fun aChosenComputerWearsItsOwnLook() {
        assertEquals(Design.Lithic, keptLook("a", saved::get)?.style)
        assertNull(keptLook("b", saved::get))
    }

    @Test fun withNoComputerLeftTheLastLookStays() {
        assertEquals(Design.Fluent, keptLook(null, saved::get)?.style)
    }

    private fun job(id: String, peer: String = "a", state: JobState = JobState.Waiting, asked: Boolean = false) =
        OutboxJob(id = id, peer = peer, kind = JobKind.Message, created = 0, state = state, asked = asked)

    @Test fun onlyWhatStillHasToGoToTheChosenComputerIsCounted() {
        val jobs = listOf(job("1"), job("2", state = JobState.Sending), job("3", state = JobState.Failed),
            job("4", state = JobState.Unsure), job("5", asked = true), job("6", peer = "b"))
        assertEquals(2, waitingOrders(jobs, "a"))
        assertEquals(0, waitingOrders(jobs, null))
    }
}

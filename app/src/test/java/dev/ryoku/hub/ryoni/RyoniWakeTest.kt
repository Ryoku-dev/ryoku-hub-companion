package dev.ryoku.hub.ryoni

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The booking itself needs the phone's job scheduler, but the choice it is built on is a plain answer about
// the queue, and that answer is what decides whether a waiting message ever leaves a closed app.
class RyoniWakeTest {
    private val peer = "a".repeat(32)

    private fun order(
        state: JobState,
        at: Long = 1,
    ) = OutboxJob("j$state$at", peer, JobKind.Message, at, state = state)

    @Test
    fun waitingWordsAreAReasonToGetUp() {
        assertTrue(holdsWork(listOf(order(JobState.Waiting))))
        assertTrue(holdsWork(listOf(order(JobState.Failed), order(JobState.Waiting, 2))))
    }

    @Test
    fun aQueueThatCannotGoIsNoReason() {
        assertFalse(holdsWork(emptyList()))
        // Refused and in doubt both wait for a look from the person, not for the phone to try again.
        assertFalse(holdsWork(listOf(order(JobState.Failed))))
        assertFalse(holdsWork(listOf(order(JobState.Unsure))))
        assertFalse(holdsWork(listOf(order(JobState.Failed), order(JobState.Unsure))))
    }

    @Test
    fun aSendStillOnTheWireKeepsTheBooking() {
        // Taking the booking away now stops the run before its answer is kept, which is how a message is
        // lost on a phone that thought it was finished.
        assertTrue(holdsWork(listOf(order(JobState.Sending))))
        assertTrue(holdsWork(listOf(order(JobState.Sending), order(JobState.Failed), order(JobState.Unsure))))
    }

    @Test
    fun oneJobAmongFourIsEnough() {
        val queue =
            listOf(
                order(JobState.Sending),
                order(JobState.Failed),
                order(JobState.Unsure),
                order(JobState.Waiting, 4),
            )
        assertTrue(holdsWork(queue))
        assertFalse(holdsWork(queue.filterNot { it.state == JobState.Waiting || it.state == JobState.Sending }))
    }
}

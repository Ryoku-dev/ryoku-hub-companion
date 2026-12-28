package dev.ryoku.hub.ryoni

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandsTest {
    private suspend fun settle() = repeat(10) { yield() }

    @Test fun aSlowComputerHoldsOnlyItsOwnRows() = runBlocking {
        val commands = Commands()
        val slow = CompletableDeferred<Unit>()
        val done = mutableListOf<String>()
        commands.start(this, "a") { slow.await(); done += "first" }
        commands.start(this, "a") { done += "second" }
        assertTrue(commands.on("a"))
        assertFalse(commands.on("b"))
        commands.start(this, "b") { done += "other" }
        settle()
        assertEquals(listOf("other"), done)
        assertFalse(commands.on("b"))
        slow.complete(Unit)
        settle()
        assertEquals(listOf("other", "first"), done)
        assertFalse(commands.any)
    }

    @Test fun aCommandThatEndsAtOnceLeavesNothingBusy() {
        val commands = Commands()
        commands.start(CoroutineScope(Dispatchers.Unconfined), "a") { }
        assertFalse(commands.any)
    }

    @Test fun leavingThePageStopsEveryCommand() = runBlocking {
        val commands = Commands()
        commands.start(this, "a") { CompletableDeferred<Unit>().await() }
        commands.start(this, "b") { CompletableDeferred<Unit>().await() }
        settle()
        commands.cancel()
        assertFalse(commands.any)
    }
}

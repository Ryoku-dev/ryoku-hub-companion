package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.PendingState
import dev.ryoku.hub.ui.Transcript
import dev.ryoku.hub.ui.Turn
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SentWordsTest {
    @JvmField
    @Rule
    val dir = TemporaryFolder()

    private val peer = "a".repeat(32)
    private val thread = "b".repeat(32)
    private val order = OutboxJob(id = "c".repeat(32), peer = peer, kind = JobKind.NewThread, created = 1L, text = "Fix the timer")

    @Test fun aNewThreadShowsItsWordsUntilTheComputerWritesThem() {
        val memory = ConversationMemory()
        val box = "$peer/$thread"
        memory.opens(order, emptyList(), thread)
        val owed = memory.owed.getValue(box)
        assertEquals(listOf("Fix the timer" to PendingState.Sent), owed.rows.map { it.text to it.state })
        // The page has no turn of mine yet while the answer waits for the person, then it has one.
        assertEquals(owed.rows, owed.page(emptyList(), emptyList()).rows)
        assertTrue(owed.page(listOf("mine"), emptyList()).rows.isEmpty())
    }

    // Still waiting as the page opens, so the waiting row shows the words; gone before the page first
    // looked, they must not be lost.
    @Test fun aNewThreadKeepsWordsThatGoAsItsPageOpens() {
        val memory = ConversationMemory()
        val box = "$peer/$thread"
        val waiting = created(order, thread)
        memory.opens(order, listOf(waiting), thread)
        assertEquals(null, memory.owed[box])
        assertTrue(memory.follow(box, emptyList(), chat(busy = true)) { it == waiting.id })
        assertEquals(listOf("Fix the timer"), memory.owed.getValue(box).page(emptyList(), emptyList()).rows.map { it.text })
    }

    // Leaving for the Review page and coming back must find the words again while the turn runs.
    @Test fun sentWordsStayWithTheirThreadWhileItsTurnRuns() {
        val memory = ConversationMemory()
        val box = "$peer/$thread"
        memory.opens(order, emptyList(), thread)
        memory.left(box, chat(busy = true))
        memory.left(box, null)
        assertEquals(1, memory.owed[box]?.rows?.size)
        // A page left idle keeps nothing: the computer will not write those words any more.
        memory.left(box, chat(busy = false), System.currentTimeMillis() + 60_000)
        assertEquals(null, memory.owed[box])
    }

    @Test fun aTurnTakenBackIsSavedAtOnceAndSaysItNoLongerWaits() = runBlocking {
        fun store() = RyoniStore.made(dir.root, SecretKeySpec(ByteArray(32) { (it + 3).toByte() }, "AES"))
        val desk = RyoniDesk({ store() }, { null }, { "desktop" }, scope = this)
        val job = desk.add(OutboxJob(id = "", peer = peer, kind = JobKind.Message, created = 1L, thread = thread,
            text = "Run the tests"), send = false)
        var said = ""
        takeOut(desk, peer, job.id, { desk.setDraft(peer, thread, job.text) }) { said = it }
        assertEquals("Run the tests", store().drafts(peer)[thread])
        assertTrue(desk.jobs.value.isEmpty())
        assertEquals("Back in the box. It will not send until you send it.", said)
    }

    // A note to a finished or failed task leaves the sheet closed and nothing else to see.
    @Test fun whatIsSentFromATaskIsSaid() {
        assertEquals("Answer sent.", sentFromTask("ask"))
        for (state in listOf("held", "done")) assertEquals("Note sent.", sentFromTask(state))
    }

    @Test fun aLockedComputerSaysWhichSwitchLetsThePhoneIn() {
        assertTrue(threadNotice(DeskLink.Locked, "desktop").contains("Ryoni while locked"))
        assertEquals("desktop is away.", threadNotice(DeskLink.Away, "desktop"))
        assertEquals("", threadNotice(DeskLink.Live, "desktop"))
    }

    // Sent with earlier messages loaded, then left and opened again: the page starts over with only
    // the newest turns, one of them the sent words, so the row must go.
    @Test fun aLaterVisitWithFewerOlderTurnsDoesNotShowTheWordsTwice() {
        val memory = ConversationMemory().apply { opens(order, emptyList(), thread) }
        val owed = Owed().took(memory.owed.getValue("$peer/$thread").rows, "b")
        assertTrue(owed.page(listOf("b", "c"), emptyList()).rows.isEmpty())
    }

    // Back pressed before the computer was asked again: the page on the screen is still the idle one.
    @Test fun wordsSentAMomentAgoSurviveLeavingAtOnce() {
        val memory = ConversationMemory()
        val box = "$peer/$thread"
        memory.opens(order, emptyList(), thread)
        memory.left(box, chat(busy = false))
        assertEquals(1, memory.owed[box]?.rows?.size)
    }

    // Send and Back before the computer answered: the order goes while the page is not there to see it.
    @Test fun wordsThatWentWhileThePageWasClosedAreStillThere() {
        val memory = ConversationMemory()
        val box = "$peer/$thread"
        val job = order.copy(kind = JobKind.Message, thread = thread)
        val before = chat(busy = false, "old")
        assertFalse(memory.follow(box, listOf(job), before) { false })
        // Opened again, with no page read yet.
        assertTrue(memory.follow(box, emptyList(), null) { true })
        val owed = memory.owed.getValue(box)
        assertEquals(listOf(job.text), owed.page(listOf("old"), emptyList()).rows.map { it.text })
        assertTrue(owed.page(listOf("old", "new"), emptyList()).rows.isEmpty())
        // Told once, and a row the person removed was never taken, so it does not come back as sent.
        assertFalse(memory.follow(box, emptyList(), before) { true })
        memory.follow(box, listOf(job.copy(id = "d".repeat(32))), before) { false }
        assertFalse(memory.follow(box, emptyList(), before) { false })
    }

    // Back can beat the queue itself: the page is gone before the order is ever listed.
    @Test fun wordsSentAsThePageClosesAreStillThere() {
        val memory = ConversationMemory()
        val box = "$peer/$thread"
        val job = order.copy(kind = JobKind.Message, thread = thread)
        memory.sends(box, job, chat(busy = false, "old"))
        assertFalse(memory.follow(box, emptyList(), null) { false })
        assertTrue(memory.follow(box, emptyList(), null) { true })
        assertEquals(listOf(job.text), memory.owed.getValue(box).page(listOf("old"), emptyList()).rows.map { it.text })
    }

    @Test fun theDeskKnowsWhichOrdersItsComputerTook() = runBlocking {
        fun store() = RyoniStore.made(dir.root, SecretKeySpec(ByteArray(32) { (it + 3).toByte() }, "AES"))
        val desk = RyoniDesk({ store() }, { { _, _ -> JSONObject() } }, { "desktop" }, scope = this)
        val message = OutboxJob(id = "", peer = peer, kind = JobKind.Message, created = 1L, thread = thread, text = "Run it")
        val removed = desk.add(message, send = false)
        desk.remove(peer, removed.id)
        val sent = desk.add(message)
        withTimeout(5000) { while (desk.jobs.value.isNotEmpty()) delay(10) }
        assertTrue(desk.arrived(sent.id))
        assertFalse(desk.arrived(removed.id))
    }

    private fun chat(busy: Boolean, vararg mine: String) =
        Transcript(mine.map { Turn(it, true, it, "") }, busy, "", "", false, emptyList(), false)
}

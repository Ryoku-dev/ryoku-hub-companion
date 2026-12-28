package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.BegunThread
import dev.ryoku.hub.ui.Computer
import dev.ryoku.hub.ui.PendingState
import dev.ryoku.hub.ui.PendingTurn
import dev.ryoku.hub.ui.Project
import dev.ryoku.hub.ui.ThreadItem
import dev.ryoku.hub.ui.WorkIndex
import dev.ryoku.hub.ui.ownKey
import dev.ryoku.hub.ui.WaitingJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaitingHostTest {
    private val peer = "a".repeat(32)
    private val known = "b".repeat(32)
    private val fresh = "c".repeat(32)
    private val index = WorkIndex(listOf(Project("local", "No project", true)),
        listOf(ThreadItem(known, "Notes", "local", "", "", "", "")), emptyList())

    private fun job(id: Int, kind: JobKind, thread: String = "", from: String = peer) =
        OutboxJob(id = "$id".repeat(32), peer = from, kind = kind, created = id.toLong(), project = "local",
            projectName = "Stored name", thread = thread, threadTitle = "Title", text = "Words $id")

    @Test fun aMessageHasARowOnlyWhenItsThreadHasNone() {
        val rows = waitingJobs(listOf(job(4, JobKind.Message, fresh), job(3, JobKind.Message, known),
            job(2, JobKind.Task), job(1, JobKind.NewThread), job(5, JobKind.NewThread, from = "d".repeat(32))),
            peer, index, "desktop")
        assertEquals(listOf("Words 1", "Words 2", "Words 4"), rows.map { it.turn.text })
        assertEquals(listOf("No project", "New task", "Title"), rows.map { it.where })
        assertEquals(listOf(false, true, false), rows.map { it.task })
        assertEquals(listOf("", "", fresh), rows.map { it.thread })
    }

    @Test fun rowsOfSeveralComputersKeepTheOrderGivenAndSayWhereTheyWait() {
        val other = "d".repeat(32)
        val two = listOf(Computer(peer, "desktop"), Computer(other, "laptop"))
        val pages = mapOf(peer to DeskState(index), other to DeskState(index))
        val jobs = listOf(job(3, JobKind.NewThread), job(1, JobKind.NewThread), job(2, JobKind.Task, from = other))
        val rows = waitingRows(jobs, two, pages)
        assertEquals(listOf("Words 1", "Words 2", "Words 3"), rows.map { it.turn.text })
        assertEquals(listOf("desktop · No project", "laptop · New task", "desktop · No project"), rows.map { it.where })
        assertEquals(listOf(peer, other, peer), rows.map { it.peer })
        // One computer: the rows as they were, and only its own.
        assertEquals(listOf("No project", "No project"), waitingRows(jobs, two.take(1), pages).map { it.where })
    }

    @Test fun aNewThreadBegunAndLeftHasARow() {
        val other = "d".repeat(32)
        val two = listOf(Computer(peer, "desktop"), Computer(other, "laptop"))
        val picture = Attachment("a.png", "image/png", "eA==", null)
        val drafts = mapOf(ownKey(peer, newTask) to "\nFirst line\nsecond", ownKey(other, newTask) to "  ", ownKey(other, known) to "a reply")
        assertEquals(listOf(BegunThread(peer, "First line", "desktop")), begunThreads(two, drafts, emptyMap()))
        assertEquals(listOf(BegunThread(peer, "First line")), begunThreads(two.take(1), drafts, emptyMap()))
        // Only a picture: still something somebody would miss.
        assertEquals(listOf(BegunThread(other, "")), begunThreads(two.drop(1), drafts, mapOf(ownKey(other, newTask) to listOf(picture))))
    }

    // A computer that is away or locked takes nothing now, and its rows say so to the sheet.
    @Test fun aRowKnowsThatItsComputerDoesNotAnswer() {
        val here = listOf(Computer(peer, "desktop"))
        for (link in DeskLink.entries) {
            val rows = waitingRows(listOf(job(1, JobKind.Task)), here, mapOf(peer to DeskState(index, link = link)))
            assertEquals(link.name, link != DeskLink.Live && link != DeskLink.Connecting, rows.single().away)
        }
    }

    // The computer comes back and lists the thread while "Remove it?" is up: the sheet keeps its row, or it
    // closes under the question and lets the words go.
    @Test fun theOpenRowStaysWhenItsThreadIsListed() {
        val here = listOf(Computer(peer, "desktop"))
        val pages = mapOf(peer to DeskState(index))
        val owed = listOf(job(3, JobKind.Message, known))
        assertEquals(emptyList<String>(), waitingRows(owed, here, pages).map { it.turn.text })
        assertEquals(listOf("Words 3"), waitingRows(owed, here, pages, owed[0].id).map { it.turn.text })
    }

    // "Starts when it answers" is true of a computer that is away. One that answers and refuses says why.
    @Test fun aNewTaskSaysWhyItWaits() {
        assertEquals("", taskWait(DeskLink.Live, "desktop"))
        assertEquals("", taskWait(DeskLink.Connecting, "desktop"))
        assertEquals("Starts when desktop answers.", taskWait(DeskLink.Away, "desktop"))
        for (link in listOf(DeskLink.Locked, DeskLink.EngineDown, DeskLink.Denied, DeskLink.Unpaired))
            assertEquals(deskNote(link, "desktop", ""), taskWait(link, "desktop"))
    }

    // "Waiting for desktop" reads as away. One that answers and cannot take the words says what stops them.
    @Test fun aWaitingRowSaysWhatStopsItOnAComputerThatAnswers() {
        val here = listOf(Computer(peer, "desktop"))
        for (link in DeskLink.entries) {
            val turn = waitingRows(listOf(job(1, JobKind.Task)), here, mapOf(peer to DeskState(index, link = link))).single().turn
            val stops = link == DeskLink.Locked || link == DeskLink.Denied || link == DeskLink.EngineDown ||
                link == DeskLink.Unpaired
            assertEquals(link.name, if (stops) deskNote(link, "desktop", "") else "", turn.wait)
        }
        // A turn that did not go keeps its own reason.
        val failed = job(1, JobKind.Task).copy(state = JobState.Failed, reason = "That project is gone.")
        assertEquals("", row(failed, "desktop").waitingOn(DeskLink.EngineDown, "desktop").wait)
    }

    @Test fun aRowSaysItsChoicesAndWhyItStopped() {
        val failed = job(1, JobKind.NewThread).copy(project = "e".repeat(32), state = JobState.Failed,
            reason = "That project is gone.", effort = "xhigh", permission = "full")
        val row = waitingJobs(listOf(failed), peer, index, "desktop").single()
        assertEquals("Stored name", row.where)
        assertEquals(PendingState.Failed, row.turn.state)
        assertEquals("That project is gone.", row.turn.note)
        assertEquals(listOf("Stored name", "Desktop default", "Extra high", "Full access"), row.choices.map { it.second })
    }

    @Test fun theSheetStaysWhileItsEditBoxIsOpenAfterTheJobGoesOut() {
        val here = WaitingJob(PendingTurn("1", "Words", 0, PendingState.Waiting, ""), "local", "desktop")
        val other = WaitingJob(PendingTurn("2", "Other", 0, PendingState.Waiting, ""), "local", "desktop")
        assertEquals(here, shownJob(listOf(here, other), "1", false, null)) // the job is still in the queue
        assertEquals(here, shownJob(emptyList(), "1", true, here)) // gone with the box open: the last row keeps it
        assertNull(shownJob(emptyList(), "1", false, here)) // gone with the box shut: the sheet closes
        assertEquals(other, shownJob(listOf(here, other), "2", true, here)) // another job chosen: its own row
        assertNull(shownJob(listOf(here), null, true, here)) // nothing chosen
        assertNull(shownJob(emptyList(), "3", true, here)) // a kept row of another job is no use
    }
}

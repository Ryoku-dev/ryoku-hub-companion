package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.ComputerMove
import dev.ryoku.hub.ui.KeptKind
import dev.ryoku.hub.ui.ThreadsBlank
import dev.ryoku.hub.ui.emptyWorkIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskCardsTest {
    @Test fun everyStateSaysWhatIsTrueAndWhatToDo() {
        val cards = DeskLink.entries.associateWith { computerCard("a".repeat(32), "desktop", DeskState(link = it)) }
        val want =
            mapOf(
                DeskLink.Connecting to Triple("Waiting for desktop", "", emptyList()),
                DeskLink.Live to Triple("desktop is connected.", "", emptyList()),
                DeskLink.Away to
                    Triple(
                        "desktop is away.",
                        "Messages and new tasks wait on this phone and go out when desktop answers.",
                        listOf(ComputerMove.Retry, ComputerMove.Tailscale),
                    ),
                DeskLink.Locked to
                    Triple(
                        "desktop is locked.",
                        "To use Ryoni while desktop is locked, unlock it once and turn on Super + K → Phone → Access → Tools → Ryoni while locked.",
                        emptyList(),
                    ),
                DeskLink.Denied to
                    Triple(
                        "Ryoni is off for this phone on desktop.",
                        "Turn on Super + K → Phone → Access → Tools → Ryoni workspace for this phone.",
                        emptyList(),
                    ),
                DeskLink.Unpaired to Triple("desktop removed this phone.", "", listOf(ComputerMove.Pair)),
                DeskLink.EngineDown to
                    Triple("Ryoni isn’t running on desktop.", "Open Ryoni on desktop, then try again.", listOf(ComputerMove.Retry)),
            )
        assertEquals(want, cards.mapValues { (_, card) -> Triple(card.sentence, card.advice, card.moves) })
    }

    // While a computer answers, its pages are saved again at once: "Deleted" alone would not stay true.
    @Test fun deletingTheCopiesSaysWhenOneIsSavedAgain() {
        assertEquals("Deleted", deletedNote(emptyList()))
        assertEquals("Deleted. A new copy is saved while desktop answers.", deletedNote(listOf("desktop")))
        assertEquals("Deleted. A new copy is saved while your computers answer.", deletedNote(listOf("desktop", "laptop")))
    }

    // With no computer answering, an empty Tasks or Review page knows only what the phone holds.
    @Test fun anEmptyPageSaysTheComputerIsNotAnswering() {
        assertNull(emptyWork(listOf(DeskLink.Live, DeskLink.Away), false, "desktop"))
        assertNull(emptyWork(listOf(DeskLink.Connecting), false, "desktop"))
        assertEquals("Nothing saved from desktop yet.", emptyWork(listOf(DeskLink.Away), false, "desktop")?.detail)
        // Something saved: never "nothing saved", and no word about threads on a page of tasks.
        val saved = emptyWork(listOf(DeskLink.Away), true, "desktop")!!
        assertEquals("desktop is away.", saved.title)
        assertEquals("Messages and new tasks wait on this phone and go out when desktop answers.", saved.detail)
        assertEquals(ComputerMove.Retry, saved.move)
    }

    @Test fun aComputerThatRemovedThePhoneStillListsWhatWasNeverSent() {
        val peer = "a".repeat(32)
        fun job(id: String, kind: JobKind, text: String, at: Long, of: String = peer) =
            OutboxJob(id = id.repeat(32), peer = of, kind = kind, created = at, thread = "c".repeat(32), text = text)
        val jobs =
            listOf(
                job("2", JobKind.Task, "Count the issues", 2),
                job("1", JobKind.Message, "First words", 1),
                job("3", JobKind.Message, "Second words", 3),
                job("4", JobKind.Message, "Another computer", 4, "b".repeat(32)),
            )
        val drafts = mapOf("c".repeat(32) to "Half a thought", "d".repeat(32) to "  ")
        for (link in listOf(DeskLink.Denied, DeskLink.Unpaired)) {
            val card = computerCard(peer, "desktop", DeskState(link = link), jobs, drafts)
            assertEquals(listOf("First words", "Count the issues", "Second words", "Half a thought"), card.kept.map { it.text })
            assertEquals(listOf(KeptKind.Message, KeptKind.Task, KeptKind.Message, KeptKind.Draft), card.kept.map { it.kind })
            // With the right only taken, they go when it comes back; a lost pairing takes nothing.
            assertEquals(if (link == DeskLink.Denied) "2 messages waiting to send, 1 task waiting to send, 1 draft"
                else "2 messages not sent, 1 task not sent, 1 draft", card.summary)
        }
        val refused = listOf(job("1", JobKind.Message, "Refused words", 1).copy(state = JobState.Failed),
            job("2", JobKind.Message, "Waiting words", 2))
        assertEquals("1 message waiting to send, 1 message not sent",
            computerCard(peer, "desktop", DeskState(link = DeskLink.Denied), refused).summary)
        assertEquals("", computerCard(peer, "desktop", DeskState(link = DeskLink.Denied), jobs, drafts).warning)
        assertEquals(
            "These stay on this phone. After pairing again, some may need sending again.",
            computerCard(peer, "desktop", DeskState(link = DeskLink.Unpaired), jobs, drafts).warning,
        )
        // While the chats are there the waiting words sit in them, not on the sheet.
        for (link in listOf(DeskLink.Live, DeskLink.Away, DeskLink.Locked, DeskLink.EngineDown)) {
            assertTrue(computerCard(peer, "desktop", DeskState(emptyWorkIndex(), link = link), jobs, drafts).kept.isEmpty())
        }
    }

    // With the copies deleted, or the phone removed and then the computer switched off, no thread is left
    // to open. The sheet is then the only place the waiting words can be read or taken back.
    @Test fun wordsWithNoThreadLeftToShowThemAreListed() {
        val peer = "a".repeat(32)
        val jobs = listOf(OutboxJob(id = "1".repeat(32), peer = peer, kind = JobKind.Message, created = 1, thread = "c".repeat(32), text = "Waits"))
        val drafts = mapOf("c".repeat(32) to "Half a thought")
        for (link in listOf(DeskLink.Away, DeskLink.Locked, DeskLink.EngineDown)) {
            val card = computerCard(peer, "desktop", DeskState(link = link), jobs, drafts)
            assertEquals(link.name, listOf("Waits", "Half a thought"), card.kept.map { it.text })
            assertEquals("", card.warning)
        }
    }

    // Copying words the computer may have run and sending them again could run them twice.
    @Test fun aListedOrderTheComputerMayHaveSaysSo() {
        val peer = "a".repeat(32)
        fun job(id: String, state: JobState, asked: Boolean = false) =
            OutboxJob(id = id.repeat(32), peer = peer, kind = JobKind.Message, created = id.toLong(), thread = "c".repeat(32),
                text = id, state = state, asked = asked)
        val jobs = listOf(job("1", JobState.Waiting), job("2", JobState.Unsure), job("3", JobState.Waiting, asked = true), job("4", JobState.Failed))
        val card = computerCard(peer, "desktop", DeskState(link = DeskLink.Unpaired), jobs)
        assertEquals(listOf(false, true, true, false), card.kept.map { it.doubt })
    }

    // The status that says what this phone may do can be missing while the list already answers. That is
    // not a switch turned off on the computer.
    @Test fun approvalsAreNotCalledOffBeforeTheComputerSaidSo() {
        // Nor is it "Waiting for desktop", which under a request reads as an answer on its way.
        assertEquals("Checking what this phone may do on desktop.", answerBlock(DeskLink.Live, null, false, "desktop"))
    }

    @Test fun aRequestSaysWhyThisPhoneCannotAnswerIt() {
        val off = "Turn on Super + K → Phone → Access → Tools → Ryoni approvals for this phone."
        assertEquals("", answerBlock(DeskLink.Live, true, false, "desktop"))
        assertEquals(off, answerBlock(DeskLink.Live, false, false, "desktop"))
        assertEquals(off, answerBlock(DeskLink.Live, true, true, "desktop"))
        // Away, the right cannot be read, so the phone only says when it can answer.
        for (link in listOf(DeskLink.Away, DeskLink.Connecting)) {
            assertEquals("You can answer when desktop is on.", answerBlock(link, false, false, "desktop"))
        }
        assertEquals("You can answer when desktop is unlocked.", answerBlock(DeskLink.Locked, true, false, "desktop"))
        assertEquals("Ryoni isn’t running on desktop.", answerBlock(DeskLink.EngineDown, true, false, "desktop"))
    }

    @Test fun anEmptyListSaysWhyAndWhatToDo() {
        for (link in listOf(DeskLink.Live, DeskLink.Connecting)) assertNull(emptyThreads(link, false, "desktop"))
        assertEquals(
            ThreadsBlank("Ryoni is off for this phone on desktop.",
                "Turn on Super + K → Phone → Access → Tools → Ryoni workspace for this phone.", ComputerMove.Retry, write = false),
            emptyThreads(DeskLink.Denied, false, "desktop"),
        )
        assertEquals(
            ThreadsBlank("desktop removed this phone.", "Pair it again to see your threads.", ComputerMove.Pair, write = false),
            emptyThreads(DeskLink.Unpaired, false, "desktop"),
        )
        assertEquals(
            ThreadsBlank("desktop is away.", "Nothing saved from desktop yet.", ComputerMove.Retry),
            emptyThreads(DeskLink.Away, false, "desktop"),
        )
        assertEquals("No threads are saved on this phone.", emptyThreads(DeskLink.Away, true, "desktop")?.detail)
        assertEquals("desktop is locked.", emptyThreads(DeskLink.Locked, false, "desktop")?.title)
        // A thread can still be written for a computer that is only quiet.
        for (link in listOf(DeskLink.Away, DeskLink.Locked, DeskLink.EngineDown)) {
            assertTrue(emptyThreads(link, false, "desktop")!!.write)
        }
        assertEquals("Open Ryoni on desktop, then try again.", emptyThreads(DeskLink.EngineDown, false, "desktop")?.detail)
    }

    @Test fun lastSeenIsSaidOnlyWhileTheComputerIsNotAnswering() {
        val seen = System.currentTimeMillis()
        assertEquals("", computerCard("a".repeat(32), "desktop", DeskState(link = DeskLink.Live, seen = seen)).seen)
        assertTrue(computerCard("a".repeat(32), "desktop", DeskState(link = DeskLink.Away, seen = seen)).seen.startsWith("Last seen "))
        assertEquals("", computerCard("a".repeat(32), "desktop", DeskState(link = DeskLink.Away)).seen)
    }
}

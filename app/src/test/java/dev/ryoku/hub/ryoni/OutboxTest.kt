package dev.ryoku.hub.ryoni

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {
    private val peer = "b".repeat(32)
    private val one = "c".repeat(32)
    private val two = "d".repeat(32)

    private fun job(
        id: String,
        created: Long,
        thread: String = "",
        state: JobState = JobState.Waiting,
        text: String = "",
        attachments: List<Attachment> = emptyList(),
        action: String = "send",
 )= OutboxJob(
        id = id,
        peer = peer,
        kind = JobKind.Message,
        created = created,
        thread = thread,
        state = state,
        text = text,
        attachments = attachments,
        action = action,
  )

    @Test fun oldestGoesFirst() {
        val list = ready(listOf(job("f".repeat(32), 30), job("e".repeat(32), 10), job("a".repeat(32), 20)))
        assertEquals(listOf(10L, 20L, 30L), list.map { it.created })
    }

    @Test fun troubleHoldsBackOnlyItsOwnThread() {
        val stuck = job("1".repeat(32), 10, one, JobState.Failed)
        val later = ready(listOf(stuck, job("2".repeat(32), 20, one), job("3".repeat(32), 30, two)))
        assertEquals(listOf(two), later.map { it.thread })
    }

    @Test fun doubtHoldsBackItsThreadToo() {
        val unsure = ready(listOf(job("1".repeat(32), 10, one, JobState.Unsure), job("2".repeat(32), 20, one)))
        assertTrue(unsure.isEmpty())
    }

    @Test fun aNewThreadIsNeverHeldBack() {
        val list =
            ready(
                listOf(job("1".repeat(32), 10, "", JobState.Failed), OutboxJob("2".repeat(32), peer, JobKind.NewThread, 20, project = one)),
          )
        assertEquals(listOf("2".repeat(32)), list.map { it.id })
    }

    @Test fun sendingJobsAreNotReadyAgain() {
        assertTrue(ready(listOf(job("1".repeat(32), 10, one, JobState.Sending))).isEmpty())
    }

    @Test fun successRemovesTheJob() {
        assertNull(settled(job("1".repeat(32), 10, one), 2, Answer(200)))
    }

    @Test fun aSendThatNeverArrivedWaitsWithTheSameId() {
        val next = settled(job("1".repeat(32), 10, one), 1, Answer(0, reached = false, sentence = "Check that Hub is on"))
        assertEquals(JobState.Waiting, next!!.state)
        assertEquals("1".repeat(32), next.id)
        assertEquals(1, next.tries)
        assertEquals("", next.reason)
    }

    @Test fun lockedAndOfflineKeepWaiting() {
        for (reason in listOf("locked", "offline")) {
            val next = settled(job("1".repeat(32), 10, one), 1, Answer(403, reason, sentence = "Unlock your desktop"))
            assertEquals(JobState.Waiting, next!!.state)
        }
    }

    @Test fun codesThatWillWorkLaterKeepWaiting() {
        for (code in listOf(401, 403, 429)) {
            for (version in listOf(1, 2)) {
                val next = settled(job("1".repeat(32), 10, one), version, Answer(code, sentence = "No"))
                assertEquals("$code on $version", JobState.Waiting, next!!.state)
                assertEquals("1".repeat(32), next.id)
                assertFalse(next.asked)
            }
        }
    }

    @Test fun noAnswerIsSafeOnlyOnARepeatingDesktop() {
        val kept = settled(job("1".repeat(32), 10, one), 2, Answer(0, sentence = "Read timed out"))
        assertEquals(JobState.Waiting, kept!!.state)
        assertEquals("1".repeat(32), kept.id)
        val doubt = settled(job("1".repeat(32), 10, one), 1, Answer(0, sentence = "Read timed out"))
        assertEquals(JobState.Unsure, doubt!!.state)
    }

    @Test fun theDesktopSayingItMayHaveRunTwiceMeansDoubt() {
        val next = settled(job("1".repeat(32), 10, one), 2, Answer(409, "uncertain", sentence = "The request may have run twice"))
        assertEquals(JobState.Unsure, next!!.state)
    }

    @Test fun aRefusedRequestFailsWithTheDesktopSentence() {
        for (code in listOf(400, 404, 409, 500)) {
            val next = settled(job("1".repeat(32), 10, one), 2, Answer(code, sentence = "That thread is closed"))
            assertEquals(code.toString(), JobState.Failed, next!!.state)
            assertEquals("That thread is closed", next.reason)
        }
    }

    @Test fun aJobCaughtMidFlightCountsAsNoAnswer() {
        assertEquals(JobState.Unsure, revived(job("1".repeat(32), 10, one, JobState.Sending), 1).state)
        assertEquals(JobState.Waiting, revived(job("1".repeat(32), 10, one, JobState.Sending), 2).state)
        assertEquals(JobState.Waiting, revived(job("1".repeat(32), 10, one, JobState.Waiting), 1).state)
    }

    @Test fun aBusyOlderDesktopWaitsOnAMessageAndDoubtsAThread() {
        val note = Answer(503, sentence = "Ryoni is busy")
        val message = settled(job("1".repeat(32), 10, one), 1, note)!!
        assertEquals(JobState.Waiting, message.state)
        assertEquals("1".repeat(32), message.id)
        val thread = settled(OutboxJob("1".repeat(32), peer, JobKind.NewThread, 10, project = one, text = "x"), 1, note)!!
        assertEquals(JobState.Unsure, thread.state)
        assertTrue(thread.asked)
    }

    // A desktop that keeps request ids answers 503 while a job is still running, so waiting on it
    // would never end.
    @Test fun aBusyNewerDesktopFailsWithItsOwnWords() {
        val fresh = settled(job("1".repeat(32), 10, one), 2, Answer(503, sentence = "Ryoni is busy"))!!
        assertEquals(JobState.Failed, fresh.state)
        assertEquals("Ryoni is busy", fresh.reason)
    }

    // This phone may not answer an approval. The desktop said so, and the words stay on the phone.
    @Test fun aRefusedApprovalFailsWithTheDesktopSentence() {
        val next = settled(job("1".repeat(32), 10, one), 2, Answer(403, "approvals", sentence = "Answer approvals on your computer."))!!
        assertEquals(JobState.Failed, next.state)
        assertEquals("Answer approvals on your computer.", next.reason)
    }

    // A thread was made that the phone cannot find again: the prompt may have run, so nothing is
    // thrown away and the person is asked.
    @Test fun anAnswerWithNoThreadInTheMeantiesDoubt() {
        val next = settled(OutboxJob("1".repeat(32), peer, JobKind.NewThread, 10, project = one, text = "Build it"), 2, Answer(200, "uncertain", sentence = ""))!!
        assertEquals(JobState.Unsure, next.state)
        assertTrue(next.asked)
        assertEquals("Build it", next.text)
    }

    @Test fun aMadeThreadBecomesTheMessageOnIt() {
        val start =
            OutboxJob(
                "a".repeat(32),
                peer,
                JobKind.NewThread,
                10,
                project = one,
                projectName = "core",
                text = "Build it",
                attachments = listOf(Attachment("n.txt", "text/plain", "", null, "hello")),
          )
        val made = created(start, two, "Build it")
        assertEquals(JobKind.Message, made.kind)
        assertEquals(two, made.thread)
        assertEquals("Build it", made.threadTitle)
        assertNotEquals(start.id, made.id)
        assertEquals(start.text, made.text)
        assertEquals(start.attachments, made.attachments)
        assertEquals(10L, made.created)
        assertEquals(JobState.Waiting, made.state)
        assertFalse(made.asked)
    }

    // Two runs after a crash write the same file and send the same request, so the prompt is not put
    // in the thread twice.
    @Test fun theMessageOfAMadeThreadKeepsOneId() {
        val start = OutboxJob("1".repeat(32), peer, JobKind.NewThread, 10, project = one, text = "x")
        val first = created(start, two)
        assertEquals(created(start, two).id, first.id)
        assertTrue(first.id.matches(Regex("[a-f0-9]{32}")))
        assertNotEquals(start.id, first.id)
    }

    @Test fun sendingAgainAsksForAFreshRequest() {
        for (state in listOf(JobState.Unsure, JobState.Failed)) {
            val again = retry(job("1".repeat(32), 10, one, state), id = "9".repeat(32))
            assertEquals(JobState.Waiting, again.state)
            assertEquals("9".repeat(32), again.id)
            assertEquals("", again.reason)
            assertFalse(again.asked)
        }
        val waiting = job("1".repeat(32), 10, one)
        assertEquals(waiting, retry(waiting, id = "9".repeat(32)))
    }

    @Test fun editingWordsThatNeverLeftKeepsTheirPlace() {
        val kept = edited(job("1".repeat(32), 10, one), "new text")!!
        assertEquals(10L, kept.created)
        assertEquals("1".repeat(32), kept.id)
        assertEquals("new text", kept.text)
        assertEquals(JobState.Waiting, kept.state)
    }

    // An edited text would get the desktop's answer to the old one, so the change waits until the
    // job settles. A new project, model or right is the same danger.
    @Test fun wordsTheDesktopMayHoldCannotBeEditedYet() {
        val held = job("1".repeat(32), 10, one).copy(asked = true)
        assertNull(edited(held, "new text"))
        assertNull(edited(held, held.text, project = two))
        assertNull(edited(held, held.text, model = "gpt"))
        assertNull(edited(held, held.text, permission = "full"))
    }

    // A definite answer that nothing happened frees the words again, with the same request id.
    @Test fun aLockedAnswerLetsTheSameJobBeEditedAgain() {
        val held = job("1".repeat(32), 10, one).copy(asked = true)
        val answered = settled(held, 2, Answer(403, "locked", sentence = "Unlock your desktop first"))!!
        assertFalse(answered.asked)
        val kept = edited(answered, "new text")!!
        assertEquals("1".repeat(32), kept.id)
        assertEquals("new text", kept.text)
    }

    @Test fun aThreadMadeHereStillLetsItsMessageBeEdited() {
        val made =
            created(
                OutboxJob(id = "1".repeat(32), peer = peer, kind = JobKind.NewThread, created = 10, text = "x", attachments = emptyList())
                    .copy(asked = true),
                "2".repeat(32),
          )
        assertFalse(made.asked)
        assertNotNull(edited(made, "x"))
    }

    // A computer that says it did nothing gives the words back, so they may still be changed.
    @Test fun lockedAndOfflineWaitEvenWithNoAnswerAtAll() {
        for (reason in listOf("locked", "offline")) {
            val next = settled(job("1".repeat(32), 10, one), 1, Answer(0, reason, reached = false, sentence = "Desk is away"))!!
            assertEquals(JobState.Waiting, next.state)
            assertEquals("1".repeat(32), next.id)
        }
    }

    @Test fun aJobThatWasSentRemembersIt() {
        val next = settled(job("1".repeat(32), 10, one), 1, Answer(0, sentence = "Read timed out"))!!
        assertTrue(next.asked)
        assertEquals(next, jobFrom(next.json().toString()))
    }

    @Test fun youCannotEditWhatIsBeingSent() {
        assertNull(edited(job("1".repeat(32), 10, one, JobState.Sending), "x"))
    }

    @Test fun aTaskTakesWordsOnly() {
        val photo = Attachment("p.png", "image/png", "AA==", null)
        fun task(text: String, files: List<Attachment> = emptyList()) = OutboxJob("1".repeat(32), peer, JobKind.Task, 10, text = text, attachments = files)
        assertNull(jobError(task("Fix the build.")))
        assertEquals(photoError, jobError(task("Fix the build.", listOf(photo))))
        assertEquals("Write something for your computer to do.", jobError(task("   ")))
        assertEquals("A task takes up to 4,000 characters.", jobError(task("x".repeat(4_001))))
    }

    // A cut effort name is a wrong effort name, and the desktop would run a different level.
    @Test fun anEffortTooLongForTheDesktopIsRefusedAndDropped() {
        val long = job("1".repeat(32), 10, one).copy(effort = "e".repeat(41))
        assertEquals("Choose an effort this model takes.", jobError(long))
        assertNull(jobFrom(long.json().toString()))
        assertNull(jobError(job("1".repeat(32), 10, one, text = "Work").copy(effort = "high")))
    }

    @Test fun theLimitsAreTheComposerLimits() {
        assertNull(jobError(job("1".repeat(32), 10, one, text = "x".repeat(24_000))))
        assertEquals(
            "Use a shorter prompt or remove a file. The limit is 24,000 characters.",
            jobError(job("1".repeat(32), 10, one, text = "x".repeat(24_001))),
      )
        val photo = Attachment("p.png", "image/png", "AA==", null)
        assertNull(jobError(job("1".repeat(32), 10, one, attachments = listOf(photo, photo.copy(name = "q.png")))))
        assertEquals(
            photoError,
            jobError(job("1".repeat(32), 10, one, attachments = listOf(photo, photo.copy(name = "q.png"), photo.copy(name = "r.png")))),
      )
        assertEquals(photoError, jobError(job("1".repeat(32), 10, one, action = "queue", attachments = listOf(photo))))
        assertTrue(jobError(OutboxJob("1".repeat(32), peer, JobKind.NewThread, 10, project = one, text = "hi")) == null)
    }

    @Test fun aTextFileCountsAgainstThePromptLimit() {
        val file = Attachment("a.txt", "text/plain", "", null, "y".repeat(23_985))
        val long = "Use a shorter prompt or remove a file. The limit is 24,000 characters."
        assertEquals(long, jobError(job("1".repeat(32), 10, one, text = "hello there", attachments = listOf(file))))
        assertNull(jobError(job("1".repeat(32), 10, one, text = "hi", attachments = listOf(file))))
    }

    @Test fun aSavedJobRoundTrips() {
        val start =
            OutboxJob(
                "a".repeat(32),
                peer,
                JobKind.NewThread,
                10,
                project = one,
                projectName = "core",
                thread = two,
                threadTitle = "Title",
                model = "engine/model",
                modelName = "Model",
                effort = "high",
                permission = "ask",
                action = "queue",
                text = "Body",
                attachments =
                    listOf(
                        Attachment("n.txt", "text/plain", "", null, "note"),
                        Attachment("p.png", "image/png", "AA==", null),
                    ),
                state = JobState.Unsure,
                reason = "Read timed out",
                tries = 2,
          )
        assertEquals(start, jobFrom(start.json().toString()))
        assertNull(jobFrom("{}"))
    }

    // The phone's own project is the word "local", not a 32 hex id.
    @Test fun anOrderForThePhoneOwnProjectSurvivesTheTripToDisk() {
        val born =
            OutboxJob(
                id = "c".repeat(32),
                peer = "a".repeat(32),
                kind = JobKind.NewThread,
                created = 10L,
                project = "local",
                projectName = "This phone",
                threadTitle = "Notes",
                text = "Start here",
          )
        assertEquals(born, jobFrom(born.json().toString()))
    }

    @Test fun aJobFromAnotherPhoneOrANonsenseIdIsDropped() {
        val good = job("a".repeat(32), 10, one)
        assertNull(jobFrom(good.copy(id = "../../etc/passwd").json().toString()))
        assertNull(jobFrom(good.copy(peer = "nope").json().toString()))
        assertNull(jobFrom(good.copy(thread = "zz".repeat(32)).json().toString()))
        assertNull(
            jobFrom(
                good
                    .copy(kind = JobKind.Task)
                    .json()
                    .toString()
                    .replace("\"Task\"", "\"Leak\""),
            ),
      )
        assertNull(jobFrom(good.json().toString().replace("\"Waiting\"", "\"Flying\"")))
        assertNull(jobFrom("not json"))
    }

    // A thread that is answering says so with 409 and the reason busy. Words with no pictures can
    // still go, as a queue, and the desktop takes them when its turn ends.
    // An edit takes what the box holds now: a null means leave it as it was, so taking the last file
    // off, or going back to the model the desktop picks, is possible.
    @Test fun anEditLeavesAloneWhatItIsNotGiven() {
        val job = OutboxJob("1".repeat(32), peer, JobKind.Message, 10, thread = one, model = "gpt", effort = "high", permission = "ask", text = "Old", attachments = listOf(Attachment("n.txt", "text/plain", "", null, "lines")))
        val kept = edited(job, text = "New")!!
        assertEquals("New", kept.text)
        assertEquals("gpt", kept.model)
        assertEquals("high", kept.effort)
        assertEquals("ask", kept.permission)
        assertEquals(1, kept.attachments.size)
        assertEquals("", edited(job, text = "New", model = "")!!.model) // back to what the desktop chooses
        assertTrue(edited(job, text = "New", attachments = emptyList())!!.attachments.isEmpty())
        assertEquals("", edited(job, text = "New", effort = "")!!.effort)
    }

    // The desktop may have done the refused words already, so an edit of a settled job asks as a new
    // request. It keeps its place in the line.
    @Test fun anEditedRefusalAsksAsANewRequest() {
        val stuck = job("1".repeat(32), 10, one, JobState.Failed, text = "Old").copy(tries = 2)
        val kept = edited(stuck, text = "New")!!
        assertNotEquals(stuck.id, kept.id)
        assertEquals(stuck.created, kept.created)
        assertEquals(JobState.Waiting, kept.state)
        assertEquals(0, kept.tries)
        assertEquals(32, kept.id.length)
        val plain = job("2".repeat(32), 10, one, text = "Old")
        assertEquals(plain.id, edited(plain, text = "New")!!.id) // words never asked keep their request
    }

    @Test fun wordsOrAPictureAreNeededBeforeAnOrderGoesOut() {
        assertEquals("Write a message first.", jobError(job("1".repeat(32), 10, one)))
        assertEquals("Write a message first.", jobError(job("2".repeat(32), 10, one, text = "   ")))
        assertEquals(
            "Write a message first.",
            jobError(OutboxJob("3".repeat(32), peer, JobKind.NewThread, 10, project = "local")),
        )
        assertNull(jobError(job("4".repeat(32), 10, one, text = "One line")))
        assertNull(jobError(job("5".repeat(32), 10, one, attachments = listOf(Attachment("p.png", "image/png", "AA==", null)))))
        assertEquals(
            "Write something for your computer to do.",
            jobError(OutboxJob("4".repeat(32), peer, JobKind.Task, 10)),
        )
    }

    @Test fun aBusySendBecomesAQueueWithTheSameRequest() {
        val job = job("1".repeat(32), 10, one, text = "Later words")
        val next = settled(job, 2, Answer(409, "busy", sentence = "Wait for this turn before sending."))!!
        assertEquals(JobState.Waiting, next.state)
        assertEquals("queue", next.action)
        assertEquals(job.id, next.id) // the same request, so a desktop that remembers will not run it twice
        assertEquals("", next.reason)
        assertEquals(1, next.tries)
    }

    @Test fun aBusySendThatCarriesAPictureWaitsForTheNextRun() {
        val job = job("2".repeat(32), 10, one, text = "Later words", attachments = listOf(Attachment("p.png", "image/png", "AA==", null)))
        val next = settled(job, 2, Answer(409, "busy", sentence = "Wait for this turn before sending."))!!
        assertEquals(JobState.Waiting, next.state)
        assertEquals("send", next.action) // only send may carry pictures, so it cannot be queued
        assertEquals(job.id, next.id)
    }

    @Test fun aBusyTaskAndANewThreadKeepTheRefusal() {
        val task = OutboxJob("a".repeat(32), peer, JobKind.Task, 10, thread = one, text = "Run it")
        assertEquals(JobState.Failed, settled(task, 2, Answer(409, "busy", sentence = "Busy."))!!.state)
        val born = OutboxJob("a".repeat(32), peer, JobKind.NewThread, 10, project = one, text = "Start")
        assertEquals(JobState.Failed, settled(born, 2, Answer(409, "busy", sentence = "Busy."))!!.state)
    }

    // The composer lets a text file stand alone, and its words go into the message, so an order with no
    // typed words but a file is not an empty one.
    @Test fun aMessageOfOnlyATextFileHasWords() {
        val file = job("1".repeat(32), 10, one, attachments = listOf(Attachment("n.txt", "text/plain", "", null, "lines of its own")))
        assertNull(jobError(file))
        assertEquals("Write a message first.", jobError(job("2".repeat(32), 10, one)))
        assertNull(jobError(job("3".repeat(32), 10, one, attachments = listOf(Attachment("p.png", "image/png", "AA==", null)))))
    }

    // A message this round could not send, because it carries a picture and the thread was answering,
    // holds its own thread: the words behind it may not arrive first.
    @Test fun aTriedWaitingJobHoldsItsThread() {
        val first = job("1".repeat(32), 10, one, text = "With a picture", attachments = listOf(Attachment("p.png", "image/png", "AA==", null)))
        val later = job("2".repeat(32), 20, one, text = "Next")
        val elsewhere = job("3".repeat(32), 30, two, text = "Elsewhere")
        val rows = listOf(first, later, elsewhere)
        assertEquals(listOf(first.id, later.id, elsewhere.id), ready(rows).map { it.id })
        val asked = setOf("${first.id}${first.action}")
        assertEquals(listOf(elsewhere.id), ready(rows, asked).map { it.id })
    }

    @Test fun twoNewThreadsAskForTwoDifferentMessages() {
        val first = OutboxJob(id = "f".repeat(32), peer = "a".repeat(32), kind = JobKind.NewThread, created = 1L, text = "One")
        val second = first.copy(id = "e".repeat(32), created = 2L, text = "Two")
        assertEquals(created(first, "b".repeat(32)).id, created(first, "b".repeat(32)).id) // the same job asks the same way
        val other = created(second, "b".repeat(32)).id
        assertNotEquals(first.id, other)
        assertNotEquals(created(first, "b".repeat(32)).id, other)
        assertEquals(32, other.length)
        assertTrue(other.all { it in "0123456789abcdef" })
    }

    @Test fun onlyThreeActionsSurviveARead() {
        assertEquals("send", jobFrom(job("a".repeat(32), 10, one).copy(action = "shutdown").json().toString())!!.action)
        assertEquals("steer", jobFrom(job("a".repeat(32), 10, one).copy(action = "steer").json().toString())!!.action)
    }
}

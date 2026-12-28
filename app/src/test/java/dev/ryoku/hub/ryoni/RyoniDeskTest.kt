package dev.ryoku.hub.ryoni

import androidx.compose.runtime.snapshots.Snapshot
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.ui.Access
import dev.ryoku.hub.ui.NewChoice
import dev.ryoku.hub.ui.Computer
import dev.ryoku.hub.ui.PendingState
import dev.ryoku.hub.ui.PendingTurn
import dev.ryoku.hub.ui.ownKey
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.spec.SecretKeySpec

class RyoniDeskTest {
    @JvmField
    @Rule
    val dir = TemporaryFolder()

    private val peer = "a".repeat(32)
    private val other = "b".repeat(32)

    // A desktop that remembers what the phone asked for, so a send can be counted.
    private class Fake(var locked: Boolean = false, var trouble: LinkException? = null) {
        val paths = mutableListOf<String>()
        val bodies = mutableListOf<JSONObject>()
        val said = mutableListOf<String>()
        val done = mutableMapOf<String, String>()
        var paired = true // the person can take the computer off the phone mid-call
        var version = 2
        var thread = "b".repeat(32) // the thread a new task lands in
        var threadGone = false
        var title = "Notes"
        var projects = emptyList<Pair<String, String>>()
        var options: JSONObject? = null
        var usage: JSONObject? = null
        var gone = false // the work is done and the answer is lost on the way back
        var refused: LinkException? = null // one request fails before the desktop sees it
        var busyFor = ""
        var busyEvery = false // keep refusing it, until the test says the turn ended // this request is refused with busy, once
        private var burned = false
        var blocked: LinkException? = null // every request to a thread fails this way
        var made: JSONObject? = null // what a new thread answers, to break it on purpose
        var gate: CompletableDeferred<Unit>? = null
        var entered: CompletableDeferred<Unit>? = null
        var widest = 0
        var asked = 0
        private var inside = 0

        val index: JSONObject
            get() {
                val rows = JSONArray()
                if (!threadGone) rows.put(JSONObject("""{"id":"$thread","title":"$title","project":"local"}"""))
                return JSONObject()
                    .put(
                        "projects",
                        JSONArray().put(JSONObject("""{"id":"local","name":"This phone","local":true,"writable":true}"""))
                            .also { rows -> projects.forEach { (id, name) -> rows.put(JSONObject().put("id", id).put("name", name)) } },
                    ).put("threads", rows)
                    .put("tasks", JSONArray())
                    .put("version", version)
            }

        val call: DesktopCall = { path, body ->
            asked += 1
            inside += 1
            widest = maxOf(widest, inside)
            entered?.complete(Unit)
            gate?.await()
            inside -= 1
            trouble?.let { throw it }
            if (locked) throw LinkException("Unlock your desktop first", 403, "locked")
            paths += path
            val sent = body ?: JSONObject()
            bodies += sent
            val mark = sent.optString("request")
            when {
                path == "ryoni" -> {
                    index
                }

                path == "ryoni/engines" -> {
                    options ?: JSONObject(
                        """{"options":[{"id":"$thread","engine":"codex","model":"gpt","default":true,"efforts":["low","high"],"effort":"low"}]}""",
                  )
                }

                path == "ryoni/usage" -> {
                    usage ?: JSONObject("""{"usage":{"days":7,"totals":{}}}""")
                }

                path.startsWith("ryoni/projects/") -> {
                    thread = "b".repeat(32)
                    if (mark.isNotEmpty()) done[mark] = "born"
                    made ?: JSONObject("""{"thread":{"id":"$thread","title":"Notes"}}""")
                }

                path.startsWith("ryoni/threads/") -> {
                    if (busyFor.isNotEmpty() && mark == busyFor && (busyEvery || !burned)) {
                        burned = true
                        throw LinkException("Wait for this turn before sending.", 409, "busy", reached = true)
                    }
                    blocked?.let { throw it }
                    refused?.let {
                        refused = null
                        throw it
                    }
                    val text = sent.optString("text")
                    if (mark.isEmpty() || !done.containsKey(mark)) {
                        if (text.isNotEmpty()) said += text
                        if (mark.isNotEmpty()) done[mark] = text
                        if (gone) throw LinkException("The answer never arrived.", 0, "", reached = true)
                    }
                    JSONObject("""{"thread":{"id":"$thread"},"messages":[]}""")
                }

                else -> {
                    JSONObject("""{"threads":[]}""")
                }
            }
        }
    }

    // The words of a box outlive a killed app on the disk; the files picked beside them have to as well.
    @Test fun pickedFilesComeBackAfterTheAppWasKilled() = runBlocking {
        val note = Attachment("notes.txt", "text/plain", "", null, "only on this phone")
        // Made before the desk's own, or both write a first data key and one deletes the other's files.
        val disk = store()
        val where = desk(Fake(), this)
        val before = ConversationMemory()
        val watching = launch { before.keepFiles(where, listOf(peer)) }
        yield()
        before.media[ownKey(peer, "")] = listOf(note)
        before.media[ownKey(peer, other)] = listOf(note.copy(name = "more.txt"))
        // The same thread id on another computer is another box.
        before.media[ownKey("f".repeat(32), other)] = listOf(note.copy(name = "elsewhere.txt"))
        Snapshot.sendApplyNotifications()
        await { disk.files(peer).size == 2 }
        watching.cancel()
        val after = ConversationMemory()
        val reading = launch { after.keepFiles(desk(Fake(), this@runBlocking), listOf(peer)) }
        await { after.media.size == 2 }
        assertEquals(listOf(note), after.media[ownKey(peer, "")])
        assertEquals("more.txt", after.media[ownKey(peer, other)]?.single()?.name)
        after.media.clear()
        Snapshot.sendApplyNotifications()
        await { disk.files(peer).isEmpty() }
        reading.cancel()
    }

    // Edit takes the order out of the queue, so the page is the only holder of its words and choices.
    // Both have to still be there after Back, when the page is opened again.
    @Test fun anOrderTakenBackToEditKeepsItsWordsAndChoices() = runBlocking {
        val fake = Fake().also { it.paired = false }
        val where = desk(fake, this)
        where.keepChoice(peer, NewChoice(access = Access.Full).json())
        val job = where.add(order("Start here", permission = "ask"))
        val memory = ConversationMemory()
        val drafts = mutableMapOf<String, String>()
        takeBack(where, peer, job.id, drafts, memory)
        assertEquals(mapOf(ownKey(peer, "") to "Start here"), drafts)
        assertEquals(peer, memory.taskPeer.value)
        assertEquals("Start here", store().drafts(peer)[""])
        val chosen = NewChoice(project = "local", access = Access.Ask)
        assertEquals(chosen, memory.task.value)
        assertEquals(chosen, where.choice(peer)?.newChoice())
        assertTrue(store().allJobs().isEmpty())
        where.flush()
    }

    // The page said the computer was away, or did not list the thread just made, for up to half a minute
    // after the order had landed there.
    @Test fun aDeliveredOrderReadsItsComputersPageAgain() =
        runBlocking {
            val fake = Fake().also { it.threadGone = true }
            val where = desk(fake, this)
            fake.trouble = LinkException("Your computer is not answering.", reached = false)
            where.refresh(peer)
            where.add(order("Start here"))
            assertEquals(DeskLink.Away, where.state.value[peer]?.link)
            fake.trouble = null
            fake.threadGone = false
            where.deliverAll()
            await { where.state.value[peer]?.link == DeskLink.Live }
            assertEquals(listOf(fake.thread), where.state.value[peer]?.index?.threads?.map { it.id })
        }

    // A computer that removed this phone hands out a new id when it is paired again. What the phone
    // still owes it is the person's own and goes over; a request id the old pairing may have run does not
    // count under the new one, so that order waits in doubt.
    @Test fun theSameComputerPairedAgainKeepsWhatWasOwed() =
        runBlocking {
            val fresh = "f".repeat(32)
            val fake = Fake().also { it.paired = false }
            val disk = store()
            val where = desk(fake, this)
            val file = Attachment("notes.txt", "text/plain", "", null, "only on this phone")
            val quiet = where.add(order("Start here"), send = false)
            val asked = message("Perhaps sent").copy(state = JobState.Waiting, asked = true, tries = 1)
            disk.saveJob(asked)
            val share = where.keep(OutboxJob(id = "", peer = peer, kind = JobKind.Share, created = 2L, text = "a.txt"),
                send = false) { "body".byteInputStream() }
            where.keepFiles(peer, mapOf("" to listOf(file)))
            disk.saveFiles(peer, mapOf("" to listOf(file)))
            where.setDraft(peer, "", "half a sentence")

            where.moved(peer, fresh)

            assertTrue(disk.jobs(peer).isEmpty())
            assertEquals(mapOf("" to "half a sentence"), where.drafts(fresh))
            assertEquals(listOf(file), disk.files(fresh)[""])
            assertEquals("body", disk.openBlob(fresh, share.blob)!!.use { it.readBytes().decodeToString() })
            val after = desk(fake, this).also { it.wake() }
            val rows = after.jobs.value.associateBy { it.text }
            assertEquals(listOf(fresh, fresh), rows.values.map { it.peer })
            assertEquals(JobState.Waiting, rows.getValue("Start here").state)
            assertEquals(quiet.id, rows.getValue("Start here").id)
            assertEquals(JobState.Unsure, rows.getValue("Perhaps sent").state)
            assertEquals(listOf(fresh), after.shares.value.map { it.peer })
            // The desk that moved them holds the same, without reading the disk again.
            assertEquals(after.jobs.value.toSet(), where.jobs.value.toSet())
            where.flush()
        }

    // Threads are named anew too, so what was typed in one and not sent has no page left to stand on.
    @Test fun wordsTypedInAThreadOutliveThePairing() =
        runBlocking {
            val fresh = "f".repeat(32)
            val fake = Fake()
            val disk = store()
            val where = desk(fake, this)
            where.refresh(peer)
            val file = Attachment("notes.txt", "text/plain", "", null, "only on this phone")
            disk.saveFiles(peer, mapOf(other to listOf(file)))
            where.setDraft(peer, other, "half an answer")
            where.setDraft(peer, "", "half a new thread")

            where.moved(peer, fresh)

            val row = where.jobs.value.single()
            assertEquals(listOf(fresh, "half an answer", "Notes"), listOf(row.peer, row.text, row.threadTitle))
            assertEquals(JobState.Failed, row.state) // nobody asked for it to be sent
            assertEquals(listOf(file), row.attachments)
            assertEquals(mapOf("" to "half a new thread"), where.drafts(fresh))
            assertTrue(disk.files(fresh).isEmpty())
            where.flush()
        }

    // The folder was renamed for the new pairing and the app died before the orders in it were rewritten.
    @Test fun ordersOfAHalfMovedFolderAreFound() =
        runBlocking {
            val fresh = "f".repeat(32)
            assertTrue(store().saveJob(message("Waiting")))
            assertTrue(store().saveJob(message("Perhaps sent").copy(asked = true, tries = 1)))
            assertTrue(dir.root.resolve(peer).renameTo(dir.root.resolve(fresh)))
            val rows = store().allJobs().associateBy { it.text }
            assertEquals(setOf(fresh), rows.values.map { it.peer }.toSet())
            assertEquals(JobState.Waiting, rows.getValue("Waiting").state)
            assertEquals(JobState.Unsure, rows.getValue("Perhaps sent").state)
        }

    // The phone would not give its key at first. What it kept from before is found once it does.
    @Test fun aPhoneThatGivesItsKeyLaterKeepsWorkingInTheSameProcess() =
        runBlocking {
            val fake = Fake().also { it.paired = false }
            assertTrue(store().saveJob(message("From before")))
            var key = false
            val where = RyoniDesk({ if (key) store() else RyoniStore.made(dir.root, null) }, { null }, { "" }, scope = this)
            where.wake()
            assertTrue(where.jobs.value.isEmpty())
            key = true
            where.add(message("Written now"), send = false)
            assertEquals(setOf("From before", "Written now"), where.jobs.value.map { it.text }.toSet())
        }

    private fun desk(fake: Fake, scope: CoroutineScope, name: String = "") =
        RyoniDesk({ store() }, { id -> if (id == peer && fake.paired) fake.call else null }, { name }, scope = scope)

    private fun store() = RyoniStore.made(dir.root, SecretKeySpec(ByteArray(32) { (it + 3).toByte() }, "AES"))

    private fun message(text: String, thread: String = other) =
        OutboxJob(
            id = newJobId(),
            peer = peer,
            kind = JobKind.Message,
            created = 1L,
            thread = thread,
            threadTitle = "Notes",
            text = text,
      )

    private fun order(text: String, effort: String = "", permission: String = "") =
        OutboxJob(
            id = "",
            peer = peer,
            kind = JobKind.NewThread,
            created = 1L,
            project = "local",
            projectName = "This phone",
            threadTitle = "Notes",
            text = text,
            effort = effort,
            permission = permission,
      )

    // Sending runs on its own now, so a test waits for the desktop to answer instead of assuming the
    // call that queued the job also sent it. Six seconds is generous on an idle machine and only gets
    // used when the whole suite runs at once.
    private suspend fun await(what: () -> Boolean) {
        repeat(1200) {
            if (runCatching(what).getOrDefault(false)) return
            delay(5)
        }
        throw AssertionError("the phone never settled")
    }

    // Every sender the desk started here has finished, the extra pass it asked itself for too. A state
    // seen on the way can change again, and a sleep only hopes; this waits for the sending itself.
    private suspend fun CoroutineScope.sent() {
        while (true) {
            val running = coroutineContext.job.children.toList()
            if (running.isEmpty()) return
            running.joinAll()
        }
    }

    // Every new thread takes its own request id for its first message, so the second one is not
    // read as a copy of the first and dropped.
    // The desktop is answering that thread, so the words wait their turn on the desktop instead of
    // failing on the phone, and the rest of the queue keeps moving.
    // A page read from the phone is a guess until the computer answers, so it must not show a live page
    // that snaps to locked a second later.
    // Two computers with equal ids: an order made from a row reaches the computer of that row alone.
    @Test fun anOrderGoesToTheComputerOfItsRowOnly() =
        runBlocking {
            val first = Fake()
            val second = Fake()
            val there = "f".repeat(32)
            val desks = mapOf(peer to first, there to second)
            val where = RyoniDesk({ store() }, { id -> desks[id]?.call }, { "" }, scope = this)
            where.refresh(peer)
            where.refresh(there)
            val shown = listOf(Computer(peer, "desktop"), Computer(there, "laptop"))
            val rows = merged(shown, where.state.value).index!!.threads
            assertEquals(listOf(rows[0].id, rows[0].id), rows.map { it.id })
            val row = rows.single { it.peer == there }
            where.add(message("Only there", row.id).copy(peer = row.peer))
            await { where.jobs.value.isEmpty() }
            assertEquals(listOf("Only there"), second.said)
            assertTrue(first.said.isEmpty())
        }

    @Test fun aPageReadFromThePhoneOpensAsConnecting() =
        runBlocking {
            val warm = desk(Fake(), this)
            warm.refresh(peer)
            val cold = desk(Fake(locked = true), this)
            cold.open(peer)
            assertEquals(DeskLink.Connecting, cold.state.value.getValue(peer).link)
            assertEquals("Notes", cold.state.value.getValue(peer).index?.threads?.single()?.title)
        }

    @Test fun aPageReadAgainKeepsWhatThePhoneAlreadyKnows() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            fake.locked = true
            where.refresh(peer)
            val held = where.state.value.getValue(peer)
            assertEquals(DeskLink.Locked, held.link)
            where.open(peer)
            val after = where.state.value.getValue(peer)
            assertEquals(DeskLink.Locked, after.link)
            assertEquals(held.savedAt, after.savedAt)
            assertEquals(held.index, after.index)
        }

    // A delivery that runs before any page was opened still has to know what the desktop answers, or a
    // new thread with a chosen effort is refused on a desktop that would have taken it.
    @Test fun aDeliveryBeforeAnyPageReadStillKnowsWhatTheDesktopAnswers() =
        runBlocking {
            // The index, and its version, lands on the phone. The scope ends with this desk's sender, which
            // would otherwise still be queued and take the order below to its own fake desktop.
            coroutineScope { desk(Fake(), this).refresh(peer) }
            val fake = Fake()
            val where = desk(fake, this)
            assertTrue(store().saveJob(order("Start here", effort = "high").copy(id = "d".repeat(32))))
            where.deliver(peer)
            await { fake.bodies.any { it.has("effort") } }
            assertEquals("high", fake.bodies.first { it.has("effort") }.optString("effort"))
        }

    // A call that was in the air when the computer was removed writes nothing back.
    @Test fun anAnswerThatLandsAfterTheComputerIsGoneWritesNothing() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            fake.entered = CompletableDeferred()
            fake.gate = CompletableDeferred()
            val asking = launch { where.refresh(peer) }
            fake.entered!!.await()
            fake.paired = false // the pairing was taken off the phone mid-call
            where.forget(peer)
            fake.gate!!.complete(Unit)
            asking.join()
            assertNull(store().open(peer))
            assertTrue(where.state.value.isEmpty())
        }

    // The desktop says the thread itself is gone: the page goes with it and the screen is told its words.
    @Test fun aThreadThatCannotBeFoundAgainLosesItsPageAndSaysWhy() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.loadThread(peer, other)
            assertNotNull(store().thread(peer, other))
            fake.blocked = LinkException("That thread is closed.", 404, reached = true)
            val trouble = runCatching { where.loadThread(peer, other) }.exceptionOrNull()
            assertTrue(trouble is LinkException)
            assertEquals("That thread is closed.", trouble?.message)
            assertEquals(404, (trouble as LinkException?)!!.code)
            assertNull(store().thread(peer, other))
            assertEquals(DeskLink.Live, where.state.value.getValue(peer).link) // the computer answers, the thread does not
            fake.blocked = null
            assertNotNull(where.loadThread(peer, other)) // and the page comes back when it is asked for again
        }

    @Test fun aThreadReadWhileTheComputerSleepsKeepsItsPage() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.loadThread(peer, other)
            fake.locked = true
            assertNotNull(where.loadThread(peer, other)) // the saved copy, not a throw
            assertNotNull(store().thread(peer, other))
        }

    // The phone waking in the background asks for every computer with words to send, one after the other,
    // and says whether anything is left.
    @Test fun everyComputerWithOrdersIsDeliveredByOneCall() =
        runBlocking {
            val left = Fake()
            val right = Fake()
            val where = RyoniDesk({ store() }, { id -> if (id == peer) left.call else right.call }, { "desktop" }, scope = this)
            assertTrue(store().saveJob(message("Here")))
            assertTrue(store().saveJob(message("There", "c".repeat(32)).copy(peer = other, created = 2L)))
            assertFalse(where.deliverAll())
            assertEquals(listOf("Here"), left.said)
            assertEquals(listOf("There"), right.said)
            assertTrue(where.jobs.value.isEmpty())
        }

    @Test fun anOrderStillHeldBackIsReportedToThePhone() =
        runBlocking {
            val fake = Fake(locked = true)
            val where = desk(fake, this)
            assertTrue(store().saveJob(message("Hold")))
            assertTrue(where.deliverAll())
            assertEquals(JobState.Waiting, where.jobs.value.single().state)
        }

    // The picture message is refused while the thread answers and stays waiting here, so the plain
    // message behind it waits too rather than jumping the line.
    @Test fun aBusyPictureHoldsTheWordsBehindIt() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            val picture = "a1".repeat(16)
            fake.busyFor = picture
            fake.busyEvery = true
            where.add(message("With a picture").copy(id = picture, attachments = listOf(Attachment("p.png", "image/png", "AA==", null))))
            where.add(message("Next words").copy(created = 2L))
            sent()
            assertEquals(2, where.jobs.value.count { it.state == JobState.Waiting })
            assertTrue(fake.bodies.any { it.optString("request") == picture }) // it did reach the wall
            assertTrue(fake.said.isEmpty())
            fake.busyFor = ""
            where.deliver(peer)
            await { fake.said == listOf("With a picture", "Next words") }
        }

    // A page that failed to refresh has no work on it yet. Reading the phone's own copy must still show
    // what was remembered, and keep saying the computer is away.
    @Test fun aPageReadAfterAFailedRefreshStillShowsTheSavedWork() =
        runBlocking {
            desk(Fake(), this).refresh(peer)
            val cold = Fake()
            cold.trouble = LinkException("Your computer is not answering.")
            val where = desk(cold, this)
            where.refresh(peer)
            assertNull(where.state.value.getValue(peer).index)
            assertEquals(DeskLink.Away, where.state.value.getValue(peer).link)
            where.open(peer)
            assertNotNull(where.state.value.getValue(peer).index)
            assertEquals("Notes", where.state.value.getValue(peer).index?.threads?.single()?.title)
            assertEquals(DeskLink.Away, where.state.value.getValue(peer).link)
        }

    // Only 404 says the conversation is gone. A thread that is busy, or a prompt the desktop will not
    // take, keeps its saved page and only says why this read failed.
    @Test fun aThreadRefusingAReadKeepsItsPage() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.loadThread(peer, other)
            assertNotNull(store().thread(peer, other))
            fake.blocked = LinkException("Wait for this turn before reading this.", 409, reached = true)
            val trouble = runCatching { where.loadThread(peer, other) }.exceptionOrNull()
            assertTrue(trouble is LinkException)
            assertEquals("Wait for this turn before reading this.", trouble?.message)
            assertNotNull(store().thread(peer, other))
        }

    // Orders for a computer that is no longer on the phone are nobody's queue: the background pass must
    // say so, or it would be woken forever for words that can only be read or cleared here.
    @Test fun wordsForARemovedComputerDoNotHoldTheBackground() =
        runBlocking {
            val where = RyoniDesk({ store() }, { null }, { "desktop" }, scope = this)
            assertTrue(store().saveJob(message("Nowhere to go")))
            assertFalse(where.deliverAll())
            assertEquals(listOf("Nowhere to go"), where.jobs.value.map { it.text })
        }

    @Test fun anEditedOrderCanTakeItsFilesOffAndSetAnEffort() =
        runBlocking {
            val owed = message("With a picture").copy(attachments = listOf(Attachment("p.png", "image/png", "AA==", null)))
            assertTrue(store().saveJob(owed))
            val where = RyoniDesk({ store() }, { null }, { "desktop" }, scope = this) // no computer to send to
            val kept = where.edit(peer, owed.id, text = "Just words", files = emptyList(), effort = "high")
            assertEquals("Just words", kept.text)
            assertTrue(kept.attachments.isEmpty())
            assertEquals("high", kept.effort)
            assertEquals(JobState.Waiting, kept.state)
            assertEquals(listOf(kept.id), store().jobs(peer).map { it.id })
        }

    // A refused order that is changed asks as a new request, and only the new one is left on the phone.
    @Test fun anEditedRefusalLeavesOnlyTheNewOrderOnThePhone() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            fake.refused = LinkException("That thread is closed.", 404, reached = true)
            val job = where.add(message("Old words"))
            await { where.jobs.value.single().state == JobState.Failed }
            fake.blocked = LinkException("Your computer is not answering.")
            val kept = where.edit(peer, job.id, text = "New words")
            assertNotEquals(job.id, kept.id)
            await { store().jobs(peer).map { it.id } == listOf(kept.id) }
            assertEquals(listOf(kept.id), where.jobs.value.map { it.id })
        }

    // Rights called "default" are the desktop's own choice, so an older desktop is not being asked to
    // carry a field it has never met.
    @Test fun anOlderDesktopTakesTheDefaultRights() =
        runBlocking {
            val fake = Fake()
            fake.version = 1
            val where = desk(fake, this)
            where.add(order("Start here", permission = "default"))
            await { where.jobs.value.isEmpty() }
            assertTrue(fake.bodies.isNotEmpty())
            assertTrue(fake.bodies.none { it.has("permission") })
        }

    @Test fun aBusyThreadIsAskedAgainAsAQueueInTheSamePass() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            val queued = "e".repeat(32)
            fake.busyFor = queued
            where.add(message("Now"))
            where.add(message("Later").copy(id = queued, created = 2L))
            where.add(message("Elsewhere", "c".repeat(32)).copy(created = 3L))
            sent()
            assertEquals(listOf("Now", "Later", "Elsewhere"), fake.said)
            val tries = fake.bodies.filter { it.optString("text") == "Later" }.map { it.optString("action") }
            assertEquals(listOf("send", "queue"), tries)
            assertTrue(where.jobs.value.isEmpty())
            assertEquals(queued, fake.bodies.last { it.optString("text") == "Later" }.optString("request"))
        }

    // An older desktop does not say why it is busy, so the phone works it out: once words have landed
    // on a thread in this pass, the next ones of the same thread go straight to the queue.
    @Test fun anOlderDesktopSendsTheSecondMessageOfAThreadAsAQueue() =
        runBlocking {
            val fake = Fake()
            fake.version = 1
            val where = desk(fake, this)
            where.refresh(peer)
            // The first send is held until the second is queued: both belong to one pass of the sender.
            val held = CompletableDeferred<Unit>()
            fake.gate = held
            where.add(message("Now"))
            where.add(message("Later").copy(created = 2L))
            held.complete(Unit)
            await { where.jobs.value.isEmpty() }
            val actions = fake.bodies.filter { it.has("text") }.map { it.optString("action") }
            assertEquals(listOf("send", "queue"), actions)
            assertEquals(listOf("Now", "Later"), fake.said)
        }

    @Test fun twoNewThreadsInARowBothGetTheirWords() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.add(order("First words"))
            await { fake.said.size == 1 }
            where.add(order("Second words").copy(created = 2L))
            await { fake.said.size == 2 }
            assertEquals(listOf("First words", "Second words"), fake.said)
            val marks = fake.bodies.map { it.optString("request") }.filter { it.isNotEmpty() }
            assertEquals(4, marks.size)
            assertEquals(4, marks.distinct().size) // two orders and their two first messages, never a repeat
        }

    // The new thread page waits on its order and then opens the thread the order made.
    @Test fun aNewThreadSaysWhichThreadItMade() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            val job = where.add(order("First words"))
            await { where.jobs.value.isEmpty() }
            assertEquals(mapOf(job.id to fake.thread), where.made.value)
        }

    @Test fun theLastChoiceForANewThreadStaysWithItsComputer() =
        runBlocking {
            desk(Fake(), this).keepChoice(peer, JSONObject("""{"project":"local"}"""))
            val again = desk(Fake(), this)
            assertEquals("local", again.choice(peer)?.getString("project"))
            assertNull(again.choice(other))
            again.forget(peer)
            assertNull(desk(Fake(), this).choice(peer))
        }

    // An order with no answer keeps its request id, so sending it again writes the same file. Dropping
    // "the old one" after that leaves the words only in memory.
    @Test fun sendingAnUnansweredOrderAgainKeepsItOnThePhone() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            sent()
            // Lost every time: a desktop that keeps ids would take the words on the sender's next round,
            // which may come before this test has looked.
            fake.blocked = LinkException("The answer never arrived.", 0, "", reached = true)
            val job = where.add(message("Only copy"))
            sent()
            assertTrue(where.jobs.value.single().run { asked && state == JobState.Waiting })
            fake.paired = false // nothing is sent from here on, so nothing writes the file again
            where.retry(peer, job.id)
            assertEquals(listOf("Only copy"), store().allJobs().map { it.text })
        }

    @Test fun anAnswerLostOnTheWayBackAsksAgainWithTheSameRequest() =
        runBlocking {
            val fake = Fake()
            fake.gone = true // the desktop did the work and the answer was lost on the way back
            val where = desk(fake, this)
            where.refresh(peer)
            val job = where.add(message("Ship it"))
            assertEquals(JobState.Waiting, job.state) // the caller is not made to wait out the send
            await { fake.said.size == 1 }
            fake.gone = false
            where.deliver(peer)
            await { where.jobs.value.isEmpty() }
            val marks = fake.bodies.map { it.optString("request") }.filter { it.isNotEmpty() }
            assertTrue(marks.size >= 2)
            assertTrue(marks.all { it == job.id }) // always the same request id, so nothing lands twice
            assertEquals(1, fake.said.size) // one message in the thread, not two
        }

    @Test fun anOrderComesBackBeforeTheNetworkDoes() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            val held = CompletableDeferred<Unit>()
            fake.gate = held
            fake.entered = CompletableDeferred()
            val queued = where.add(message("Hold on")) // a 65 second request must not hold the screen
            assertEquals(JobState.Waiting, queued.state)
            fake.entered!!.await()
            assertFalse(held.isCompleted)
            held.complete(Unit)
            await { where.jobs.value.isEmpty() } // and the screen is told when it ends
            assertEquals(listOf("Hold on"), fake.said)
        }

    @Test fun aBusyOrderHoldsBackTheRestOfItsThreadOnly() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            fake.refused = LinkException("That thread is closed.", 404, reached = true)
            where.add(message("First"))
            sent()
            where.add(message("Later").copy(created = 2L)) // the same thread, newer
            where.add(message("Elsewhere", "c".repeat(32)).copy(created = 3L))
            sent()
            assertEquals(listOf("Elsewhere"), fake.said)
            assertEquals("That thread is closed.", where.jobs.value.first().reason) // the desktop's own words
            assertEquals(
                listOf("First" to JobState.Failed, "Later" to JobState.Waiting),
                where.jobs.value.map { it.text to it.state },
            )
            where.retry(peer, where.jobs.value.first().id)
            await { fake.said == listOf("Elsewhere", "First", "Later") } // the thread goes once its first order goes
        }

    @Test fun aPlainTimeoutEndsThePassForThatComputer() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            assertTrue(store().saveJob(message("Stuck")))
            assertTrue(store().saveJob(message("Later", "c".repeat(32))))
            fake.refused = LinkException("Your computer is not answering.") // no answer at all
            where.deliver(peer)
            sent()
            assertEquals(1, fake.paths.count { it.startsWith("ryoni/threads/") }) // it stopped trying
            assertEquals(2, where.jobs.value.count { it.state == JobState.Waiting })
        }

    @Test fun wordsThatCannotBeKeptAreNeverQueued() =
        runBlocking {
            val fake = Fake()
            val bare = RyoniStore.made(dir.root, null) // no key of its own, so nothing can be written
            val where = RyoniDesk({ bare }, { id -> if (id == peer) fake.call else null }, { "" }, scope = this)
            val trouble = runCatching { where.add(message("Nowhere")) }.exceptionOrNull()
            assertTrue(trouble is LinkException)
            assertEquals("Hub could not keep that on this phone. Nothing was sent.", trouble?.message)
            assertTrue(where.jobs.value.isEmpty())
            assertTrue(fake.paths.isEmpty()) // it never reached the computer either
        }

    @Test fun aNewThreadThatStopsBetweenItsTwoRequestsFinishesOnTheNextRun() =
        runBlocking {
            val fake = Fake()
            val first = desk(fake, this)
            first.refresh(peer)
            fake.blocked = LinkException("Your computer is not answering.") // the thread was made, the words never went
            first.add(order("Start here"))
            sent()
            assertEquals(JobKind.Message, first.jobs.value.single().kind)
            val left = first.jobs.value.single()
            assertEquals(other, left.thread)
            assertEquals(JobState.Waiting, left.state)
            assertTrue(fake.said.isEmpty())
            val owed = left.id

            fake.blocked = null
            val next = desk(fake, this)
            next.open(peer)
            next.deliver(peer)
            await { next.jobs.value.isEmpty() }
            assertEquals(listOf("Start here"), fake.said)
            // The id read from the file. The page read after the delivery carries none.
            assertEquals(owed, fake.bodies[fake.paths.indexOfLast { it.startsWith("ryoni/threads/") }].optString("request"))
            assertEquals(1, fake.paths.count { it.startsWith("ryoni/projects/") }) // the thread was made once
        }

    // Pairing again names every project anew. A new thread that waited goes to the project of the same name.
    @Test fun aWaitingThreadFindsItsProjectAfterPairingAgain() =
        runBlocking {
            val fake = Fake()
            val old = "d".repeat(32)
            val new = "e".repeat(32)
            assertTrue(store().saveJob(order("Start here").copy(id = newJobId(), project = old, projectName = "atlas", state = JobState.Failed)))
            assertTrue(store().saveJob(order("Elsewhere").copy(id = newJobId(), project = old, projectName = "gone", state = JobState.Failed)))
            fake.projects = listOf(new to "atlas")
            val where = desk(fake, this)
            where.wake()
            where.refresh(peer)
            // The refused one goes by itself, asked anew; the one whose project is not there stays.
            await { fake.said == listOf("Start here") }
            assertEquals(1, fake.paths.count { it.startsWith("ryoni/projects/$new") })
            await { where.jobs.value.map { it.text } == listOf("Elsewhere") }
            assertEquals(JobState.Failed, where.jobs.value.single().state)
            assertEquals(listOf(old), store().jobs(peer).map { it.project })
        }

    @Test fun aThreadThatTookWordsIsNamedOnce() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.add(message("Hello"))
            await { where.jobs.value.isEmpty() }
            assertEquals(setOf(other), where.answering(peer))
            assertTrue(where.answering(peer).isEmpty())
        }

    // The thread is made and the phone has no room left for the message that fills it.
    @Test fun aFullPhoneKeepsTheWordsOfANewThread() =
        runBlocking {
            val fake = Fake()
            val first = desk(fake, this)
            first.refresh(peer)
            val quiet = first.add(order("Start here"), send = false)
            val full = dir.root.resolve(peer).resolve("jobs").resolve(created(quiet, other).id + ".gcm")
            assertTrue(full.resolve("full").mkdirs())
            first.deliver(peer)
            await { first.jobs.value.single().state == JobState.Failed }
            assertTrue(fake.said.isEmpty())
            assertEquals(listOf("Start here"), store().jobs(peer).map { it.text })

            full.deleteRecursively()
            val next = desk(fake, this)
            next.open(peer)
            next.deliver(peer)
            await { next.jobs.value.isEmpty() }
            assertEquals(listOf("Start here"), fake.said)
            assertTrue(store().jobs(peer).isEmpty())
        }

    // A row this app cannot read, from a computer of another version, is no reason to fall over: the saved
    // page stays, and a saved page that cannot be read is none.
    @Test fun anAnswerThatCannotBeReadLeavesTheSavedPage() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            fake.thread = "not-an-id"
            where.refresh(peer)
            assertEquals(DeskLink.Away, where.state.value.getValue(peer).link)
            assertEquals(1, where.state.value.getValue(peer).index?.threads?.size)
            assertEquals("b".repeat(32), desk(fake, this).also { it.open(peer) }.state.value.getValue(peer).index?.threads?.single()?.id)

            assertTrue(store().saveIndex(peer, fake.index))
            assertNull(desk(fake, this).also { it.open(peer) }.state.value[peer]?.index)
        }

    @Test fun aThreadThatCannotBeFoundAgainKeepsItsWords() =
        runBlocking {
            val fake = Fake()
            fake.made = JSONObject("""{"thread":{"id":"not-an-id"}}""") // an answer the phone cannot read
            val where = desk(fake, this)
            where.refresh(peer)
            where.add(order("Build it"))
            await { where.jobs.value.single().state == JobState.Unsure }
            val stuck = where.jobs.value.single()
            assertEquals("Build it", stuck.text)
            assertEquals(JobKind.NewThread, stuck.kind) // still the same order, not a message to nowhere
            assertTrue(fake.said.isEmpty())
        }

    @Test fun aJobStillMarkedSendingIsNotProofTheDesktopDidTheWork() =
        runBlocking {
            val store = store()
            val stuck = message("Left mid-flight").copy(state = JobState.Sending)
            assertTrue(store.saveJob(stuck))
            val fake = Fake()
            val where = desk(fake, this)
            where.deliver(peer)
            await { where.jobs.value.single().state == JobState.Unsure }
            // Nothing is known about this desktop, so it cannot settle the order on its own.
            assertTrue(fake.said.isEmpty())
            assertTrue(where.state.value.isEmpty())

            where.refresh(peer)
            assertNotNull(where.retry(peer, stuck.id))
            await { fake.said.size == 1 }
            assertEquals(listOf("Left mid-flight"), fake.said)
            val marks = fake.bodies.map { it.optString("request") }.filter { it.isNotEmpty() }
            assertEquals(1, marks.size)
            assertNotEquals(stuck.id, marks.single()) // an unsure order goes out again as a new request
            await { where.jobs.value.isEmpty() }
        }

    @Test fun aPassWorksOnTheListItHoldsNotTheDisk() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            val kept = message("Written by hand")
            assertTrue(store().saveJob(kept)) // a job the desk never queued
            val hold = CompletableDeferred<Unit>()
            fake.gate = hold
            fake.entered = CompletableDeferred()
            where.deliver(peer)
            assertTrue(where.jobs.value.isEmpty())
            held(hold)
            assertTrue(fake.said.isEmpty())
            assertEquals(0, fake.paths.count { it.startsWith("ryoni/threads/") })
        }

    private fun held(what: CompletableDeferred<Unit>) = what.complete(Unit)

    // What waited and then went is handed on for its one line; what went straight out is not.
    @Test fun whatWaitedIsToldOfOnceItHasGone() =
        runBlocking {
            val fake = Fake()
            val told = mutableListOf<String>()
            val where = RyoniDesk({ store() }, { fake.call }, scope = this, went = { told += it.text })
            where.add(message("Straight out").copy(created = System.currentTimeMillis()))
            sent()
            assertTrue(told.isEmpty())
            fake.trouble = LinkException("offline", 0, "", reached = false)
            where.add(message("Had to wait").copy(created = System.currentTimeMillis()))
            sent()
            assertTrue(told.isEmpty())
            fake.trouble = null
            where.deliver(peer)
            sent()
            assertEquals(listOf("Had to wait"), told)
            where.flush()
        }

    // The computer has no name for a thread until it has words: the engine's "New conversation" from an
    // older desktop, nothing from a newer one. Neither may become the name of what was just asked.
    @Test fun anUnnamedThreadGoesByTheWordsItWasAsked() =
        runBlocking {
            for (unnamed in listOf("New conversation", "")) {
                val fake = Fake()
                val where = desk(fake, this)
                fake.made = JSONObject("""{"thread":{"id":"${"b".repeat(32)}","title":"$unnamed"}}""")
                fake.blocked = LinkException("offline", 0, "", reached = false) // the first message waits
                where.add(order("Fix the price list").copy(threadTitle = "Fix the price list"))
                sent()
                assertEquals("Fix the price list", where.jobs.value.single().threadTitle)
                fake.title = unnamed
                where.refresh(peer)
                sent()
                assertEquals("Fix the price list", where.state.value.getValue(peer).index!!.threads.single().title)
                // A thread nobody here asked anything of still has a word to tap.
                fake.thread = "c".repeat(32)
                where.refresh(peer)
                sent() // the pass a refresh starts may be holding the job
                assertEquals("Conversation", where.state.value.getValue(peer).index!!.threads.single().title)
                where.remove(peer, where.jobs.value.single().id)
                where.flush()
            }
        }

    // The sheet of a waiting order is open, perhaps on "Remove it?": the computer coming back must not send
    // it from under the question, nor anything written after it in the same thread.
    @Test fun anOpenSheetKeepsItsOrderAndTheThreadBehindItUntilItIsClosed() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            sent() // the pass a refresh starts is over before anything is written
            val first = where.add(message("First"), send = false)
            where.add(message("Second").copy(created = 2L), send = false)
            where.hold(listOf(first.id))
            assertTrue(where.deliverAll()) // still owed, so the background keeps its booking
            sent()
            assertTrue(fake.said.isEmpty())
            assertEquals(listOf(JobState.Waiting, JobState.Waiting), where.jobs.value.map { it.state })

            where.free(listOf(first.id))
            where.deliver(peer)
            sent()
            assertEquals(listOf("First", "Second"), fake.said)
            assertTrue(where.jobs.value.isEmpty())
            where.flush()
        }

    // The screen goes off with "Remove it?" up. The question is not answered yet, so the order waits for
    // the person to come back, and for no longer than that.
    @Test fun anOrderLeftUnderItsSheetWaitsAWhileAndNoLonger() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            sent()
            val order = where.add(message("Half decided"), send = false)
            where.hold(listOf(order.id))
            where.stepAway(peer, order.id, 60_000)
            // Not sent(): that waits for every child, the running wait too.
            assertTrue(where.deliverAll())
            assertTrue(fake.said.isEmpty())

            // Back within the time: the sheet holds it again, and the old time no longer runs.
            where.stepAway(peer, order.id, 1)
            where.hold(listOf(order.id))
            sent()
            assertTrue(fake.said.isEmpty())

            where.stepAway(peer, order.id, 1)
            sent()
            assertEquals(listOf("Half decided"), fake.said)
            where.flush()
        }

    // Only the running app knows that a sheet is open, so an app killed with one open owes nothing to it.
    @Test fun aKilledAppHoldsNothingBack() =
        runBlocking {
            val fake = Fake()
            val before = desk(fake, this)
            val order = before.add(message("Written under a sheet"), send = false)
            before.hold(listOf(order.id))

            val after = desk(fake, this)
            after.deliverAll()
            sent()
            assertEquals(listOf("Written under a sheet"), fake.said)
            before.flush()
            after.flush()
        }

    @Test fun lockedKeepsEverythingAndUnlockingSendsWhatWaited() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            fake.locked = true // the screen went to sleep with a message still owed
            where.add(message("Hold this"))
            sent()
            assertEquals(DeskLink.Locked, where.state.value.getValue(peer).link)
            assertEquals("desktop is locked.", deskNote(DeskLink.Locked, "desktop", ""))
            assertNotNull(where.state.value.getValue(peer).index)
            assertEquals(JobState.Waiting, where.jobs.value.single().state)
            assertTrue(fake.said.isEmpty())

            fake.locked = false
            where.refresh(peer)
            await { where.jobs.value.isEmpty() }
            assertEquals(DeskLink.Live, where.state.value.getValue(peer).link)
            assertEquals(listOf("Hold this"), fake.said)
        }

    @Test fun anOlderRefusalOfSharingSaysDeniedAndKeepsTheWords() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            assertNotNull(store().open(peer))
            fake.trouble = LinkException("Sharing is off for this feature", 403) // an older desktop's words
            where.refresh(peer)
            assertEquals(DeskLink.Denied, where.state.value.getValue(peer).link)
            assertNotNull(store().open(peer)) // the phone never had the page, so there is nothing to empty
            assertNotNull(where.state.value.getValue(peer).index)
        }

    @Test fun aLostPairingOrARefusalEmptiesTheWordsButKeepsTheOrders() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.loadThread(peer, other)
            val store = store()
            assertNotNull(store.thread(peer, other))
            fake.locked = true // the order cannot go out, so it stays on the phone
            where.add(message("Keep me"))
            sent()
            assertEquals(DeskLink.Locked, where.state.value.getValue(peer).link)
            assertEquals(JobState.Waiting, where.jobs.value.single().state)

            fake.locked = false
            fake.trouble = LinkException("Pair this computer again.", 401)
            where.refresh(peer)
            assertEquals(DeskLink.Unpaired, where.state.value.getValue(peer).link)
            assertNull(where.state.value.getValue(peer).index)
            assertNull(store.open(peer))
            assertNull(store.thread(peer, other))
            assertEquals(listOf("Keep me"), where.jobs.value.map { it.text })

            fake.trouble = LinkException("This computer is not sharing Ryoni.", 403, "denied")
            where.refresh(peer)
            assertEquals(DeskLink.Denied, where.state.value.getValue(peer).link)
            assertEquals("Ryoni is off for this phone on desktop.", deskNote(DeskLink.Denied, "desktop", "14:32"))
            assertEquals(listOf("Keep me"), where.jobs.value.map { it.text })
        }

    @Test fun anOfflineReasonSaysRyoniIsDownAndAnEmptyListDoesNot() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            fake.options = JSONObject("""{"options":[]}""")
            assertTrue(where.engines(peer).isEmpty())
            assertEquals(DeskLink.Live, where.state.value.getValue(peer).link) // an answer, not a failure

            fake.trouble = LinkException("Ryoni is not running.", 0, "offline", reached = true)
            assertTrue(where.engines(peer).isEmpty())
            assertEquals(DeskLink.EngineDown, where.state.value.getValue(peer).link)

            fake.trouble = null
            fake.options = null
            assertEquals(1, where.engines(peer).size)
            where.refresh(peer)
            assertEquals(DeskLink.Live, where.state.value.getValue(peer).link)
        }

    @Test fun enginesComeBackFreshAndAreRememberedForOffline() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            assertEquals(listOf("low", "high"), where.engines(peer).single().efforts)
            assertEquals(listOf("ryoni/engines"), fake.paths)
            // A page opens its picker from the file before it asks, so a new task can start offline.
            assertEquals(1, RyoniDesk({ store() }, { null }, scope = this).savedEngines(peer).size)
        }

    @Test fun theSavedPageOpensBeforeAnythingIsAskedFor() =
        runBlocking {
            val warm = desk(Fake(), this)
            warm.refresh(peer)
            warm.loadThread(peer, other)
            val cold = Fake()
            val where = desk(cold, this)
            where.open(peer)
            val page = where.state.value.getValue(peer)
            assertEquals(DeskLink.Connecting, page.link) // the phone has not asked yet, so it does not claim the page
            assertEquals("Notes", page.index?.threads?.single()?.title)
            assertTrue(page.savedAt > 0L)
            assertNotNull(where.thread(peer, other))
            assertTrue(cold.paths.isEmpty())
        }

    @Test fun aThreadThatWentAwayKeepsItsSavedPage() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.loadThread(peer, other)
            val store = store()
            assertNotNull(store.thread(peer, other))
            fake.threadGone = true
            where.refresh(peer)
            assertNotNull(store.thread(peer, other)) // the list dropping is not proof the words are gone

            val next = desk(fake, this)
            next.forget(peer)
            await { File(File(dir.root, peer), "threads").list().isNullOrEmpty() } // only a removed computer loses its pages
        }

    @Test fun aComputerThatIsGoneAsksForNothing() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(other)
            where.deliver(other)
            where.open(other)
            assertTrue(fake.paths.isEmpty())
            assertTrue(where.state.value.isEmpty())
        }

    @Test fun aForgottenComputerIsGoneFromMemoryAndDisk() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.add(message("Never sent"))
            where.setDraft(peer, other, "Half a thought")
            where.flush()
            where.forget(peer)
            assertTrue(where.jobs.value.isEmpty())
            assertTrue(where.state.value.isEmpty())
            // The words are gone by the time the computer is said to be gone. That telling is what judges the
            // run the phone booked for itself, and reading a moment early would leave a run kept for nothing.
            assertNull(store().open(peer))
            assertTrue(store().allJobs().isEmpty())
            assertTrue(where.drafts(peer).isEmpty())
            where.deliver(peer)
            sent()
            assertTrue(store().jobs(peer).isEmpty()) // nothing wrote itself back
            assertFalse(where.deliverAll()) // and the background has nothing left to wait for
        }

    // The person can remove a computer while its answer is on the way back. Whatever the sender does
    // with that answer must not put words on the phone again.
    @Test fun anAnswerForARemovedComputerPutsNoWordsBack() =
        runBlocking {
            lateinit var where: RyoniDesk
            coroutineScope {
                val answering: DesktopCall = { _, _ ->
                    where.forget(peer)
                    throw LinkException("Unlock your computer first.", 403, "locked")
                }
                where = RyoniDesk({ store() }, { answering }, { "" }, scope = this)
                where.add(message("Gone with the computer"))
            }
            assertTrue(store().allJobs().isEmpty())
            assertTrue(where.jobs.value.isEmpty())
            assertTrue(where.state.value.isEmpty())
        }

    // Removed between the phone picking a message up and marking it on the disk as going.
    @Test fun aComputerRemovedAsAMessageLeavesKeepsNothingOfIt() =
        runBlocking {
            val heavy = Attachment("big.png", "image/png", "A".repeat(2_000_000), null)
            repeat(6) { round ->
                lateinit var where: RyoniDesk
                coroutineScope {
                    where = desk(Fake(), this)
                    where.add(message("Round $round").copy(attachments = listOf(heavy)))
                    await { where.jobs.value.all { it.state == JobState.Sending } }
                    where.forget(peer)
                }
                assertTrue("round $round: back on disk", store().jobs(peer).isEmpty())
                assertTrue("round $round: back in memory", where.jobs.value.isEmpty())
            }
        }

    // Removed after the page read asked whether the computer is still there, before it wrote.
    @Test fun aPageThatAnswersAsTheComputerGoesIsNotWritten() =
        runBlocking {
            val fake = Fake()
            var last = false
            lateinit var where: RyoniDesk
            var going = false
            val answering: DesktopCall = { path, body -> fake.call(path, body).also { last = going } }
            where =
                RyoniDesk({ store() }, { _ ->
                    if (last) {
                        last = false
                        where.forget(peer)
                    }
                    answering
                }, { "" }, scope = this)
            going = true
            where.refresh(peer)
            assertNull(store().open(peer))
            assertTrue(where.state.value.isEmpty())
            where.loadThread(peer, other)
            assertNull(store().thread(peer, other))
            where.engines(peer)
            assertNull(store().engines(peer))
            where.loadUsage(peer)
            assertNull(store().usage(peer))
        }

    @Test fun typingIsHeldInMemoryAndWrittenWhenAsked() =
        runBlocking {
            val store = store()
            assertTrue(store.saveDrafts(peer, mapOf(other to "An older start", "c".repeat(32) to "Another chat")))
            val where = desk(Fake(), this)
            where.setDraft(peer, other, "Half a thought")
            assertEquals(
                mapOf(other to "Half a thought", "c".repeat(32) to "Another chat"),
                where.drafts(peer),
            ) // the typed text wins, and a box the phone has not touched is still there
            assertEquals(mapOf(other to "An older start", "c".repeat(32) to "Another chat"), store.drafts(peer))
            where.setDraft(peer, "c".repeat(32), "") // an emptied box is not kept
            where.flush()
            assertEquals(mapOf(other to "Half a thought"), store.drafts(peer))
            assertEquals(mapOf(other to "Half a thought"), where.drafts(peer))
        }

    @Test fun typingIsWrittenWhenThePhoneStopsAsking() =
        runBlocking {
            val where = desk(Fake(), this)
            where.setDraft(peer, other, "Slow typing")
            sent() // the write it booked for half a second after the last key
            assertEquals(mapOf(other to "Slow typing"), store().drafts(peer))
        }

    // Orders typed fast arrive while the phone is still reading its files. A second caller waits for
    // that read instead of going on with an empty list, so nothing queued is forgotten.
    @Test fun ordersQueuedAtOnceAreAllRemembered() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            (1..8).map { i -> launch { where.add(message("Word $i").copy(created = i.toLong())) } }.forEach { it.join() }
            // Some of them may be gone already: what has to hold is that every one of the eight was
            // remembered, so all eight reach the computer even though they were typed at once.
            await { fake.said.size == 8 }
            assertEquals((1..8).map { "Word $it" }.sorted(), fake.said.sorted())
            await { where.jobs.value.isEmpty() }
        }

    @Test fun oneSenderPerComputerAndOneMorePassAtTheEnd() =
        runBlocking {
            val fake = Fake(locked = true)
            val where = desk(fake, this)
            assertTrue(store().saveJob(message("Hold")))
            val held = CompletableDeferred<Unit>()
            fake.gate = held
            fake.entered = CompletableDeferred()
            where.deliver(peer)
            fake.entered!!.await()
            where.deliver(peer) // asked for a later pass instead of sending alongside the first
            assertEquals(1, fake.widest)
            held.complete(Unit)
            // Counted when the call goes out, so the job's answer is waited for too.
            await { fake.asked == 2 && where.jobs.value.single().state == JobState.Waiting }
            assertEquals(1, fake.widest) // went out twice, never at once
            assertEquals(JobState.Waiting, where.jobs.value.single().state)
        }

    // The app open on screen and a run the phone booked itself both reaching the same words at one moment.
    // The second caller joins the pass that is going instead of sending alongside it, and by the time its
    // later look comes the message has left, so nothing goes out a second time.
    @Test fun twoCallersAtOneMomentSendTheWordsOnce() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            assertTrue(store().saveJob(message("Once")))
            val held = CompletableDeferred<Unit>()
            fake.gate = held
            fake.entered = CompletableDeferred()
            val open = launch { where.deliver(peer) }
            fake.entered!!.await()
            where.deliverAll()
            assertEquals(1, fake.widest)
            held.complete(Unit)
            open.join()
            await { where.jobs.value.isEmpty() }
            assertEquals(1, fake.asked)
            assertEquals(listOf("Once"), fake.said)
        }

    @Test fun wordsTheDesktopMayHoldCannotBeChanged() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            await { where.state.value[peer]?.version == 2 } // a desktop that will not do the same work twice
            fake.trouble = LinkException("The answer never arrived.", 0, "", reached = true)
            val job = where.add(message("Never sent"))
            sent()
            assertTrue(where.jobs.value.single().asked) // the desktop had the words, the answer never came
            assertEquals(JobState.Waiting, where.jobs.value.single().state)
            val trouble = runCatching { runBlocking { where.edit(peer, job.id, "changed") } }.exceptionOrNull()
            assertTrue(trouble is LinkException)
            assertEquals("your computer may have this already.", trouble?.message)
            assertEquals("Never sent", where.jobs.value.single().text)
            assertEquals(job.id, where.jobs.value.single().id)

            // A definite answer that the desktop did nothing frees the words, with the same request id.
            fake.trouble = LinkException("Unlock your computer first.", 403, "locked")
            where.deliver(peer)
            sent()
            assertFalse(where.jobs.value.single().asked) // it said plainly that nothing was done
            where.edit(peer, job.id, "changed")
            assertEquals("changed", where.jobs.value.single().text)
            assertEquals(job.id, where.jobs.value.single().id)
        }

    @Test fun aStillRunningSendRefusesEditingRemovingAndRetrying() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            val held = CompletableDeferred<Unit>()
            fake.gate = held
            fake.entered = CompletableDeferred()
            where.add(message("Going out"))
            fake.entered!!.await()
            val stuck = where.jobs.value.single()
            assertEquals(JobState.Sending, stuck.state)
            val ways =
                listOf<suspend () -> Unit>(
                    { where.edit(peer, stuck.id, "x") },
                    { where.retry(peer, stuck.id) },
                    { where.remove(peer, stuck.id) },
                )
            ways.forEach { way ->
                val trouble =
                    assertThrows(LinkException::class.java) {
                        runBlocking { way() }
                  }
                assertEquals("Hub is still sending that message. Wait for it to finish.", trouble.message)
            }
            held.complete(Unit)
            await { where.jobs.value.isEmpty() }
            assertEquals(listOf("Going out"), fake.said)
        }

    // The sender can take a waiting job while the Edit sheet still holds the typed words. The sheet
    // must learn the desk refused, keep the words, and say the sentence the desk answered with.
    @Test fun typedWordsStayWhenTheSenderTookTheJob() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            val held = CompletableDeferred<Unit>()
            fake.gate = held
            fake.entered = CompletableDeferred()
            where.add(message("Going out"))
            fake.entered!!.await()
            val stuck = where.jobs.value.single()
            assertEquals(JobState.Sending, stuck.state)
            assertEquals(
                "Hub is still sending that message. Wait for it to finish.",
                saveTyped(where, peer, stuck.id, "new words", "Ryoni"),
            )
            assertEquals("Going out", where.jobs.value.single().text)
            held.complete(Unit)
            await { where.jobs.value.isEmpty() }
            // The task went out while the box was open: say what took it, not that the computer is mute.
            assertEquals("Ryoni may have this already.", saveTyped(where, peer, stuck.id, "new words", "Ryoni"))
        }

    @Test fun deletingTheCopiesKeepsWhatThePhoneStillOwes() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            where.loadThread(peer, other)
            where.engines(peer)
            where.loadUsage(peer)
            where.setDraft(peer, other, "Half a thought")
            where.flush()
            assertTrue(store().saveJob(message("Still to go").copy(id = "d".repeat(32))))

            where.clearCopies(peer)
            val live = where.state.value.getValue(peer)
            assertNull(live.index) // memory
            assertEquals(DeskLink.Connecting, live.link) // and the list is read again
            assertTrue(live.seen > 0)
            assertNull(store().open(peer)) // disk
            assertNull(store().thread(peer, other))
            assertNull(store().engines(peer))
            assertNull(store().usage(peer))
            assertEquals(listOf("Still to go"), store().jobs(peer).map { it.text })
            assertEquals(mapOf(other to "Half a thought"), store().drafts(peer))

            where.refresh(peer)
            assertNotNull(where.state.value.getValue(peer).index)
            await { where.jobs.value.isEmpty() }
        }

    @Test fun deletingTheCopiesAwayLeavesNoSavedHour() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            fake.trouble = LinkException("Your computer is not answering.")
            where.refresh(peer)
            where.clearCopies(peer)
            val away = where.state.value.getValue(peer)
            assertEquals(DeskLink.Away, away.link)
            assertEquals("desktop is away.", away.show("desktop"))
            assertTrue(away.seen > 0)
        }

    // With the saved list gone a restarted app does not know what the desktop keeps, and must not tell
    // the person to update it for an order it simply has not asked about yet.
    @Test fun aNewThreadWaitsWhenNothingSaysWhatTheDesktopKeeps() =
        runBlocking {
            assertTrue(store().saveJob(order("Start here", effort = "high").copy(id = "d".repeat(32))))
            val fake = Fake()
            val where = desk(fake, this)
            where.deliverAll()
            assertEquals(JobState.Waiting, where.jobs.value.single().state)
            assertTrue(fake.bodies.isEmpty())
            where.refresh(peer)
            await { where.jobs.value.isEmpty() }
            assertEquals(listOf("Start here"), fake.said)
        }

    @Test fun anOlderDesktopRefusesRightsItWasNeverGiven() =
        runBlocking {
            val fake = Fake()
            fake.version = 1
            val where = desk(fake, this, "desktop")
            where.refresh(peer)
            where.add(order("Work", effort = "high"))
            await { where.jobs.value.single().state == JobState.Failed }
            assertEquals("Update Ryoku on desktop to choose this from the phone.", where.jobs.value.single().reason)
            assertTrue(fake.bodies.none { it.has("effort") }) // the order never left the phone
            assertEquals(listOf("Work"), where.jobs.value.map { it.text }) // the words are still there

            fake.version = 2
            where.refresh(peer)
            where.retry(peer, where.jobs.value.single().id)
            await { fake.bodies.any { it.has("effort") } }
            assertEquals("high", fake.bodies.first { it.has("effort") }.optString("effort"))
        }

    @Test fun anUnansweredIndexKeepsThePageAlreadyShown() =
        runBlocking {
            val fake = Fake()
            val where = desk(fake, this)
            where.refresh(peer)
            assertEquals(2, where.state.value.getValue(peer).version)
            fake.trouble = LinkException("Your computer is not answering.")
            where.refresh(peer)
            assertEquals(DeskLink.Away, where.state.value.getValue(peer).link)
            assertEquals("Notes", where.state.value.getValue(peer).index?.threads?.single()?.title)
            assertTrue(where.state.value.getValue(peer).show("desktop").startsWith("desktop is away."))
        }

    // The line under the switch names the state, and the moment the phone wrote the words it shows.
    @Test fun everyLinkStateSaysItsOwnLine() {
        assertEquals("", deskNote(DeskLink.Live, "desktop", "14:32"))
        assertEquals("", deskNote(DeskLink.Connecting, "desktop", "14:32"))
        assertEquals("desktop is away. Saved 14:32.", deskNote(DeskLink.Away, "desktop", "14:32"))
        assertEquals("desktop is away.", deskNote(DeskLink.Away, "desktop", ""))
        assertEquals("desktop is locked. Saved 14:32.", deskNote(DeskLink.Locked, "desktop", "14:32"))
        assertEquals("desktop is locked.", deskNote(DeskLink.Locked, "desktop", ""))
        assertEquals("Ryoni is off for this phone on desktop.", deskNote(DeskLink.Denied, "desktop", "14:32"))
        assertEquals("desktop removed this phone. Pair it again.", deskNote(DeskLink.Unpaired, "desktop", "14:32"))
        assertEquals("Ryoni isn’t running on desktop. Saved 3 Mar 14:32.", deskNote(DeskLink.EngineDown, "desktop", "3 Mar 14:32"))
        assertEquals("Ryoni isn’t running on desktop.", deskNote(DeskLink.EngineDown, "desktop", ""))
    }

    // A page read from the file knows when it was written and what it waits on. An answer that just
    // came in is fresh, so the screen says nothing about a saved copy.
    @Test fun aSavedPageCarriesItsTimeAndAFreshAnswerDoesNot() =
        runBlocking {
            val made = "c".repeat(32)
            val turn = "d".repeat(32)
            val body = """{"thread":{"id":"$made","title":"Old note","project":"local","updated":1},"messages":[{"id":"$turn","text":"Kept","mine":true}],"reviews":[{"id":"$turn","thread":"$made","origin":"Ryoni","kind":"confirm","title":"Run it"}]}"""
            assertTrue(store().saveThread(peer, made, JSONObject(body)))
            val held = desk(Fake(), this).thread(peer, made)!!
            assertEquals("Kept", held.chat.turns.single().text)
            assertEquals("Old note", held.entry?.title)
            assertEquals(listOf(made), held.requests.map { it.thread })
            assertTrue(held.savedAt > 0L)

            val fake = Fake()
            fake.thread = made
            assertEquals(0L, desk(fake, this).loadThread(peer, made)!!.savedAt)
            assertTrue(fake.said.isEmpty()) // reading a page sends no order
        }

    // Home keeps the numbers it was last given, and loses them with the rest of the page.
    @Test fun usageComesFromTheFileAndGoesWithIt() =
        runBlocking {
            val fake = Fake()
            fake.usage = JSONObject("""{"usage":{"days":7,"conversations":2,"totals":{"tokens":4200}}}""")
            val where = desk(fake, this)
            val made = where.loadUsage(peer)!!
            assertEquals(4200L, made.usage.total)
            assertEquals(0L, made.savedAt)

            val held = desk(Fake(), this).usage(peer)!! // the same files, a desk made again
            assertEquals(4200L, held.usage.total)
            assertTrue(held.savedAt > 0L)

            fake.trouble = LinkException("Pair this computer again.", 401)
            where.refresh(peer)
            assertNull(desk(fake, this).usage(peer))
            assertTrue(fake.paths.count { it == "ryoni/usage" } >= 1)
        }

    // Words typed here are there for the next desk, which is what a phone restarted after a
    // force-stop needs. A screen closing hands them over without waiting for its own scope.
    @Test fun typedWordsComeBackOnANewDesk() =
        runBlocking {
            val where = desk(Fake(), this)
            where.setDraft(peer, other, "Half a thought")
            where.flushSoon()
            await { store().drafts(peer).isNotEmpty() }
            assertEquals(mapOf(other to "Half a thought"), desk(Fake(), this).drafts(peer))
        }

    // The page's rows come out of the queue as it stands: one per order, oldest first, every state in its
    // own words, and nothing from another thread or another computer. A job the computer was asked about
    // once is not settled, so its row says the words may already be there rather than offering an edit.
    @Test fun everyQueuedJobStateHasItsRow() {
        val elsewhere = "c".repeat(32)
        val rows = pendingTurns(
            listOf(
                message("Last").copy(created = 6L),
                message("First").copy(created = 1L),
                message("On the wire").copy(created = 2L, state = JobState.Sending),
                message("Asked once").copy(created = 3L, asked = true),
                message("In doubt").copy(created = 4L, state = JobState.Unsure),
                message("Refused").copy(created = 5L, state = JobState.Failed, reason = "That thread is closed."),
                message("Elsewhere", elsewhere).copy(created = 7L),
                message("A picture").copy(created = 8L, attachments = listOf(Attachment("a.png", "image/png", "AA", null))),
            ),
            peer, other, "desktop",
        )
        assertEquals(
            listOf("First", "On the wire", "Asked once", "In doubt", "Refused", "Last", "A picture"),
            rows.map { it.text },
        )
        assertEquals(
            listOf(PendingState.Waiting, PendingState.Sending, PendingState.Unsure, PendingState.Unsure,
                PendingState.Failed, PendingState.Waiting, PendingState.Waiting),
            rows.map { it.state },
        )
        assertEquals(
            listOf("desktop", "desktop", "desktop", "desktop", "That thread is closed.", "desktop", "desktop"),
            rows.map { it.note },
        )
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 1), rows.map { it.files })
    }

    // The list knows which threads have words waiting on them.
    @Test fun waitingThreadsAreFoundFromTheQueue() {
        val elsewhere = "c".repeat(32)
        val owed = owedThreads(listOf(message("Words"), message("Words again", elsewhere)), peer, "desktop")
        assertEquals(setOf(other, elsewhere), owed.keys)
        assertEquals(listOf("Words"), owed.getValue(other).map { it.text })
    }

    // A row the computer took stays until the page shows it, and each new turn takes one row, once.
    @Test fun aSentRowStaysUntilThePageShowsIt() {
        val first = PendingTurn("t", "Carry the flag", 0, PendingState.Sent, "")
        val picture = PendingTurn("p", "", 1, PendingState.Sent, "")
        val owed = Owed().took(listOf(first, picture), "1")
        assertEquals(listOf(first, picture), owed.page(listOf("0", "1"), emptyList()).rows)
        val one = owed.page(listOf("0", "1", "2"), emptyList())
        assertEquals(listOf(picture), one.rows)
        assertEquals("the same page again takes nothing more", listOf(picture), one.page(listOf("2"), emptyList()).rows)
        assertEquals(emptyList<PendingTurn>(), one.page(listOf("1", "2", "3"), emptyList()).rows)
        // A long thread drops old turns as new ones come, and the turn of then may be gone altogether.
        assertEquals(listOf(picture), owed.page(listOf("1", "2"), emptyList()).rows)
        assertEquals(emptyList<PendingTurn>(), owed.page(listOf("8", "9"), emptyList()).rows)
    }

    // The desktop's own queue panel shows what it queued, so the phone's row would be a second copy.
    @Test fun aRowTheDesktopQueuedIsNotShownTwice() {
        val running = PendingTurn("a", "Drum roll", 0, PendingState.Sent, "")
        val next = PendingTurn("b", "Second in line", 0, PendingState.Sent, "")
        val owed = Owed().took(listOf(running, next), "1")
        assertEquals(listOf(running), owed.page(listOf("1"), listOf("Second in line")).rows)
        assertEquals(listOf(running), owed.page(listOf("1"), listOf("Second in line\n\n[notes.txt]\nbody")).rows)
        assertEquals(listOf(running, next), owed.page(listOf("1"), listOf("Second")).rows)
    }

    // A turn behind one that failed goes nowhere until that one is dealt with.
    @Test fun aTurnBehindAFailedOneIsHeld() {
        val jobs = listOf(
            message("first").copy(created = 1, state = JobState.Failed, reason = "no"),
            message("second").copy(created = 2),
            message("elsewhere", "c".repeat(32)).copy(created = 3),
        )
        assertEquals(listOf(false, true), pendingTurns(jobs, peer, other, "desktop").map { it.held })
        assertFalse(pendingTurns(jobs, peer, "c".repeat(32), "desktop").single().held)
    }

    // A job the computer may have taken still waits under its own id. Asking to send it again must not
    // take its file off the disk.
    @Test fun sendingAWaitingJobAgainKeepsItOnThePhone() =
        runBlocking {
            assertTrue(store().saveJob(message("Only once").copy(asked = true, tries = 1)))
            val where = desk(Fake(), this)
            where.wake()
            where.retry(peer, where.jobs.value.single().id)
            // Before the sender has had its turn: a phone that dies here must still hold the words.
            assertEquals(listOf("Only once"), store().jobs(peer).map { it.text })
        }

    // Removed is removed: the sender may not pick a job up while it is being taken out.
    @Test fun aJobTheRemoveTookIsNeverSent() =
        runBlocking {
            val heavy = Attachment("big.png", "image/png", "A".repeat(2_000_000), null)
            repeat(8) { round ->
                val fake = Fake()
                val where = desk(fake, this)
                where.refresh(peer)
                val job = message("Take me back $round").copy(attachments = listOf(heavy))
                where.add(job)
                yield() // the sender starts
                val removed = runCatching { where.remove(peer, job.id) }.isSuccess
                sent()
                if (removed) {
                    assertTrue("round $round: removed, then sent", fake.said.isEmpty())
                    assertTrue("round $round: removed, then back on disk", store().jobs(peer).none { it.id == job.id })
                    assertTrue(where.jobs.value.none { it.id == job.id })
                } else await { where.jobs.value.isEmpty() }
            }
        }

}

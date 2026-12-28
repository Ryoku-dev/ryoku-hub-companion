package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.LinkException
import java.io.File
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShareOutboxTest {
    @JvmField
    @Rule
    val dir = TemporaryFolder()

    private val peer = "a".repeat(32)
    private val day = 24 * 60 * 60 * 1000L

    // A computer that counts what landed on it.
    private class Computer {
        var on = false
        var lost = false // it arrives and the answer does not come back
        var cut = false // the link breaks before the last of it left
        var gate: CompletableDeferred<Unit>? = null
        val landed = mutableListOf<String>()
        val files = mutableListOf<ByteArray>()
        val send: ShareSend = { job, file, _, landing ->
            if (!on) throw LinkException("away", 0, "", reached = false)
            gate?.await()
            if (cut) throw LinkException("broken", 0, "", reached = true)
            val bytes = if (job.sharedText) null else file()!!.use { it.readBytes() }
            landing()
            landed += job.text
            if (bytes != null) files += bytes
            if (lost) throw LinkException("no answer", 0, "", reached = true)
        }
    }

    private fun store() = RyoniStore.made(dir.root, SecretKeySpec(ByteArray(32) { (it + 3).toByte() }, "AES"))

    private fun desk(computer: Computer, scope: CoroutineScope) =
        RyoniDesk({ store() }, { id -> if (id == peer) ({ _, _ -> error("not a Ryoni call") }) else null }, { "desktop" },
            scope = scope, share = computer.send)

    private fun share(text: String, created: Long = 0L) =
        OutboxJob(id = "", peer = peer, kind = JobKind.Share, created = created, text = text)

    // Each run is one life of the app: leaving the scope is the phone killing it.
    private fun life(computer: Computer, work: suspend (RyoniDesk) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val desk = desk(computer, scope)
        desk.wake()
        work(desk)
        scope.coroutineContext[Job]!!.children.forEach { it.join() }
    }

    private suspend fun until(check: () -> Boolean) {
        repeat(200) { if (check()) return; delay(10) }
        assertTrue("never happened", check())
    }

    @Test fun aLinkSharedWhileAwayOutlivesTheAppAndGoesOnce() {
        val computer = Computer()
        life(computer) { it.keep(share("https://example.org/a")) }
        assertTrue(computer.landed.isEmpty())
        computer.on = true
        life(computer) { desk ->
            assertEquals(listOf("https://example.org/a"), desk.shares.value.map { it.text })
            // Ryoni's own lists never show it.
            assertTrue(desk.jobs.value.isEmpty())
            desk.deliver(peer)
            desk.deliver(peer)
            desk.deliverAll()
        }
        assertEquals(listOf("https://example.org/a"), computer.landed)
        life(computer) { assertTrue(it.shares.value.isEmpty()) }
    }

    @Test fun aFileIsSealedOnThePhoneAndArrivesWhole() {
        val computer = Computer()
        val bytes = ByteArray(700_000) { (it * 31).toByte() }
        life(computer) { it.keep(share("photo.jpg")) { bytes.inputStream() } }
        val kept = File(dir.root, "$peer/files").listFiles()!!.single().readBytes()
        assertTrue(kept.size > bytes.size)
        assertFalse(String(kept, Charsets.ISO_8859_1).contains(String(bytes.copyOfRange(0, 64), Charsets.ISO_8859_1)))
        computer.on = true
        life(computer) { it.deliver(peer) }
        assertArrayEquals(bytes, computer.files.single())
        assertTrue(File(dir.root, "$peer/files").listFiles()!!.isEmpty())
    }

    @Test fun aFileTooBigToKeepIsRefusedAtOnceAndLeavesNothing() {
        life(Computer()) { desk ->
            val huge = object : java.io.InputStream() {
                var left = keepLimit + 1
                override fun read() = 0
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (left == 0L) return -1
                    val n = minOf(len.toLong(), left).toInt()
                    left -= n
                    return n
                }
            }
            val refused = assertThrows(LinkException::class.java) { runBlocking { desk.keep(share("film.mkv")) { huge } } }
            assertTrue("film.mkv is over the 100 MB" in refused.message!!)
            assertTrue(desk.shares.value.isEmpty())
            assertTrue(File(dir.root, "$peer/files").listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun silenceAfterItLandedIsNeverSentAgainByItself() {
        val computer = Computer().apply { on = true; lost = true }
        life(computer) { it.keep(share("once")) }
        life(computer) { desk ->
            assertEquals(JobState.Unsure, desk.shares.value.single().state)
            desk.deliver(peer)
            desk.deliverAll()
        }
        assertEquals(listOf("once"), computer.landed)
    }

    @Test fun aLinkThatBreaksBeforeItLandedIsTriedAgain() {
        val computer = Computer().apply { on = true; cut = true }
        life(computer) { it.keep(share("big")) { ByteArray(10).inputStream() } }
        computer.cut = false
        life(computer) { desk ->
            assertEquals(JobState.Waiting, desk.shares.value.single().state)
            desk.deliver(peer)
        }
        assertEquals(listOf("big"), computer.landed)
    }

    @Test fun anAppKilledAsItLandedDoesNotSendItTwice() {
        val job = share("maybe there").copy(id = "c".repeat(32), created = System.currentTimeMillis(), state = JobState.Sending)
        assertTrue(store().saveJob(job))
        // A Ryoni that keeps request ids says nothing about the clipboard.
        assertTrue(store().saveIndex(peer, org.json.JSONObject("""{"version":2,"projects":[],"threads":[],"tasks":[]}""")))
        val computer = Computer().apply { on = true }
        life(computer) { desk ->
            desk.deliver(peer)
            assertEquals(JobState.Unsure, desk.shares.value.single().state)
        }
        assertTrue(computer.landed.isEmpty())
    }

    @Test fun wordsAWeekOldWaitForSendNow() {
        val computer = Computer().apply { on = true }
        val old = System.currentTimeMillis() - 8 * day
        var id = ""
        life(computer) { id = it.keep(share("last week", old)).id }
        life(computer) { desk -> desk.deliver(peer); desk.deliverAll() }
        assertTrue(computer.landed.isEmpty())
        assertFalse(holdsWork(listOf(share("last week", old))))
        assertTrue(holdsWork(listOf(share("today", System.currentTimeMillis()))))
        life(computer) { it.deliver(peer, id) }
        assertEquals(listOf("last week"), computer.landed)
    }

    @Test fun aShareNeverWaitsBehindAMessageAndRemoveStopsOneOnItsWay() {
        val message = OutboxJob(id = "1".repeat(32), peer = peer, kind = JobKind.Message, created = 1, thread = "d".repeat(32), text = "hi")
        val later = share("link", 2).copy(id = "2".repeat(32))
        assertEquals(later.id, ready(listOf(message, later), now = 3).first().id)

        val computer = Computer().apply { on = true; gate = CompletableDeferred() }
        life(computer) { desk ->
            val job = desk.keep(share("photo.jpg")) { ByteArray(10).inputStream() }
            until { desk.shares.value.singleOrNull()?.state == JobState.Sending }
            desk.remove(peer, job.id)
            computer.gate!!.complete(Unit)
            until { desk.shares.value.isEmpty() }
        }
        assertTrue(computer.landed.isEmpty())
        assertNull(store().jobs(peer).firstOrNull())
        assertTrue(File(dir.root, "$peer/files").listFiles()!!.isEmpty())
    }

    @Test fun aCopyNoOrderNamesGoesAtTheNextStart() {
        assertEquals(3L, store().saveBlob(peer, "e".repeat(32), "abc".byteInputStream(), 10))
        life(Computer()) { }
        assertTrue(File(dir.root, "$peer/files").listFiles()!!.isEmpty())
    }

    @Test fun aShareRemovedOnItsWayDoesNotComeBackIfTheAppDies() {
        val computer = Computer().apply { on = true; gate = CompletableDeferred() }
        life(computer) { desk ->
            val job = desk.keep(share("photo.jpg")) { ByteArray(10).inputStream() }
            until { desk.shares.value.singleOrNull()?.state == JobState.Sending }
            desk.remove(peer, job.id)
            // The phone dies here, before the send takes its next step: nothing may be left to send.
            assertNull(store().jobs(peer).firstOrNull())
            assertTrue(desk.shares.value.isEmpty())
            computer.gate!!.complete(Unit)
        }
        assertTrue(computer.landed.isEmpty())
    }

    // A real upload blocks its thread: cancelling the sender does not stop it between two pieces.
    @Test fun aComputerRemovedDuringASendLeavesNothingOfItOnThePhone() {
        val reached = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        var landed = false
        val send: ShareSend = { _, _, _, landing ->
            reached.countDown()
            release.await()
            landing()
            coroutineContext.ensureActive()
            landed = true
        }
        runBlocking {
            val scope = CoroutineScope(coroutineContext + Job() + kotlinx.coroutines.Dispatchers.IO)
            val desk = RyoniDesk({ store() }, { { _, _ -> error("not a Ryoni call") } }, { "desktop" }, scope = scope, share = send)
            desk.keep(share("photo.jpg")) { ByteArray(10).inputStream() }
            assertTrue(reached.await(5, java.util.concurrent.TimeUnit.SECONDS))
            desk.forget(peer)
            release.countDown()
            scope.coroutineContext[Job]!!.children.forEach { it.join() }
        }
        assertFalse(landed)
        assertFalse(File(dir.root, peer).exists())
    }

    @Test fun aSendThatCannotBeMarkedOnAFullPhoneSaysSoInsteadOfWaiting() {
        val computer = Computer()
        var id = ""
        life(computer) { id = it.keep(share("words")).id }
        // Nothing more can be written to this order's file.
        assertTrue(File(dir.root, "$peer/jobs/$id.gcm.tmp/full").mkdirs())
        computer.on = true
        life(computer) { desk ->
            desk.deliver(peer)
            until { desk.shares.value.singleOrNull()?.let { it.tries == 2 && it.state != JobState.Sending } == true }
            assertEquals(JobState.Failed, desk.shares.value.single().state)
            assertTrue("could not keep" in desk.shares.value.single().reason)
        }
        assertTrue(computer.landed.isEmpty())
    }

    @Test fun filesSharedTogetherGoInTheOrderTheyWereShared() {
        val names = List(8) { "photo-$it.jpg" }
        assertEquals(names, ready(shareOrders(peer, names, 1_000), now = 2_000).map { it.text })
    }

    // The Files page lists what was sent, also when the background sent it and no screen was open.
    @Test fun aFileThatArrivedIsToldSoItCanBeListed() {
        val computer = Computer().apply { on = true }
        val listed = mutableListOf<String>()
        runBlocking {
            val scope = CoroutineScope(coroutineContext + Job())
            val desk = RyoniDesk({ store() }, { { _, _ -> error("not a Ryoni call") } }, { "desktop" },
                scope = scope, share = computer.send, sent = { listed += it.text })
            desk.keep(share("photo.jpg")) { ByteArray(10).inputStream() }
            desk.keep(share("words"))
            scope.coroutineContext[Job]!!.children.forEach { it.join() }
        }
        assertEquals(listOf("photo.jpg"), listed)
    }

    // Several files are kept before the first goes, so "nothing was sent" stays true when one cannot be kept.
    @Test fun nothingLeavesWhileTheRestIsStillBeingKept() {
        val computer = Computer().apply { on = true }
        life(computer) { it.keep(share("first"), send = false) }
        assertTrue(computer.landed.isEmpty())
        life(computer) { it.deliver(peer) }
        assertEquals(listOf("first"), computer.landed)
    }

    @Test fun aPhoneWithoutRoomForACopySendsStraightFromTheFile() {
        val mb = 1024L * 1024
        assertTrue(keepable(listOf(90 * mb), 1000 * mb))
        assertTrue(keepable(emptyList(), 1000 * mb))
        assertFalse(keepable(listOf(90 * mb), 50 * mb))
        assertFalse(keepable(listOf(60 * mb, 60 * mb), 100 * mb))
        assertFalse(keepable(listOf(-1L), 1000 * mb))
    }

    @Test fun oneTooBigAmongSeveralSaysNoneAreKept() {
        assertTrue("none of these are kept" in overLimit("film.mkv", "desktop", 3))
        assertFalse("none of these" in overLimit("film.mkv", "desktop", 1))
    }

    // The card's copy is on the disk before its computer has answered, so a force-stop on a slow line
    // loses nothing. Until then nobody pressed Send, so the sender leaves it alone.
    @Test fun aCopyMadeBeforeTheAnswerWaitsForTheCard() {
        val computer = Computer().also { it.on = true }
        life(computer) { desk ->
            val order = share("for the card").copy(id = "1".repeat(32))
            desk.hold(listOf(order.id))
            desk.keep(order, send = false)
            desk.deliver(peer)
            desk.deliverAll()
            assertTrue(computer.landed.isEmpty())
        }
        // The app was stopped with the card open: it goes like any other kept share.
        life(computer) { desk ->
            desk.deliverAll()
            until { computer.landed == listOf("for the card") }
        }
        life(computer) { desk ->
            val order = share("handed over").copy(id = "2".repeat(32))
            desk.hold(listOf(order.id))
            desk.keep(order, send = false)
            desk.free(listOf(order.id))
            desk.deliver(peer)
            until { computer.landed.size == 2 }
        }
    }

    @Test fun theCardKeepsItsCopyUntilTheComputerAnswers() {
        fun after(open: Boolean = false, asking: Boolean = false, kept: Boolean = false, aside: Boolean = false) =
            cardCopy(open, asking, kept, aside)
        assertEquals(CardCopy.KeepAside, after(asking = true))
        assertEquals(CardCopy.Leave, after(asking = true, kept = true, aside = true))
        // It can take it: the card waits for Send, as it always did.
        assertEquals(CardCopy.Drop, after(open = true, kept = true, aside = true))
        assertEquals(CardCopy.Leave, after(open = true))
        // It cannot: the copy goes by itself.
        assertEquals(CardCopy.Hand, after(kept = true, aside = true))
        assertEquals(CardCopy.Keep, after())
        assertEquals(CardCopy.Leave, after(kept = true))
    }
}

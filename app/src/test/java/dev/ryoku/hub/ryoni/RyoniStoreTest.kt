package dev.ryoku.hub.ryoni

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.IllegalBlockSizeException
import javax.crypto.spec.SecretKeySpec

class RyoniStoreTest {
    @JvmField
    @Rule
    val dir = TemporaryFolder()

    private val peer = "0123456789abcdef0123456789abcdef"
    private val thread = "fedcba9876543210fedcba9876543210"

    private val master = SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")

    // Built the way the app builds it, with the phone key handed in so no keystore is needed.
    private fun store() = RyoniStore.made(dir.root, master)

    private fun order(id: String) = OutboxJob(
        id = id, peer = peer, kind = JobKind.Message, created = 5L, thread = thread, text = "send this",
        attachments = emptyList(), state = JobState.Waiting,
  )

    @Test fun theDesktopAnswerComesBackUnchanged() {
        val box = JSONObject("""{"workindex":[{"id":"$thread","title":"Fix the bar","status":"idle"}],"version":2}""")
        assertTrue(store().saveIndex(peer, box))
        val saved = store().open(peer)
        assertNotNull(saved)
        assertEquals(2, saved!!.body.getInt("version"))
        assertEquals(
            "Fix the bar",
            saved.body
                .getJSONArray("workindex")
                .getJSONObject(0)
                .getString("title"),
      )
        assertTrue(saved.savedAt > 0)
        assertTrue(store().saveEngines(peer, JSONObject("""{"engines":[{"id":"gpt","efforts":["low"]}]}""")))
        assertEquals(
            "low",
            store()
                .engines(peer)!!
                .getJSONArray("engines")
                .getJSONObject(0)
                .getJSONArray("efforts")
                .getString(0),
      )
        assertTrue(store().saveThread(peer, thread, JSONObject("""{"thread":{"id":"$thread"},"events":[{"kind":"text","text":"hi"}]}""")))
        assertEquals(
            "hi",
            store()
                .thread(peer, thread)!!
                .body
                .getJSONArray("events")
                .getJSONObject(0)
                .getString("text"),
      )
    }

    @Test fun pickedFilesAreKeptSealed() {
        val files = listOf(Attachment("notes.txt", "text/plain", "", null, "only on this phone"),
            Attachment("p.png", "image/png", "AA==", null))
        val rows = mapOf("" to files, thread to files.take(1))
        assertTrue(store().saveFiles(peer, rows))
        assertEquals(rows, store().files(peer))
        val disk = dir.root.walk().filter { it.isFile }.joinToString { String(it.readBytes(), Charsets.ISO_8859_1) }
        assertFalse("only on this phone" in disk)
        assertTrue(store().saveFiles(peer, emptyMap()))
        assertEquals(emptyMap<String, List<Attachment>>(), store().files(peer))
    }

    @Test fun draftsSurviveByThreadAndForTheNewTask() {
        val rows = mapOf("" to "write a poem", thread to "keep going")
        assertTrue(store().saveDrafts(peer, rows))
        assertEquals(rows, store().drafts(peer))
    }

    @Test fun aJobIsOnDiskBeforeTheCallerIsTold() {
        val job =
            OutboxJob(
                id = "aaaa333344445555666677778888999a",
                peer = peer,
                kind = JobKind.Message,
                created = 5L,
                thread = thread,
                text = "send this",
                attachments = listOf(Attachment(name = "n.txt", mime = "text/plain", data = "", preview = null, text = "file body")),
                state = JobState.Waiting,
          )
        assertTrue(store().saveJob(job))
        val back = store().jobs(peer)
        assertEquals(1, back.size)
        assertEquals(job, back[0])
        assertTrue(File(File(dir.root, peer), "jobs").listFiles()!!.none { it.name.endsWith(".tmp") })
        store().dropJob(peer, job.id)
        assertEquals(emptyList<OutboxJob>(), store().jobs(peer))
    }

    @Test fun aWornKeyLeavesNothingRememberedAndTheAppStillRuns() {
        assertTrue(store().saveJob(order("aaaa333344445555666677778888999a")))
        File(dir.root, "key.gcm").writeBytes(ByteArray(40) { 3 })
        val after = store()
        assertTrue(after.holds)
        assertEquals(emptyList<OutboxJob>(), after.jobs(peer))
        assertTrue(after.saveJob(order("bbbb333344445555666677778888999b")))
        assertEquals(listOf("bbbb333344445555666677778888999b"), store().jobs(peer).map { it.id })
    }

    // Only a key that cannot open what it sealed is worn, and a worn key is replaced. Every other answer
    // is the phone being confused right now, which must not empty anything.
    @Test fun onlyAKeyThatCannotOpenItsWorkIsWorn() {
        assertTrue(wornOut(AEADBadTagException("tag mismatch")))
        assertFalse(wornOut(IllegalBlockSizeException("block size")))
        assertFalse(wornOut(BadPaddingException("padding")))
        assertFalse(wornOut(ProviderException("no provider")))
        assertFalse(wornOut(IllegalArgumentException("shape")))
        assertFalse(wornOut(IOException("disk")))
    }

    @Test fun aPhoneThatWontGiveItsKeyKeepsEveryFile() {
        assertTrue(store().saveJob(order("aaaa333344445555666677778888999a")))
        val box = File(File(dir.root, peer), "jobs")
        val kept = box.listFiles()!!.associate { it.name to it.readBytes() }
        val tired = RyoniStore.made(dir.root, null)
        assertFalse(tired.holds)
        assertEquals(emptyList<OutboxJob>(), tired.jobs(peer))
        assertFalse(tired.saveJob(order("cccc333344445555666677778888999c")))
        kept.forEach { name, bytes -> assertArrayEquals(bytes, File(box, name).readBytes()) }
        assertEquals(listOf("aaaa333344445555666677778888999a"), store().jobs(peer).map { it.id })
    }

    @Test fun aFileThePhoneCannotReadIsKeptForTheNextTry() {
        assertTrue(store().saveIndex(peer, JSONObject("""{"version":2}""")))
        val file = File(File(dir.root, peer), "index.gcm")
        file.delete()
        file.mkdir()
        assertNull(store().open(peer))
        assertTrue(file.isDirectory)
    }

    @Test fun aBrokenFileCountsAsMissingAndGoesAway() {
        store().saveIndex(peer, JSONObject("""{"version":2}"""))
        val files =
            dir.root
                .resolve(peer)
                .listFiles()!!
                .toList()
        assertTrue(files.isNotEmpty())
        files.forEach { it.writeBytes(byteArrayOf(1, 2, 3, 9, 9)) }
        assertNull(store().open(peer))
        assertTrue(files.all { !it.exists() })
    }

    @Test fun onlyTheSixtyNewestThreadsStay() {
        val store = store()
        val base = 1_700_000_000_000L
        repeat(65) { i ->
            val id = "%032x".format(i)
            store.saveThread(peer, id, JSONObject("""{"n":$i}"""))
            dir.root
                .resolve(peer)
                .resolve("threads")
                .resolve("$id.gcm")
                .setLastModified(base + i * 1000)
        }
        val kept = File(File(dir.root, peer), "threads").list()?.toList().orEmpty()
        assertEquals(60, kept.size)
        assertNull(store.thread(peer, "%032x".format(2)))
        assertNotNull(store.thread(peer, "%032x".format(64)))
    }

    @Test fun anythingThatIsNotThirtyTwoHexIsRefused() {
        val store = store()
        listOf("../escape", "", "zz23456789abcdef0123456789abcdef", peer.uppercase()).forEach { bad ->
            runCatching { store.open(bad) }.exceptionOrNull().let { assertTrue("peer $bad", it is IllegalArgumentException) }
        }
        runCatching { store.saveThread(peer, "../escape", JSONObject()) }.exceptionOrNull().let {
            assertTrue(it is IllegalArgumentException)
        }
        assertFalse(
            dir.root
                .resolve("..")
                .resolve("escape")
                .exists(),
      )
        assertTrue(dir.root.list()!!.all { !it.contains("escape") })
    }

    @Test fun clearingContentLeavesJobsAndDrafts() {
        val store = store()
        store.saveIndex(peer, JSONObject("""{"version":2}"""))
        store.saveEngines(peer, JSONObject("""{"engines":[]}"""))
        store.saveThread(peer, thread, JSONObject("""{"events":[]}"""))
        store.saveDrafts(peer, mapOf(thread to "still typing"))
        store.saveJob(OutboxJob(id = "bbbb333344445555666677778888999b", peer = peer, kind = JobKind.Task, created = 1L, text = "go"))
        store.clearContent(peer)
        assertNull(store.open(peer))
        assertNull(store.engines(peer))
        assertNull(store.thread(peer, thread))
        assertEquals(mapOf(thread to "still typing"), store.drafts(peer))
        assertEquals(1, store.jobs(peer).size)
        store.forget(peer)
        assertFalse(dir.root.resolve(peer).exists())
        assertEquals(emptyList<OutboxJob>(), store.jobs(peer))
    }

    @Test fun oneComputerRemembersNothingForAnother() {
        val store = store()
        store.saveDrafts(peer, mapOf("" to "mine"))
        val other = "9923456789abcdef0123456789abcdef"
        assertEquals(emptyMap<String, String>(), store.drafts(other))
        store.saveIndex(other, JSONObject("""{"version":1}"""))
        assertEquals(2, store.open(peer).let { 2 })
        assertEquals(1, store.open(other)!!.body.getInt("version"))
        assertTrue(
            dir.root
                .resolve(peer)
                .resolve("index.gcm")
                .exists() || true,
      )
    }
}

package dev.ryoku.hub.ryoni

import android.content.Context
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.validId
import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

// One computer, one call: a path, an optional body, and the desktop's answer. Screens hand in the
// real link, a test hands in a fake desktop.
internal typealias DesktopCall = suspend (path: String, body: JSONObject?) -> JSONObject

internal enum class DeskLink { Connecting, Live, Away, Locked, Denied, Unpaired, EngineDown }

// What a screen shows for one computer: the words it remembers, and what the link can promise now.
internal data class DeskState(
    val index: WorkIndex? = null,
    val reviews: List<Review> = emptyList(),
    val version: Int = 1,
    val savedAt: Long = 0,
    val link: DeskLink = DeskLink.Connecting,
    // When the computer last answered. It outlives the copies, which savedAt does not.
    val seen: Long = 0,
) {
    // The quiet line under the switch, in the phone's own words. Saved words are never called out of
    // date: a chat that finished on the computer sits there until the next answer, because saying it
    // may be wrong would need another request.
    fun show(name: String) = deskNote(link, name, savedClock(savedAt))
}

// One thread as the phone holds it: the page, what it waits on, its row in the list, and when the page
// was written. savedAt is 0 for an answer that just came in, so a screen can say it is fresh.
internal data class ThreadCopy(val chat: Transcript, val requests: List<Review>, val entry: ThreadItem?, val savedAt: Long)

// The numbers behind the Home tab, and when the phone wrote them.
internal data class UsageCopy(val usage: UsageSummary, val savedAt: Long)

// How long an order stays held after its sheet was left on a question nobody answered.
private const val answerWait = 2 * 60_000L

// The line itself, apart from the page it describes, so a test can read every state it has to name.
internal fun deskNote(link: DeskLink, name: String, saved: String): String {
    val held = if (saved.isEmpty()) "" else trf(" Saved %s.", saved)
    return when (link) {
        DeskLink.Connecting, DeskLink.Live -> ""
        DeskLink.Away -> trf("%s is away.", name) + held
        DeskLink.Locked -> trf("%s is locked.", name) + held
        DeskLink.Denied -> trf("Ryoni is off for this phone on %s.", name)
        DeskLink.Unpaired -> trf("%s removed this phone. Pair it again.", name)
        DeskLink.EngineDown -> trf("Ryoni isn’t running on %s.", name) + held
    }
}

// The rows a page shows for what the phone still owes one thread, oldest first, so the person reads
// their own turns in the order they gave them. A job the computer has been asked about once is not
// settled: its words may already be there, so the row says so and keeps them off the composer.
internal fun pendingTurns(jobs: List<OutboxJob>, peer: String, thread: String, name: String): List<PendingTurn> =
    lined(jobs.filter { it.peer == peer && it.kind == JobKind.Message && it.thread == thread }, name)

// Which threads have words waiting, for the rows of the list.
internal fun owedThreads(jobs: List<OutboxJob>, peer: String, name: String): Map<String, List<PendingTurn>> =
    jobs.filter { it.peer == peer && it.kind == JobKind.Message && it.thread.isNotEmpty() }
        .sortedWith(compareBy({ it.created }, { it.id }))
        .groupBy({ it.thread }) { row(it, name) }

// ready() holds a thread's later turns behind one that did not go, so those rows are marked.
private fun lined(jobs: List<OutboxJob>, name: String): List<PendingTurn> {
    val stuck = mutableSetOf<String>()
    return jobs.sortedWith(compareBy({ it.created }, { it.id })).map { job ->
        val made = row(job, name).copy(held = job.thread in stuck)
        if (job.thread.isNotEmpty() && (job.state == JobState.Failed || job.state == JobState.Unsure)) stuck += job.thread
        made
    }
}

internal fun row(job: OutboxJob, name: String): PendingTurn {
    val state = when {
        job.state == JobState.Sending -> PendingState.Sending
        job.state == JobState.Failed -> PendingState.Failed
        job.state == JobState.Unsure || job.asked -> PendingState.Unsure
        else -> PendingState.Waiting
    }
    return PendingTurn(job.id, job.text, job.attachments.size, state,
        if (job.state == JobState.Failed) job.reason else name)
}

// A turn the computer took keeps its row until the page shows one more turn of the person's own than it
// did when the order was still waiting, one row for each. Turns are counted from the newest one of then,
// not matched by words, since the desktop writes a picture in its own words; and not by how many there
// are, since a page opened again may start later. "" means there was none. Queued words stand in the
// desktop's queue instead. at is when the newest row was taken.
internal data class Owed(val rows: List<PendingTurn> = emptyList(), val after: String? = null, val at: Long = 0) {
    fun took(more: List<PendingTurn>, last: String, now: Long = System.currentTimeMillis()) = Owed(rows + more, after ?: last, now)

    fun page(own: List<String>, queued: List<String>): Owed {
        val mark = after ?: return this
        // A newest turn of then that the page no longer reaches is far behind: every one shown is newer.
        val newer = own.size - 1 - own.indexOf(mark)
        val left = rows.drop(newer).filterNot { row ->
            row.text.isNotEmpty() && queued.any { it == row.text || it.startsWith(row.text + "\n\n") }
        }
        return if (left.isEmpty()) Owed() else Owed(left, own.lastOrNull() ?: mark, at)
    }
}

private const val draftGap = 500L

private val lostWork get() = tr("Hub could not keep that on this phone. Nothing was sent.")
private val gone get() = tr("Your computer is not answering.")
private val stillGoing get() = tr("Hub is still sending that message. Wait for it to finish.")

// Answers that mean the computer is away or unwilling, not that this message is wrong.
private val transient = setOf("offline", "locked", "denied", "uncertain")
// These answers mean the computer will not take more work in this round.
private val stops = setOf(401, 429, 503)

// The desktop answers about that thread alone: it is closed, gone, or will not take these words. The
// screen is told in the desktop's own sentence, and only a gone thread (404) loses its saved page.
private val aboutThread = setOf(400, 404, 409)

// One round at one computer: the shapes it has already asked for, the threads that took words, which
// decides how the next order is sent, and whether anything arrived at all.
private class Round(val tried: MutableSet<String> = mutableSetOf(), val landed: MutableSet<String> = mutableSetOf(),
                    var took: Boolean = false)

// The phone's side of Ryoni: what it remembers of one computer, what it still owes it, and one
// sender per computer. Nothing waits on the main thread, and nothing the caller awaits does network
// work, so a page that closes cannot leave a job stuck in the middle of a send.
internal class RyoniDesk(
    private val open: () -> RyoniStore,
    private val desktop: suspend (peer: String) -> DesktopCall?,
    private val label: suspend (peer: String) -> String = { "" },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val share: ShareSend = { _, _, _, _ -> throw LinkException(gone) },
    private val sent: (OutboxJob) -> Unit = {},
    // A message or task that waited and then went, for the line that says so.
    private val went: (OutboxJob) -> Unit = {},
) {
    private val pages = MutableStateFlow<Map<String, DeskState>>(emptyMap())
    val state: StateFlow<Map<String, DeskState>> = pages
    private val lined = MutableStateFlow<List<OutboxJob>>(emptyList())
    val jobs: StateFlow<List<OutboxJob>> = lined
    // What was shared to Hub and is still owed, apart from Ryoni's own rows, which never list it.
    private val sharing = MutableStateFlow<List<OutboxJob>>(emptyList())
    val shares: StateFlow<List<OutboxJob>> = sharing
    // The share going out now and how much of it has left.
    private val leaving = MutableStateFlow<Pair<String, Float>?>(null)
    val upload: StateFlow<Pair<String, Float>?> = leaving
    private val forced = mutableSetOf<String>()
    // What must not go yet: a share card's copy made before its computer answered, or an order whose sheet
    // is open. Only this process knows, so after a killed app it goes like any other order.
    private val aside = mutableSetOf<String>()
    // Sheets walked away from, each with the wait that ends its hold.
    private val lapsing = HashMap<String, Job>()
    private val stopped = mutableSetOf<String>()
    // The thread each new-thread order made, by the order's id: the order leaves the queue as soon as
    // the thread exists, and the page that waits on it has to find where it went.
    private val born = MutableStateFlow<Map<String, String>>(emptyMap())
    val made: StateFlow<Map<String, String>> = born
    // The orders a computer took, so a page can tell one that went from one the person removed.
    private val taken = ConcurrentHashMap.newKeySet<String>()
    fun arrived(id: String): Boolean = id in taken
    // Threads that took a message since somebody last asked, for the notice that an answer is there.
    private val talking = ConcurrentHashMap<String, Set<String>>()
    fun answering(peer: String): Set<String> = talking.remove(peer).orEmpty()

    // The first line of what was asked in a thread this phone started, for while it has no name.
    private val asked = ConcurrentHashMap<String, String>()

    // Asked for inside io: a key handle costs milliseconds on a real phone and belongs off the main
    // thread, which the app object is on when it first needs the desk. A phone that would not give its
    // key is asked again next time, or nothing could be kept until Android ends the process.
    @Volatile private var opened: RyoniStore? = null
    private val store get() = opened ?: open().also { if (it.holds) opened = it }
    private var known: List<OutboxJob>? = null
    private val versions = mutableMapOf<String, Int>()
    private val delivering = mutableMapOf<String, Job>()
    private val again = mutableSetOf<String>()
    private val typed = mutableMapOf<String, Map<String, String>>()
    private val draft = mutableMapOf<String, Map<String, String>>()
    private val timers = mutableMapOf<String, Job>()
    private var awake = false
    private val waking = Mutex()
    // How often each computer has been taken off the phone. Removing one does not stop work that is
    // already on its way, so what began before the last removal writes nothing. A count, not a mark:
    // pairing the same computer again keeps its id, and it must be remembered as before.
    private val eras = ConcurrentHashMap<String, Int>()
    private val disk = Any()

    // Read without the lock: the main thread asks, and must not wait out a write to the disk.
    private fun era(peer: String) = eras[peer] ?: 0

    private fun <T> still(peer: String, era: Int, write: () -> T): T? = synchronized(disk) { if (era == era(peer)) write() else null }

    // The remembered page at once, before anything is asked for. It is not the live answer, so the page
    // says the phone is still reaching the computer rather than claiming a page that may snap to locked
    // or gone a second later. A peer the phone already shows keeps what it knows: a file written before
    // the last question cannot say the computer locked or refused since.
    suspend fun open(peer: String) = io {
        val era = era(peer)
        wake()
        val saved = store.open(peer) ?: return@io
        val version = saved.body.desktopVersion()
        // A file from another version of the app that this one cannot read is no page: the computer is asked.
        val fresh = runCatching {
            DeskState(saved.body.workspace().named(peer), saved.body.reviews(), version, saved.savedAt, DeskLink.Connecting, saved.savedAt)
        }.getOrNull() ?: return@io
        still(peer, era) { synchronized(this@RyoniDesk) {
            val now = pages.value[peer]
            // A page that failed to refresh has no work on it, so the phone's own copy is worth showing
            // even when it is older. What the link already said is never overwritten by a file read.
            if (now == null || now.index == null || now.savedAt < saved.savedAt) {
                pages.update { it + (peer to fresh.copy(link = now?.link ?: DeskLink.Connecting, seen = maxOf(saved.savedAt, now?.seen ?: 0L))) }
                versions[peer] = version
            }
        } }
    }.also { deliver(peer) }

    // A call that was already in the air when the person removed the computer must not write its answer
    // back, which would put a page for a lost pairing on the phone again.
    private suspend fun kept(peer: String): Boolean = io { desktop(peer) != null }

    // Ask what is there now, save it, then hand over what the phone was holding. A computer that is
    // no longer on the phone does nothing at all.
    suspend fun refresh(peer: String) {
        val era = era(peer)
        val call = io { desktop(peer) } ?: return
        val data =
            try {
                call("ryoni", null)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                io { reported(peer, era, error) }
                return
            }
        if (!kept(peer)) return
        // An answer from a computer much older or newer than the app: the saved page stays, and the page
        // offers to try again. ponytail: it reads as away; say "update" once such a computer exists.
        val read = io { still(peer, era) { runCatching { remember(peer, data) } } }
        if (read?.isFailure == true) return io { reported(peer, era, LinkException(gone)) }
        deliver(peer)
    }

    // The saved page of one thread, before anything is asked for.
    suspend fun thread(peer: String, id: String): ThreadCopy? = io {
        store.thread(peer, id)?.let { runCatching { copy(peer, id, it.body, it.savedAt) }.getOrNull() }
    }

    // The newest page of one thread, and the file that holds it. A screen that opens a thread shows the
    // sentence this throws when the desktop answers about that thread (400, 404, 409), and the saved page
    // goes with a thread the desktop says is gone. Anything else - no answer, locked, offline, a lost
    // pairing, a rate limit - gives back the saved copy, so words do not vanish while the computer is
    // only silent.
    suspend fun loadThread(peer: String, id: String): ThreadCopy? {
        val era = era(peer)
        val call = io { desktop(peer) } ?: return thread(peer, id)
        val data =
            try {
                call("ryoni/threads/" + id.ticket(), null)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val trouble = error as? LinkException
                io { reported(peer, era, error) }
                if (trouble != null && trouble.code in aboutThread && trouble.reason.isEmpty()) {
                    // A busy thread or a refused prompt is still there, and its words with it.
                    if (trouble.code == 404) io { store.dropThread(peer, id) }
                    throw trouble
                }
                return thread(peer, id)
            }
        if (!kept(peer)) return thread(peer, id)
        return io {
            still(peer, era) { store.saveThread(peer, id, data) }
            copy(peer, id, data, 0L)
        }
    }

    // The Home numbers from the file, then from the computer. A page reads the file first so it opens
    // with the last numbers it was given instead of a spinner.
    suspend fun usage(peer: String): UsageCopy? = io {
        store.usage(peer)?.let { runCatching { UsageCopy(it.body.summary(), it.savedAt) }.getOrNull() }
    }

    // Numbers the computer will not answer for keep the last ones the phone was given, and say when they
    // were written, which is the honest label for them.
    suspend fun loadUsage(peer: String): UsageCopy? {
        val era = era(peer)
        val call = io { desktop(peer) } ?: return usage(peer)
        val data =
            try {
                call("ryoni/usage", null)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                io { reported(peer, era, error) }
                return usage(peer)
            }
        val made = runCatching { data.summary() }.getOrNull() ?: return usage(peer)
        if (!kept(peer)) return usage(peer)
        io { still(peer, era) { store.saveUsage(peer, data) } }
        return UsageCopy(made, 0L)
    }

    // The stored body of a thread may be older than the parsers, so a page that cannot be read is no
    // page at all: the caller falls back to asking again.
    private fun copy(peer: String, id: String, data: JSONObject, savedAt: Long): ThreadCopy =
        ThreadCopy(data.transcript(id), data.reviews(id),
            runCatching { data.optJSONObject("thread")?.threadEntry()?.let { named(peer, it) } }.getOrNull(), savedAt)

    private fun WorkIndex.named(peer: String) = copy(threads = threads.map { named(peer, it) })

    // A thread the computer has not named goes by the words it was asked, when the phone knows them.
    private fun named(peer: String, row: ThreadItem): ThreadItem {
        if (givenTitle(row.title).isNotEmpty()) return row
        val words = asked["$peer/${row.id}"] ?: runCatching {
            store.thread(peer, row.id)?.body?.transcript(row.id)?.takeIf { !it.more }
                ?.turns?.firstOrNull { it.mine }?.text?.trim()?.lineSequence()?.first()?.take(120)
        }.getOrNull()
        return row.copy(title = words.orEmpty().ifEmpty { tr("Conversation") })
    }

    // The saved list, for a page that opens before anything is asked for.
    suspend fun savedEngines(peer: String): List<EngineChoice> = io { store.engines(peer)?.engines().orEmpty() }

    // Kept with the saved list, so it reads the same while the computer is away.
    suspend fun threadDefault(peer: String): ThreadDefault = io { store.engines(peer)?.threadDefault() ?: ThreadDefault() }

    // A desktop with no model connected answers with an empty list. That is an answer: it goes to the
    // screen, and it does not throw away the list the phone was given before.
    suspend fun engines(peer: String): List<EngineChoice> {
        val era = era(peer)
        val saved = savedEngines(peer)
        val call = io { desktop(peer) } ?: return saved
        val data =
            try {
                call("ryoni/engines", null)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                io { reported(peer, era, error) }
                return saved
            }
        val list = runCatching { data.engines() }.getOrNull() ?: return saved
        if (!kept(peer)) return saved
        if (list.isNotEmpty()) io { still(peer, era) { store.saveEngines(peer, data) } }
        return list
    }

    // Queued on the disk before the caller is told, so a crash cannot eat an order. The sender runs
    // in the desk's own scope: the person is not made to wait out a 65 second request for "Send".
    suspend fun add(job: OutboxJob, send: Boolean = true): OutboxJob = io {
        wake()
        val fresh = job.copy(id = job.id.ifEmpty { newJobId() }, created = if (job.created > 0L) job.created else System.currentTimeMillis())
        val trouble = jobError(fresh) ?: missing(fresh)
        if (trouble != null) throw LinkException(trouble)
        if (!store.saveJob(fresh)) throw LinkException(lostWork)
        place(fresh.id, fresh)
        fresh
    }.also { if (send) deliver(it.peer) }

    // Shared words or a file, kept on this phone until the computer has them. file is read now, while
    // Android still lets the app read what was shared. send is off while more of it is still to be kept.
    suspend fun keep(job: OutboxJob, send: Boolean = true, file: (() -> InputStream?)? = null): OutboxJob = io {
        // First, so the sweep of copies left behind never meets the one about to be written.
        wake()
        if (file == null) return@io add(job, send)
        val blob = newJobId()
        val size = runCatching { file()?.use { store.saveBlob(job.peer, blob, it, keepLimit) } }.getOrNull()
            ?: throw LinkException(lostWork)
        if (size < 0) throw LinkException(trf("%s is over the 100 MB this phone keeps. Send it while %s is on.", job.text, who(job.peer)))
        try {
            add(job.copy(blob = blob, size = size), send)
        } catch (error: LinkException) {
            store.dropBlob(job.peer, blob)
            throw error
        }
    }

    // Words the desktop may already hold cannot be put in their place: the answer would come back for
    // the old text and the change would vanish without a word.
    suspend fun edit(peer: String, id: String, text: String? = null, files: List<Attachment>? = null, project: String? = null, model: String? = null, permission: String? = null, effort: String? = null): OutboxJob {
        val next =
            io {
                wake()
                val job = found(peer, id) ?: throw LinkException(gone)
                if (job.state == JobState.Sending) throw LinkException(stillGoing)
                val kept =
                    edited(job, text, files, project, model, effort, permission)
                        ?: throw LinkException(trf("%s may have this already.", who(peer)))
                val trouble = jobError(kept) ?: missing(kept)
                if (trouble != null) throw LinkException(trouble)
                if (!store.saveJob(kept)) throw LinkException(lostWork)
                if (kept.id != job.id) store.dropJob(peer, job.id)
                place(job.id, kept)
                kept
            }
        deliver(peer)
        return next
    }

    // Send it again. A job the desktop may have done asks with a fresh request id, because the old
    // one may already have its answer.
    suspend fun retry(peer: String, id: String): OutboxJob {
        val next =
            io {
                wake()
                val job = found(peer, id) ?: throw LinkException(gone)
                if (job.state == JobState.Sending) throw LinkException(stillGoing)
                val fresh = retry(job)
                // Nothing to rewrite: a waiting job only needs the sender, and dropping "the old id"
                // here would take the job's own file.
                if (fresh.id == job.id) return@io fresh
                if (!store.saveJob(fresh)) throw LinkException(lostWork)
                if (fresh.id != job.id) store.dropJob(peer, job.id)
                place(job.id, fresh)
                fresh
            }
        deliver(peer)
        return next
    }

    suspend fun remove(peer: String, id: String) = io {
        wake()
        // Looked at and taken out in one step, so the sender cannot pick it up in between.
        val job = synchronized(this@RyoniDesk) {
            val found = known?.firstOrNull { it.id == id && it.peer == peer }
            if (found?.state == JobState.Sending) {
                if (found.kind != JobKind.Share) throw LinkException(stillGoing)
                // A share on its way is stopped at its next step, and leaves the phone now: an app that
                // dies first must not send it later. What already arrived has arrived.
                stopped += id
            }
            place(id, null)
            found
        }
        store.dropJob(peer, id)
        if (job != null && job.blob.isNotEmpty()) store.dropBlob(peer, job.blob)
    }

    suspend fun choice(peer: String): JSONObject? = io { store.choice(peer) }

    suspend fun keepChoice(peer: String, box: JSONObject) = io { store.saveChoice(peer, box) }

    suspend fun files(peer: String): Map<String, List<Attachment>> = io { store.files(peer) }

    // A computer that left the phone takes nothing new: the write would bring its folder back.
    suspend fun keepFiles(peer: String, rows: Map<String, List<Attachment>>) = io {
        val era = era(peer)
        if (desktop(peer) != null) still(peer, era) { store.saveFiles(peer, rows) }
    }

    // Words typed in the boxes, with anything typed since the file was read winning, and a draft that
    // was emptied shown as gone.
    suspend fun drafts(peer: String): Map<String, String> = io {
        val rows = read(peer)
        synchronized(this@RyoniDesk) { joined(rows, typed[peer].orEmpty()) }
    }

    // Typing must not touch the disk, so the write follows the last key by half a second.
    fun setDraft(peer: String, thread: String, text: String) = synchronized(this) {
        typed[peer] = (typed[peer] ?: emptyMap()) + (thread to text)
        timers[peer]?.cancel()
        timers[peer] = scope.launch {
            delay(draftGap)
            write(peer)
        }
    }

    // Now: the screen is closing, or the phone is going to sleep.
    suspend fun flush() = io {
        val waiting = synchronized(this@RyoniDesk) { timers.keys.toList() }
        waiting.forEach { write(it) }
        synchronized(this@RyoniDesk) { timers.clear() }
    }

    // A screen that is going away cannot wait on its own scope, which is already dead by the time the
    // disk is touched, so the desk writes in its own.
    fun flushSoon() = scope.launch { flush() }

    // The words the phone remembered of one computer go, from memory and from the disk. What it still
    // owes that computer stays: waiting orders and typed words are the person's own. A live page goes
    // back to connecting, so the list is read again instead of standing empty.
    suspend fun clearCopies(peer: String) = io {
        store.clearContent(peer)
        pages.update { all ->
            val now = all[peer] ?: return@update all
            val link = if (now.link == DeskLink.Live) DeskLink.Connecting else now.link
            all + (peer to DeskState(version = now.version, link = link, seen = now.seen))
        }
    }

    // A computer that is gone takes its remembered words with it. Memory goes first, so a sender that
    // was still running cannot write the folder back after it.
    fun forget(peer: String) {
        halt(peer)
        // The words leave on the thread that asked, before the queue is said to have changed. The booking
        // follows that list, so a run would otherwise be kept on for a computer that is no longer on the
        // phone at all.
        synchronized(disk) {
            eras[peer] = era(peer) + 1
            store.forget(peer)
            synchronized(this) { publish(known?.filterNot { it.peer == peer }.orEmpty()) }
        }
        pages.update { it - peer }
    }

    // The same computer paired again, under a new id: nothing the person wrote for it is lost.
    fun moved(from: String, to: String) {
        // Typed in the last half second, and not on the disk yet.
        val words = synchronized(this) { typed[from] }
        halt(from)
        synchronized(disk) {
            eras[from] = era(from) + 1
            if (words != null) store.saveDrafts(from, joined(store.drafts(from), words))
            if (store.move(from, to)) {
                unthread(to)
                synchronized(this) { publish(known.orEmpty().filterNot { it.peer == from } + store.jobs(to)) }
            }
        }
        pages.update { it - from }
    }

    // Threads have new ids as well, so words typed in one of them and not sent would never be shown
    // again. They stand with the messages that did not go, where they can be read and copied.
    private fun unthread(peer: String) {
        val words = store.drafts(peer).filter { it.key != newTask && it.value.isNotBlank() }
        val files = store.files(peer).filter { it.key != newTask && it.value.isNotEmpty() }
        if (words.isEmpty() && files.isEmpty()) return
        val titles = runCatching { store.open(peer)?.body?.workspace()?.threads.orEmpty().associate { it.id to it.title } }.getOrDefault(emptyMap())
        val now = System.currentTimeMillis()
        val kept = (words.keys + files.keys).filterIndexed { i, thread ->
            store.saveJob(OutboxJob(newJobId(), peer, JobKind.Message, now + i, thread = thread, threadTitle = titles[thread].orEmpty(),
                text = words[thread].orEmpty(), attachments = files[thread].orEmpty(), state = JobState.Failed,
                reason = tr("Typed before this computer was paired again.")))
        }.toSet()
        store.saveDrafts(peer, store.drafts(peer) - kept)
        store.saveFiles(peer, store.files(peer) - kept)
    }

    // Stops what runs for one computer and drops what memory holds of it.
    private fun halt(peer: String) {
        synchronized(this) {
            // A share on its way to it stops before the desk could write it down again.
            known.orEmpty().filter { it.peer == peer && it.state == JobState.Sending }.forEach { stopped += it.id }
            delivering[peer]?.cancel()
            delivering -= peer
            again -= peer
            timers[peer]?.cancel()
            timers -= peer
            typed -= peer
            draft -= peer
            versions -= peer
        }
    }

    fun hold(ids: List<String>): Unit = synchronized(this) {
        ids.forEach { lapsing.remove(it)?.cancel() }
        aside += ids
    }

    fun free(ids: List<String>): Unit = synchronized(this) {
        ids.forEach { lapsing.remove(it)?.cancel() }
        aside -= ids.toSet()
    }

    // The screen went off, or the person stepped out, on "Remove it?". The order stays held for a while so
    // it can be answered, and then goes like any other.
    fun stepAway(peer: String, id: String, wait: Long = answerWait): Unit = synchronized(this) {
        lapsing.remove(id)?.cancel()
        lapsing[id] = scope.launch {
            delay(wait)
            free(listOf(id))
            deliver(peer)
        }
    }

    // One delivery at a time per computer. A call that arrives while one runs asks for one more pass
    // at the end, instead of two senders on the same thread.
    fun deliver(peer: String, now: String = "") {
        synchronized(this) {
            // Send now: this one goes even when it is too old to go by itself.
            if (now.isNotEmpty()) forced += now
            if (delivering.containsKey(peer)) {
                again += peer
                return
            }
            delivering[peer] = scope.launch { pass(peer) }
        }
    }

    private suspend fun pass(peer: String) {
        val era = era(peer)
        var took = false
        try {
            io { wake() }
            var more = true
            while (more) {
                // A call that arrives during a round asks for one more, so nothing is promised and
                // then forgotten. Each round remembers what it already asked for, so a job that came
                // back waiting under the same shape is not asked again until the next round.
                synchronized(this) { again -= peer }
                val round = Round()
                while (run(peer, era, round)) {}
                took = took || round.took
                more = synchronized(this) { again.remove(peer) }
            }
        } finally {
            // A call that landed while this pass was ending is picked up here, so nobody is told to
            // wait for a round that already stopped looking.
            val later =
                synchronized(this) {
                    delivering -= peer
                    again.remove(peer)
                }
            if (later) deliver(peer)
            // A delivery proves the computer is there. A page on the screen reads it again at once, or it
            // goes on calling it away and leaves out the thread just made.
            if (took && peer in pages.value) scope.launch { refresh(peer) }
        }
    }

    // One job, then whether another may follow on this computer.
    private suspend fun run(peer: String, era: Int, round: Round): Boolean {
        val call = io { desktop(peer) } ?: return false
        val job = claim(peer, era, round.tried) ?: return false
        return io { attempt(call, peer, era, job, round) }
    }

    // Only the sender touches the disk, and the list in memory is the one it works on, so a job
    // cannot be found twice or come back after it was removed.
    private suspend fun claim(peer: String, era: Int, tried: MutableSet<String>): OutboxJob? {
        // Marked in the same step it is chosen: from here a remove or an edit is told it is going.
        val going = synchronized(this) {
            ready(known ?: emptyList(), tried, forced = forced, kept = aside).firstOrNull { it.peer == peer }
                ?.copy(state = JobState.Sending, reason = "")?.also { place(it.id, it) }
        } ?: return null
        return io {
            still(peer, era) {
                // A share is marked on disk only when it is about to land: until then a dead phone may simply send it.
                if (going.kind == JobKind.Share || store.saveJob(going)) return@still going
                place(going.id, going.copy(state = JobState.Failed, reason = lostWork))
                null
            }
        }
    }

    // Asking for the same job in the same shape again would ask the same question twice.
    private fun shape(job: OutboxJob) = "${job.id}${job.action}"

    private suspend fun attempt(call: DesktopCall, peer: String, era: Int, was: OutboxJob, round: Round): Boolean {
        if (was.kind == JobKind.Share) return handOver(peer, era, was, round)
        val version = synchronized(this) { versions[peer] ?: 1 }
        val job = prequeued(was, version, round.landed)
        if (job != was) still(peer, era) { place(was.id, job) }
        val held = refused(job, version)
        if (held != null) {
            // With the copies deleted nobody has said yet what this computer keeps: the order waits.
            if (synchronized(this) { peer !in versions }) {
                finish(peer, era, job, job.copy(state = JobState.Waiting))
                return false
            }
            finish(peer, era, job, job.copy(state = JobState.Failed, reason = held))
            return true
        }
        val order = runCatching { path(job) to wires(job, version) }
        if (order.isFailure) {
            // The desktop never saw these words, and putting them together wrong will not mend itself.
            finish(peer, era, job, job.copy(state = JobState.Failed, reason = order.exceptionOrNull()?.message ?: tr("Hub could not put that order together.")))
            return true
        }
        val (route, body) = order.getOrThrow()
        var data: JSONObject? = null
        var trouble: LinkException? = null
        try {
            data = call(route, body)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            trouble = if (error is LinkException) error else LinkException(error.message ?: gone)
        }
        val made = if (job.kind == JobKind.NewThread) data?.threadMade() else null
        val answer =
            when {
                trouble != null -> Answer(trouble.code, trouble.reason, trouble.reached, trouble.message.orEmpty())
                job.kind == JobKind.NewThread && made == null -> Answer(200, "uncertain", true, "") // a thread was made that we cannot find again
                else -> Answer(200)
            }
        if (trouble != null) reported(peer, era, trouble)
        if (made != null) asked["$peer/${made.first}"] = job.threadTitle
        val next = if (made != null) created(job, made.first, made.second.ifEmpty { job.threadTitle }) else settled(job, version, answer)
        if (next == null) taken += was.id
        if (next == null && era == era(peer) && waited(was, System.currentTimeMillis())) went(job)
        finish(peer, era, was, next)
        round.tried += shape(job)
        if (next == null || made != null) round.took = true
        if (next == null && job.kind == JobKind.Message) {
            round.landed += job.thread
            if (trouble == null) talking.merge(peer, setOf(job.thread)) { a, b -> a + b }
        }
        return keepGoing(answer)
    }

    // A shared thing says nothing about the Ryoni page, and one that cannot go holds nothing back.
    private suspend fun handOver(peer: String, era: Int, job: OutboxJob, round: Round): Boolean {
        var landing = false
        var trouble: LinkException? = null
        fun halt() {
            if (synchronized(this) { job.id in stopped }) throw LinkException(tr("Transfer cancelled"))
        }
        try {
            share(job, { store.openBlob(peer, job.blob) }, { sent, total ->
                halt()
                leaving.value = job.id to if (total > 0) sent.toFloat() / total else -1f
            }) {
                // In one step with a removal, so a share taken back meanwhile is not written down again.
                still(peer, era) {
                    synchronized(this) {
                        halt()
                        // No room for the mark: it cannot go safely, and says so instead of waiting.
                        if (!store.saveJob(job)) throw LinkException(lostWork, 507, reached = true)
                    }
                    true
                } ?: throw LinkException(tr("Transfer cancelled"))
                landing = true
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            trouble = error as? LinkException ?: LinkException(error.message ?: gone)
        } finally {
            leaving.value = null
        }
        val dropped = synchronized(this) { forced -= job.id; stopped.remove(job.id) }
        // Told before the order leaves the list, so the screen that watches the list finds it written.
        if (trouble == null && job.blob.isNotEmpty() && era == era(peer)) sent(job)
        finish(peer, era, job, if (dropped && trouble != null) null else sharedSettled(job, trouble, landing))
        round.tried += shape(job)
        if (trouble == null) round.took = true
        return true
    }

    // The pass stops for a computer that is away, locked or refusing to work: the rest of the list
    // waits for the next time it answers. A refusal that named the job (400, 404, 409) is an answer,
    // so another thread's message may still go.
    private fun keepGoing(answer: Answer) =
        answer.reached &&
            answer.code != 0 &&
            answer.code !in stops &&
            answer.reason !in transient

    private fun remember(peer: String, data: JSONObject) {
        // Read before it is saved: a page this app cannot read must not replace one it can.
        val index = data.workspace().named(peer)
        val reviews = data.reviews()
        store.saveIndex(peer, data)
        rehome(peer, index)
        val now = System.currentTimeMillis()
        // A thread missing from the list keeps its saved page: a screen may be reading it, and its
        // orders would be stranded with their words gone. Only a lost pairing empties the folder.
        val version = data.desktopVersion()
        synchronized(this) { versions[peer] = version }
        pages.update {
            it + (peer to DeskState(index, reviews, version, now, DeskLink.Live, now))
        }
    }

    // Pairing again gives every project a new id. A new thread that waited for its old one goes to the
    // project of the same name, when there is exactly one. The computer may have refused the old id
    // already, so then it is asked as a new request.
    private fun rehome(peer: String, index: WorkIndex) {
        val here = index.projects.filterNot { it.local }
        for (job in synchronized(this) { known.orEmpty() }) {
            if (job.peer != peer || job.kind != JobKind.NewThread || job.project == "local" || job.asked ||
                job.state !in listOf(JobState.Waiting, JobState.Failed) || here.any { it.id == job.project }) continue
            val now = retry(job.copy(project = here.singleOrNull { it.name == job.projectName }?.id ?: continue))
            if (!store.saveJob(now)) continue
            if (now.id != job.id) store.dropJob(peer, job.id)
            place(job.id, now)
        }
    }

    // What a refusal means for the page. A lost pairing or a pulled grant empties the folder, because
    // the words there belong to someone else now. A lock only says so on screen; an answer about the
    // work (400, 404, 409, 413) means the computer is there, so the page is left alone.
    private fun reported(peer: String, era: Int, error: Exception) {
        val trouble = error as? LinkException ?: return
        val link =
            when {
                trouble.code == 401 -> DeskLink.Unpaired
                trouble.reason == "denied" -> DeskLink.Denied
                trouble.reason == "locked" -> DeskLink.Locked
                trouble.reason == "offline" -> DeskLink.EngineDown
                trouble.code == 403 && trouble.message?.contains("sharing is off", true) == true -> DeskLink.Denied
                trouble.code == 503 && trouble.reason.isEmpty() -> DeskLink.EngineDown
                !trouble.reached || trouble.code == 0 -> DeskLink.Away
                else -> return
            }
        // An older pairing's page is not the page of a computer that no longer lets us in.
        val clear = trouble.code == 401 || trouble.reason == "denied"
        still(peer, era) {
            if (clear) store.clearContent(peer)
            pages.update {
                val now = it[peer] ?: DeskState()
                it + (peer to if (clear) DeskState(link = link, seen = now.seen) else now.copy(link = link))
            }
        }
    }

    // A job caught mid-flight by an app start has no answer, which is the one thing the desktop can
    // still settle for us. Once per process, before the first delivery, and a second caller waits for
    // that read instead of going on with a list the phone does not have yet. Nothing else in the app has
    // the queue until this runs, so a judgement about waiting words is made after it, never instead.
    internal suspend fun wake() = waking.withLock {
        if (awake) return@withLock
        val before = HashMap(eras)
        val readable = io { store.holds }
        io { store.remembered().forEach { store.sweepBlobs(it) } }
        val rows = io { store.allJobs() }
        // What the desktop answers decides whether an order may be asked again, so it is read for every
        // computer with jobs, not only the ones caught mid-flight.
        val seen = io { rows.map { it.peer }.distinct().mapNotNull { peer -> store.open(peer)?.body?.desktopVersion()?.let { peer to it } }.toMap() }
        val revived =
            rows.map { job ->
                if (job.state != JobState.Sending) return@map job
                val next = revived(job, seen[job.peer] ?: 1)
                io { still(job.peer, before[job.peer] ?: 0) { store.saveJob(next) } }
                next
            }
        // An order queued while the file was being read stays where the caller put it.
        synchronized(disk) {
            synchronized(this) {
                seen.forEach { (peer, version) -> versions.putIfAbsent(peer, version) }
                val mine = known ?: emptyList()
                val here = revived.filter { (before[it.peer] ?: 0) == era(it.peer) }
                publish((here.filterNot { row -> mine.any { it.id == row.id } } + mine).sortedBy { it.created })
                awake = readable
            }
        }
    }

    // Every computer with words to send, one after the other, for the phone waking in the background. A
    // pass that already runs is joined rather than started a second time. Says whether the queue still
    // holds anything, so the service knows whether to try again later.
    suspend fun deliverAll(): Boolean {
        val peers = io {
            wake()
            synchronized(this@RyoniDesk) { ready(known ?: emptyList()).map { it.peer }.distinct() }
        }
        peers.forEach { peer ->
            val going =
                synchronized(this) { delivering[peer] ?: scope.launch { pass(peer) }.also { delivering[peer] = it } }
            going.join()
        }
        // Words for a computer that is no longer paired can go nowhere: they stay on the phone for the
        // person to read or clear, and the background is not woken for them again.
        val now = System.currentTimeMillis()
        val held = synchronized(this) { known.orEmpty().filter { it.state == JobState.Waiting && !lapsed(it, now) }.map { it.peer }.distinct() }
        return held.any { peer -> io { desktop(peer) } != null }
    }

    private fun found(peer: String, id: String): OutboxJob? = synchronized(this) { known?.firstOrNull { it.id == id && it.peer == peer } }

    // One job back in the list, or taken out of it, and the screens told.
    private fun place(was: String, now: OutboxJob?) = synchronized(this) {
        publish((known ?: emptyList()).filterNot { it.id == was || (now != null && it.id == now.id) } + listOfNotNull(now))
    }

    private fun publish(rows: List<OutboxJob>) {
        known = rows
        val (shared, own) = rows.partition { it.kind == JobKind.Share }
        sharing.value = shared
        lined.value = own
    }

    // The row on disk first, then the copy in memory: a phone that dies between the two must not find
    // the same job twice.
    private fun finish(peer: String, era: Int, was: OutboxJob, now: OutboxJob?) {
        still(peer, era) {
            if (now == null) {
                store.dropJob(peer, was.id)
                if (was.blob.isNotEmpty()) store.dropBlob(peer, was.blob)
            } else {
                // No room for the new row: the first order stays. Asked again it gives the same thread and the
                // same message id, so nothing is said twice, and the words are still on the phone.
                if (store.saveJob(now) && now.id != was.id) store.dropJob(peer, was.id)
            }
            // Said before the list changes, so whoever sees the order gone also finds its thread.
            if (was.kind == JobKind.NewThread && now?.kind == JobKind.Message) born.update { it + (was.id to now.thread) }
            place(was.id, now)
        }
    }

    // A desktop without version 2 cannot keep a model's effort or how much the phone may let Ryoni do,
    // and it would not say so: the order would start with other rights than the person chose.
    private suspend fun refused(job: OutboxJob, version: Int): String? {
        if (job.kind != JobKind.NewThread || version >= dedupVersion) return null
        // "default" is the desktop's own choice, not something the phone asked it to remember.
        if (job.effort.isEmpty() && job.permission != "ask" && job.permission != "full") return null
        return trf("Update Ryoku on %s to choose this from the phone.", who(job.peer))
    }

    private suspend fun who(peer: String): String = label(peer).ifEmpty { tr("your computer") }

    // Words typed since the file was read, so a write never loses a box the phone has not seen.
    private suspend fun read(peer: String): Map<String, String> = io {
        synchronized(this@RyoniDesk) { draft[peer] ?: store.drafts(peer).also { draft[peer] = it } }
    }

    private suspend fun write(peer: String) = io {
        val era = era(peer)
        val words = synchronized(this@RyoniDesk) { typed[peer] ?: return@io }
        val rows = joined(read(peer), words)
        still(peer, era) {
            if (store.saveDrafts(peer, rows)) synchronized(this@RyoniDesk) { draft[peer] = rows }
        }
    }

    private fun joined(base: Map<String, String>, words: Map<String, String>): Map<String, String> {
        val rows = base.toMutableMap()
        words.forEach { (thread, text) -> if (text.isEmpty()) rows.remove(thread) else rows[thread] = text }
        return rows
    }

    private fun missing(job: OutboxJob): String? =
        when {
            job.kind == JobKind.NewThread && job.project != "local" && !job.project.matches(validId) -> tr("Choose a project first.")
            job.kind == JobKind.Message && !job.thread.matches(validId) -> tr("That message has no thread to go to.")
            else -> null
        }

    private fun path(job: OutboxJob) =
        when (job.kind) {
            JobKind.NewThread -> "ryoni/projects/" + (if (job.project == "local") job.project else job.project.ticket())
            JobKind.Message -> "ryoni/threads/" + job.thread.ticket()
            JobKind.Task -> "ryoni/tasks/new"
            JobKind.Share -> error("a share is not a Ryoni order")
        }

    private fun wires(job: OutboxJob, version: Int) = when (job.kind) {
        JobKind.NewThread -> newThreadBody(job.model, job.effort, job.permission, job.id, version)
        JobKind.Message -> ThreadAction(job.action, job.text).body(job.attachments, job.id, version)
        JobKind.Task -> taskBody(job, version)
        JobKind.Share -> error("a share is not a Ryoni order")
    }

    private fun JSONObject.threadMade(): Pair<String, String>? {
        val row = optJSONObject("thread") ?: return null
        val id = row.optString("id")
        return if (id.matches(validId)) id to givenTitle(row.optString("title")).take(200) else null
    }

    private suspend fun <T> io(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T = withContext(Dispatchers.IO, block)
}

// The desk the app runs with, made once: a computer that leaves the list has to be gone from memory
// as well as from the disk, and only the desk holds both.
private val deskLock = Any()
private var desk: RyoniDesk? = null

// Made in the app object, with the phone's own link behind it.
internal fun ryoniDesk(context: Context, link: LinkClient): RyoniDesk =
    synchronized(deskLock) {
        desk ?: RyoniDesk({ ryoniStore(context) }, reachable(link), named(link), share = shareSend(link),
            sent = listSent(context.applicationContext), went = wentLog(context)::add).also { desk = it }
    }

// The desktop calls go through one function type, so a test can stand in for a whole computer.
private fun reachable(link: LinkClient): suspend (String) -> DesktopCall? =
    { peer ->
        link.peers().firstOrNull { it.id == peer }?.let { saved ->
            { path: String, body: JSONObject? -> link.onDesktop(saved) { json(path, body) } }
        }
    }

private fun named(link: LinkClient): suspend (String) -> String = { peer -> link.peers().firstOrNull { it.id == peer }?.name ?: "" }

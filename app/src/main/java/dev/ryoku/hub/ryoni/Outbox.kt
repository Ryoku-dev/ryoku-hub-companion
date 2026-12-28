package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.MAX_CLIP
import dev.ryoku.hub.link.validId
import dev.ryoku.hub.tr
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

internal enum class JobKind { NewThread, Message, Task, Share }

internal enum class JobState { Waiting, Sending, Unsure, Failed }

// A job is one thing the phone still wants the desktop to do. Its id goes on the wire as the
// request id, so a send the phone cannot prove is not a send the desktop did twice.
internal data class OutboxJob(
    val id: String,
    val peer: String,
    val kind: JobKind,
    val created: Long,
    val project: String = "",
    val projectName: String = "",
    val thread: String = "",
    val threadTitle: String = "",
    val model: String = "",
    val modelName: String = "",
    val effort: String = "",
    val permission: String = "",
    val action: String = "send",
    val text: String = "",
    val attachments: List<Attachment> = emptyList(),
    val state: JobState = JobState.Waiting,
    val reason: String = "",
    val tries: Int = 0,
    val asked: Boolean = false,
    // A shared file: the sealed copy this phone keeps of it, and its size. text is then its name.
    val blob: String = "",
    val size: Long = 0,
)

// Something shared to Hub with no file is words for the desktop's clipboard.
internal val OutboxJob.sharedText get() = kind == JobKind.Share && blob.isEmpty()

// One order for each thing shared at once: the words, or every file by its name. A millisecond apart,
// because orders of one moment would go in the order of their random ids.
internal fun shareOrders(peer: String, names: List<String>, now: Long): List<OutboxJob> =
    names.mapIndexed { i, name -> OutboxJob(id = newJobId(), peer = peer, kind = JobKind.Share, created = now + i, text = name) }

// Words shared more than a week ago wait for Send now: nothing that old lands on a clipboard by surprise.
private const val shareAge = 7 * 24 * 60 * 60 * 1000L

internal fun lapsed(job: OutboxJob, now: Long) = job.sharedText && now - job.created > shareAge

// One attempt, as the desktop answered it. code is 0 when there was no HTTP answer at all.
internal data class Answer(val code: Int = 0, val reason: String = "", val reached: Boolean = true, val sentence: String = "")

private val retryCodes = setOf(401, 403, 429, 503)
internal val jobActions = setOf("send", "queue", "steer")
internal val permissions = setOf("default", "ask", "full")

// From version 2 the desktop keeps the answers to request ids it has seen, so a send with no
// answer can be tried again with the same id instead of leaving the job in doubt.
internal const val dedupVersion = 2
internal const val promptLimit = 24_000
internal const val taskLimit = 4_000
internal const val effortLimit = 40

private val random = SecureRandom()

internal fun newJobId(): String = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

// Oldest first. A job that cannot go now holds back only the later jobs of its own thread, whether it was
// refused, left in doubt, or asked for this round already; another thread keeps going.
// Shared things go first: they need no thread, and a message the computer cannot take would hold them back.
// kept is what the person has open on the screen: it waits, and so does what was written after it.
internal fun ready(jobs: List<OutboxJob>, tried: Set<String> = emptySet(), now: Long = System.currentTimeMillis(),
                   forced: Set<String> = emptySet(), kept: Set<String> = emptySet()): List<OutboxJob> {
    val held = mutableSetOf<String>()
    val out = mutableListOf<OutboxJob>()
    for (job in jobs.sortedWith(compareBy({ it.kind != JobKind.Share }, { it.created }, { it.id }))) {
        if (job.state == JobState.Failed || job.state == JobState.Unsure) {
            if (job.thread.isNotEmpty()) held += job.thread
        } else if (job.state == JobState.Waiting && (job.thread.isEmpty() || job.thread !in held)) {
            // Asked for already and still waiting, so it could not go this round. Nothing behind it may
            // pass it on the same thread: words that arrive out of turn read as a torn conversation.
            if (job.id in kept || job.id + job.action in tried) {
                if (job.thread.isNotEmpty()) held += job.thread
                continue
            }
            if (!lapsed(job, now) || job.id in forced) out += job
        }
    }
    return out
}

// What one attempt leaves behind: the job in its next state, or null when the desktop took it.
internal fun settled(job: OutboxJob, version: Int, answer: Answer): OutboxJob? {
    // This phone may not answer an approval, and the desktop said so: no retry will change that.
    if (answer.reason == "approvals") return failed(job, answer)
    // Doubt is read before success, because a 200 that names no thread is doubt too, and the words
    // of a prompt the desktop may have run must stay on the phone.
    if (answer.reason == "uncertain") return unsure(job, answer)
    if (answer.code in 200..299) return null
    if (answer.reason == "offline" || answer.reason == "locked" || !answer.reached) return waiting(job)
    // The thread is busy answering. Words without a picture wait on the desktop instead of on the
    // phone: the same request goes out again as a queue, so it lands when the turn ends, and a desktop
    // that keeps ids will not run it twice. A picture may only go on its own, so that one waits here.
    // A thread that is made now, or a task, is not the thread the desktop was answering, so its 409
    // stays the refusal it was.
    if (answer.reason == "busy" && job.kind == JobKind.Message) {
        return if (job.action == "send" && job.attachments.none { it.data.isNotEmpty() }) queued(job) else waiting(job)
    }
    if (answer.code == 0) return noAnswer(job, version)
    if (answer.code == 503 && answer.reason.isEmpty()) {
        // An older desktop answers 503 for a message only before it sends, so the same words may go
        // again. A thread or a task it made may already exist, and a desktop that keeps request ids
        // hands back the same busy text, where waiting would never end.
        if (version >= dedupVersion) return failed(job, answer)
        // The clipboard answers 503 when nothing was put on it, so a shared thing waits like a message.
        return if (job.kind == JobKind.Message || job.kind == JobKind.Share) waiting(job) else unsure(job, answer)
    }
    if (answer.code in retryCodes) return waiting(job)
    return failed(job, answer)
}

// The computer may have these words. Editing them would bring back the answer to the old text.
private fun asked(job: OutboxJob) = job.copy(asked = true, tries = job.tries + 1)

private fun unsure(job: OutboxJob, answer: Answer) = asked(job).copy(state = JobState.Unsure, reason = answer.sentence)

// A definite answer that nothing happened: the same request may go out again, and the words may be
// changed while they still lie on this phone.
private fun waiting(job: OutboxJob) = job.copy(state = JobState.Waiting, reason = "", tries = job.tries + 1, asked = false)

private fun queued(job: OutboxJob) = waiting(job).copy(action = "queue")

private fun failed(job: OutboxJob, answer: Answer) = job.copy(state = JobState.Failed, reason = answer.sentence, tries = job.tries + 1, asked = false)

// No answer at all. A desktop that keeps request ids settles it if asked again with the same one; an
// older one might do the work twice, so the job waits in doubt.
private fun noAnswer(job: OutboxJob, version: Int) = asked(job).copy(state = if (version >= dedupVersion) JobState.Waiting else JobState.Unsure, reason = "")

// A job caught mid-flight by an app start has no answer, which is the one thing the desktop can
// still settle for us.
internal fun revived(job: OutboxJob, version: Int) =
    if (job.state == JobState.Sending) noAnswer(job, if (job.kind == JobKind.Share) 1 else version) else job

// What a try to hand a shared thing over leaves behind. The desktop keeps no request ids for these, so
// once the last of it has left the phone, silence means it may be there: it is never sent twice by itself.
internal fun sharedSettled(job: OutboxJob, trouble: LinkException?, landing: Boolean): OutboxJob? = when {
    trouble == null -> null
    trouble.code == 0 && !landing -> waiting(job)
    else -> settled(job, 1, Answer(trouble.code, trouble.reason, trouble.reached, trouble.message.orEmpty()))
}

// The thread exists now, so the job that made it becomes the message that fills it. Its id is drawn from
// the order rather than random: if the phone dies between the two files the next run sends the same
// request, and a second thread made after that cannot be read as the first one's message again.
internal fun created(job: OutboxJob, thread: String, title: String = job.threadTitle): OutboxJob {
    val mark = MessageDigest.getInstance("SHA-256").digest("${job.id}:message".toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    return job.copy(kind = JobKind.Message, thread = thread, threadTitle = title, id = mark, state = JobState.Waiting, reason = "", tries = 0, asked = false)
}

// An older desktop says nothing when a thread is answering. Once words have landed on a thread in this
// round, the next ones of the same thread go straight to the queue, where the desktop will take them
// when its turn ends. Words with a picture cannot be queued, so they wait for the next round.
internal fun prequeued(job: OutboxJob, version: Int, landed: Set<String>): OutboxJob {
    val fits = version < dedupVersion && job.kind == JobKind.Message && job.action == "send" && job.thread in landed &&
        job.attachments.none { it.data.isNotEmpty() }
    return if (fits) job.copy(action = "queue") else job
}

// Send again: a stuck job asks for a fresh request, because the desktop may already have done the
// one it holds.
internal fun retry(job: OutboxJob, id: String = newJobId()) = if (job.state == JobState.Failed || job.state == JobState.Unsure) job.copy(id = id, state = JobState.Waiting, reason = "", tries = 0, asked = false) else job

// The same computer under a new pairing. It knows request ids by the pairing, so what it may have run
// under the old one is in doubt: asked again, it would run twice.
internal fun repaired(job: OutboxJob, peer: String) =
    job.copy(peer = peer).let { if (it.asked || it.state == JobState.Sending) unsure(it, Answer()) else it }

// Words the desktop may already hold cannot be put in their place: the answer would come back for
// the old text, and the change would vanish without a word. Settle the job first. What is not given
// stays as it was, so taking the last file off or going back to a chosen model is possible; a job the
// desktop may have done asks again as a new request, and keeps its place in the line.
internal fun edited(
    job: OutboxJob,
    text: String? = null,
    attachments: List<Attachment>? = null,
    project: String? = null,
    model: String? = null,
    effort: String? = null,
    permission: String? = null,
): OutboxJob? {
    if (job.state == JobState.Sending || job.asked) return null
    val done = job.state == JobState.Failed || job.state == JobState.Unsure
    return job.copy(
        id = if (done) newJobId() else job.id,
        text = text ?: job.text,
        attachments = attachments ?: job.attachments,
        project = project ?: job.project,
        model = model ?: job.model,
        effort = effort ?: job.effort,
        permission = permission ?: job.permission,
        state = JobState.Waiting,
        reason = "",
        tries = 0,
    )
}

// The same limits the composer uses, so a job kept overnight is still a job the desktop accepts.
internal fun jobError(job: OutboxJob): String? {
    if (job.kind == JobKind.Share) {
        if (job.text.isBlank()) return tr("No text or files to send.")
        if (job.sharedText && job.text.toByteArray().size > MAX_CLIP) return tr("Select less text. The clipboard limit is 256 KB.")
        return null
    }
    val images = job.attachments.count { it.data.isNotEmpty() }
    if (job.effort.length > effortLimit) return tr("Choose an effort this model takes.")
    if (job.kind == JobKind.Task) {
        // A task is words for the desktop to run: no files, no model and no rights to carry.
        if (images > 0) return photoError
        val prompt = job.text.trim()
        if (prompt.isEmpty()) return tr("Write something for your computer to do.")
        if (prompt.length > taskLimit) return tr("A task takes up to 4,000 characters.")
        return null
    }
    if (job.attachments.withAttachments(job.text).isBlank() && images == 0) return tr("Write a message first.")
    if (images > imageCount || (images > 0 && job.action != "send")) return photoError
    if (job.attachments.withAttachments(job.text).length > promptLimit) return tr("Use a shorter prompt or remove a file. The limit is 24,000 characters.")
    return null
}

internal fun OutboxJob.json(): JSONObject =
    JSONObject().apply {
        put("id", id)
        put("peer", peer)
        put("kind", kind.name)
        put("created", created)
        put("project", project)
        put("projectName", projectName)
        put("thread", thread)
        put("threadTitle", threadTitle)
        put("model", model)
        put("modelName", modelName)
        put("effort", effort)
        put("permission", permission)
        put("action", action)
        put("text", text)
        put("state", state.name)
        put("reason", reason)
        put("tries", tries)
        put("asked", asked)
        put("blob", blob)
        put("size", size)
        put("files", attachments.filesJson())
    }

// The picked files as they are kept on the disk, with a waiting job and with a box nothing was sent from.
internal fun List<Attachment>.filesJson(): JSONArray =
    JSONArray().also { array ->
        forEach {
            array.put(JSONObject().put("name", it.name).put("mime", it.mime).put("data", it.data).put("text", it.text))
        }
    }

internal fun filesFrom(files: JSONArray?): List<Attachment> =
    List(files?.length() ?: 0) { index ->
        val file = files?.optJSONObject(index) ?: JSONObject()
        Attachment(
            file.optString("name").take(120),
            file.optString("mime").take(64),
            file.optString("data").take(3_000_000),
            null,
            file.optString("text").take(12_000),
        )
    }

// A job file written by a newer phone, or half written by a crash, is dropped rather than trusted.
internal fun jobFrom(json: String): OutboxJob? {
    val box = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val kind = JobKind.entries.firstOrNull { it.name == box.optString("kind") } ?: return null
    val state = JobState.entries.firstOrNull { it.name == box.optString("state") } ?: return null
    val id = box.optString("id")
    val peer = box.optString("peer")
    val thread = box.optString("thread")
    val project = box.optString("project")
    if (!id.matches(validId) || !peer.matches(validId)) return null
    if (thread.isNotEmpty() && !thread.matches(validId)) return null
    if (project.isNotEmpty() && project != "local" && !project.matches(validId)) return null
    val effort = box.optString("effort")
    if (effort.length > effortLimit) return null
    val blob = box.optString("blob")
    if (blob.isNotEmpty() && !blob.matches(validId)) return null
    return OutboxJob(
        id = id,
        peer = peer,
        kind = kind,
        created = box.optLong("created"),
        project = project,
        projectName = box.optString("projectName").take(120),
        thread = thread,
        threadTitle = box.optString("threadTitle").take(120),
        model = box.optString("model").take(64),
        modelName = box.optString("modelName").take(80),
        effort = effort,
        permission = box.optString("permission").take(24),
        action = box.optString("action").takeIf { it in jobActions } ?: "send",
        text = box.optString("text").take(if (kind == JobKind.Share) MAX_CLIP else 240_000),
        attachments = filesFrom(box.optJSONArray("files")),
        state = state,
        reason = box.optString("reason").take(400),
        tries = box.optInt("tries"),
        asked = box.optBoolean("asked"),
        blob = blob,
        size = box.optLong("size"),
    )
}

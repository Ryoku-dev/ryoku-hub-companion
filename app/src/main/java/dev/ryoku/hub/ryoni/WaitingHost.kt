package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.*
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*

// What the list shows above the projects: every new thread and task this computer is still owed. A
// message has its thread's row, so it is here only when the list does not know that thread.
internal fun waitingJobs(jobs:List<OutboxJob>,peer:String,index:WorkIndex,name:String,open:String?=null):List<WaitingJob> =
    jobs.filter { job -> job.peer==peer &&
        (job.kind!=JobKind.Message || job.id==open || index.threads.none { it.id==job.thread }) }
        .sortedWith(compareBy({ it.created },{ it.id }))
        .map { job ->
            val project=index.projects.firstOrNull { it.id==job.project }?.name ?: job.projectName
            WaitingJob(row(job,name),job.project,
                where=when (job.kind) {
                    JobKind.NewThread -> project
                    JobKind.Task -> tr("New task")
                    else -> job.threadTitle
                },
                task=job.kind==JobKind.Task,thread=job.thread,
                choices=if (job.kind!=JobKind.NewThread) emptyList() else listOfNotNull(
                    tr("Project") to project,
                    tr("Model") to job.modelName.ifEmpty { tr("Desktop default") },
                    job.effort.takeIf { it.isNotEmpty() }?.let { tr("Effort") to effortTitle(it) },
                    tr("Access") to accessTitle(accessOf(job.permission))),
                files=job.attachments.map { JobFile(it.name,it.data.isNotEmpty()) },peer=job.peer)
        }

// The new threads begun on this phone and not started, one for each computer.
internal fun begunThreads(shown:List<Computer>,drafts:Map<String,String>,media:Map<String,List<Attachment>>):List<BegunThread> =
    shown.mapNotNull { computer ->
        val box=ownKey(computer.id,newTask)
        val words=drafts[box].orEmpty().trim()
        if (words.isEmpty() && media[box].isNullOrEmpty()) null
        else BegunThread(computer.id,words.lineSequence().first(),if (shown.size>1) computer.name else "")
    }

// Puts a waiting order back on the new thread page: its words, its files and what was chosen for it.
internal suspend fun takeBack(desk:RyoniDesk,peer:String,id:String,drafts:MutableMap<String,String>,memory:ConversationMemory) {
    val job=desk.jobs.value.firstOrNull { it.id==id && it.peer==peer } ?: return
    val files=withContext(Dispatchers.Default) { job.attachments.map { it.pictured() } }
    desk.remove(peer,id)
    val box=ownKey(peer,newTask)
    drafts[box]=job.text
    desk.setDraft(peer,newTask,job.text)
    // The job file is gone: the words may not wait the half second a typed one does.
    desk.flush()
    if (files.isEmpty()) memory.media.remove(box) else memory.media[box]=files
    val choice=NewChoice(job.project,job.model,job.modelName,job.effort,accessOf(job.permission))
    // The order was the only holder of its choices: Back and New again must not start it another way.
    desk.keepChoice(peer,choice.json())
    memory.taskPeer.value=peer
    memory.task.value=choice
}

// The same for every listed computer, in the order they were given. Rows of several say which one they
// wait for.
// What the sheet of a new task says while its computer cannot take it. One that answers and refuses, or
// has Ryoni off, says that instead: "answers" would not be what the task waits for.
internal fun taskWait(link:DeskLink,name:String):String =
    if (link==DeskLink.Away) trf("Starts when %s answers.",name) else deskNote(link,name,"")

// open is the row whose sheet is up: it stays even once the list knows its thread.
internal fun waitingRows(jobs:List<OutboxJob>,shown:List<Computer>,pages:Map<String,DeskState>,open:String?=null):List<WaitingJob> {
    val given=jobs.associate { it.id to it.created }
    return shown.flatMap { computer ->
        val page=pages[computer.id]
        val away=page!=null && page.link!=DeskLink.Live && page.link!=DeskLink.Connecting
        val link=page?.link ?: DeskLink.Connecting
        waitingJobs(jobs,computer.id,page?.index ?: emptyWorkIndex(),computer.name,open).map {
            it.copy(away=away,turn=it.turn.waitingOn(link,computer.name))
        }.map { row ->
            if (shown.size<2) row else row.copy(where=computer.name+" · "+row.where)
        }
    }.sortedWith(compareBy({ given[it.turn.id] },{ it.turn.id }))
}

// Is the sheet of a waiting job still shown, and with which row? It follows the job in the queue; while
// its Edit box is open the last row it showed keeps the sheet up after the job went out, so typed words
// never vanish without a word. Box shut: a job that left closes the sheet as it always did.
internal fun shownJob(queued:List<WaitingJob>,held:String?,editing:Boolean,last:WaitingJob?):WaitingJob? {
    val id=held ?: return null
    queued.firstOrNull { it.turn.id==id }?.let { return it }
    return last?.takeIf { editing && it.turn.id==id }
}

// The sheet of one waiting job. Edit takes it out of the queue first, so nothing sends words that are
// being changed, and puts all of it back on the new thread page.
@Composable
internal fun WaitingJobSheet(desk:RyoniDesk,peer:Peer,waiting:WaitingJob,memory:ConversationMemory,
                             drafts:MutableMap<String,String>,scope:CoroutineScope,fail:(Exception)->Unit,
                             edited:(Boolean)->Unit={},dismiss:()->Unit) {
    val context=LocalContext.current
    val id=waiting.turn.id
    var replacing by remember(id) { mutableStateOf(false) }
    var leaving by remember(id) { mutableStateOf(false) }
    var removing by remember(id) { mutableStateOf(false) }
    var typing by remember(id) { mutableStateOf(false) }
    var openBox by remember(id) { mutableStateOf(false) }
    var trouble by remember(id) { mutableStateOf<String?>(null) }
    val box=ownKey(peer.id,newTask)
    // Nothing sends the order from under an open sheet, its question, or its Edit box: a task must not go
    // out with the old words while new ones are being typed. Closed, the sheet is let go and the order
    // goes out like any other. Left open, the screen going off is no answer: the hold lasts a while more.
    val life=LocalLifecycleOwner.current.lifecycle
    LifecycleStartEffect(id) {
        desk.hold(listOf(id))
        onStopOrDispose {
            val unanswered=(removing || replacing || openBox) && !life.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (unanswered) desk.stepAway(peer.id,id) else { desk.free(listOf(id));desk.deliver(peer.id) }
        }
    }
    // The sheet closes when the work is done, or letting go would send what is being removed.
    fun leave(work:suspend ()->Unit) {
        if (leaving) return
        leaving=true
        scope.launch {
            try { work() }
            catch (e:CancellationException) { throw e }
            catch (e:LinkException) { fail(e) }
            finally { dismiss() }
        }
    }
    fun takeBack() = leave { takeBack(desk,peer.id,id,drafts,memory) }
    // The background sender can take the job while the words are still being typed. A refused save keeps
    // the sheet open and says the sentence the desk gave; a job that went out says its words may already
    // have travelled, not that the computer is mute.
    fun keep(words:String) {
        if (typing) return
        typing=true
        trouble=null
        scope.launch {
            trouble=saveTyped(desk,peer.id,id,words,peer.name)
            typing=false
            if (trouble==null) dismiss()
        }
    }
    WaitingSheet(waiting,dismiss,{ removing=it },{ openBox=it; edited(it) },::keep,trouble) { option ->
        when (option) {
            // Closing lets go of it, and letting go sends.
            "send" -> dismiss()
            "again" -> leave { desk.retry(peer.id,id) }
            "remove" -> leave { desk.remove(peer.id,id) }
            "edit" -> if (drafts[box].isNullOrBlank() && box !in memory.media) takeBack() else replacing=true
            else -> {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Ryoni",waiting.turn.text))
                dismiss()
            }
        }
    }
    if (replacing) ReplaceDraft({ replacing=false }) { takeBack() }
}

// Save the words typed in the sheet: null when the desk took them, else the sentence it answered with.
// Every refusal leaves the job as it was, so the sheet can keep the words and show this. A job that is
// no longer the phone's to change went out: name what took the words, do not call the computer mute.
internal suspend fun saveTyped(desk:RyoniDesk,peer:String,id:String,words:String,who:String):String? =
    try { desk.edit(peer,id,text=words); null }
    catch (e:CancellationException) { throw e }
    catch (e:LinkException) {
        if (desk.jobs.value.none { it.id==id && it.peer==peer }) trf("%s may have this already.",who)
        else e.message ?: tr("Your computer is not answering.")
    }

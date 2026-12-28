package dev.ryoku.hub.ryoni

import dev.ryoku.hub.binder.picture
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.tr
import dev.ryoku.hub.ui.*
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.Base64

// The box the new thread page types into, and the key its picked files are held under. No thread has
// an empty id, so it can never be read as one.
internal const val newTask = ""

internal fun NewChoice.json() = JSONObject().put("project",project).put("model",model).put("modelName",modelName)
    .put("effort",effort).put("access",access.id)

internal fun JSONObject.newChoice() = NewChoice(optString("project"),optString("model"),optString("modelName"),
    optString("effort"),accessOf(optString("access")))

internal fun accessOf(id:String) = Access.entries.firstOrNull { it.id==id } ?: Access.Default

// The order Start leaves in the outbox. The first line stands in for a title until the desktop names it.
internal fun newThreadOrder(peer:String,choice:NewChoice,projects:List<Project>,text:String,files:List<Attachment>) =
    text.trim().let { words ->
        OutboxJob(id="",peer=peer,kind=JobKind.NewThread,created=0L,project=choice.project,
            projectName=projects.firstOrNull { it.id==choice.project }?.name ?: tr("No project"),
            threadTitle=words.lineSequence().first().take(120),model=choice.model,modelName=choice.modelName,
            effort=choice.effort,permission=choice.access.id,text=words,attachments=files)
    }

// The page opens on the choices of last time, or on the project a "+" was pressed under. Words and files
// still waiting in the box keep the project they were written under instead.
internal fun openedChoice(last:NewChoice,from:String,drafted:Boolean) =
    if (from.isEmpty() || drafted) last else last.copy(project=from)

// The page's memory read now, not as the screen last drew it: taken or closed, there is nothing to start.
internal fun ConversationMemory.mayStart() = task.value!=null && starting.value==null

// Where the page goes once Start is pressed: the new thread's id, "" for back to the list, or null to
// keep waiting. It waits only while the computer is answering and has not been asked and failed.
internal fun startedAt(order:String,made:Map<String,String>,jobs:List<OutboxJob>,link:DeskLink?):String? {
    made[order]?.let { return it }
    val job=jobs.firstOrNull { it.id==order } ?: return ""
    val stuck=job.state==JobState.Failed || job.state==JobState.Unsure || job.state==JobState.Waiting && job.tries>0
    return if (stuck || link!=DeskLink.Live) "" else null
}

// A picture read back from the outbox has its bytes but no thumbnail.
internal fun Attachment.pictured() =
    if (data.isEmpty() || preview!=null) this else copy(preview=picture(Base64.getDecoder().decode(data),512))

// The New thread page: its words are a draft of the desk's, its Start an order in the outbox.
@Composable
internal fun NewTaskHost(desk:RyoniDesk, peer:Peer, page:DeskState, approvals:Boolean, name:String,
                         drafts:MutableMap<String,String>, memory:ConversationMemory, scope:CoroutineScope,
                         opened:(ThreadItem,ThreadCopy?)->Unit, queued:(String)->Unit,
                         computers:List<Triple<String,String,String>>, pick:(String)->Unit) {
    val choice=memory.task.value ?: return
    val starting=memory.starting.value
    val projects=(page.index ?: emptyWorkIndex()).projects
    val live=page.link==DeskLink.Live
    var engines by remember { mutableStateOf<List<EngineChoice>?>(null) }
    var defaults by remember { mutableStateOf(ThreadDefault()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Each computer keeps its own new thread: its words, its files and its choices.
    val box=ownKey(peer.id,newTask)
    val files=memory.media[box].orEmpty()
    val text=starting?.text ?: drafts[box].orEmpty()

    fun edit(value:String) {
        if (value.length>promptLimit) { error=tr("Messages can have up to 24,000 characters.");return }
        error=null
        if (value.isEmpty()) drafts.remove(box) else drafts[box]=value
        desk.setDraft(peer.id,newTask,value)
    }
    fun keep(next:NewChoice) {
        memory.task.value=next
        scope.launch { desk.keepChoice(peer.id,next.json()) }
    }
    fun close() {
        memory.task.value=null
        memory.starting.value=null
    }
    val media=rememberMedia(ownKey(peer.id,"new"),files,{ chosen ->
        if (chosen.isEmpty()) memory.media.remove(box) else memory.media[box]=chosen
    },{ words -> edit(listOf(drafts[box].orEmpty().trimEnd(),words).filter { it.isNotEmpty() }.joinToString(" ")) },
        { error=it })

    fun start() {
        if (busy || media.loading || !memory.mayStart()) return
        if (files.withAttachments(text.trim()).length>promptLimit) {
            error=tr("Use a shorter prompt or remove a file. The limit is 24,000 characters.")
            return
        }
        busy=true
        error=null
        val order=newThreadOrder(peer.id,choice.fitted(projects,engines,page.version,approvals),projects,text,files)
        // The page's own scope would die with the page, between the order and the sender being told.
        scope.launch {
            try {
                val job=desk.add(order)
                desk.keepChoice(peer.id,choice.json())
                drafts.remove(box)
                desk.setDraft(peer.id,newTask,"")
                memory.media.remove(box)
                if (memory.task.value==null) return@launch
                if (live) memory.starting.value=job else { close();queued(job.project) }
            } catch (e:CancellationException) { throw e }
            catch (e:LinkException) { error=e.message }
            finally { busy=false }
        }
    }

    // The saved list at once, the computer's own when it answers.
    LaunchedEffect(peer.id,live) {
        if (engines==null) engines=desk.savedEngines(peer.id).ifEmpty { null }
        defaults=desk.threadDefault(peer.id)
        engines=desk.engines(peer.id)
        defaults=desk.threadDefault(peer.id)
    }
    // Kept with the draft, so it comes back under the project shown here.
    val written=starting==null && (text.isNotEmpty() || files.isNotEmpty())
    LaunchedEffect(peer.id,written,choice) { if (written) desk.keepChoice(peer.id,choice.json()) }
    LaunchedEffect(starting?.id) {
        val order=starting ?: return@LaunchedEffect
        val id=combine(desk.made,desk.jobs,desk.state) { _,jobs,state ->
            startedAt(order.id,desk.made.value,jobs,state[peer.id]?.link)
        }.filterNotNull().first()
        if (id.isEmpty()) { close();queued(order.project);return@LaunchedEffect }
        // The thread page takes over only once it has the words to show, sent or still waiting, so it
        // never stands empty in between.
        var copy:ThreadCopy?=null
        for (turn in 0 until 10) {
            copy=try { desk.loadThread(peer.id,id) } catch (e:CancellationException) { throw e }
                catch (e:Exception) { null }
            if (copy?.chat?.turns?.any { it.mine }==true || desk.jobs.value.any { it.thread==id }) break
            delay(300)
        }
        val row=copy?.entry ?: ThreadItem(id,order.threadTitle,order.project,"",order.modelName,order.permission,"")
        memory.opens(order,desk.jobs.value,id)
        close()
        opened(row.copy(peer=peer.id),copy)
    }
    DisposableEffect(peer.id) { onDispose { desk.flushSoon() } }
    BackHandler { close() }

    NewTaskPage(text,::edit,PromptMedia(files.size,media.photo,media.file,media.dictate),projects,engines,choice,::keep,
        page.version,approvals,taskWait(page.link,name),
        error,starting!=null,busy || media.loading,::start,::close,peer.id,computers,pick,defaults) {
        AttachmentStrip(files) { item ->
            val remaining=files-item
            if (remaining.isEmpty()) memory.media.remove(box) else memory.media[box]=remaining
        }
    }
}

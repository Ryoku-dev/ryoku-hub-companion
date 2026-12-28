package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.view
import androidx.activity.compose.BackHandler
import android.content.ClipboardManager
import android.content.ClipData
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ryoku.hub.kit.KitController
import dev.ryoku.hub.binder.picture
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.*
import java.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import dev.ryoku.hub.Pc

// The list, the requests and what the link can promise all come from the desk, so the screen and the
// background sender read one memory. A quiet computer empties nothing here: the desk decides what is
// kept, and the page keeps showing what the phone remembers, with one line saying when it was written.
// Every paired computer is listed, and whatever is done to a row goes to the computer of that row.
@Composable
internal fun WorkspaceHost(desk:RyoniDesk, link:LinkClient, paired:List<Peer>, selected:String, desktop:Desktop?,
                           actions:Actions, memory:ConversationMemory, showReviews:Boolean, consumed:()->Unit,
                           noticed:String, answered:()->Unit) {
    val scope = rememberCoroutineScope()
    val life = LocalLifecycleOwner.current.lifecycle
    val list = rememberLazyListState()
    val context = LocalContext.current
    val threadState = rememberSaveableStateHolder()
    val prefs = remember { context.getSharedPreferences("ryoni",0) }
    // The computer the page lists, or all of them while this is empty.
    var chosen by remember { mutableStateOf(prefs.getString("computer","").orEmpty()) }
    fun choose(id:String) { chosen=id; prefs.edit().putString("computer",id).apply() }
    // What the computers the Hub page does not show say this phone may do.
    val desktops = remember { mutableStateMapOf<String,Desktop>() }
    fun desktopOf(id:String) = if (id==selected) desktop else desktops[id]
    fun peerOf(id:String) = paired.firstOrNull { it.id==id }
    fun nameOf(id:String) = desktopOf(id)?.name ?: peerOf(id)?.name.orEmpty()
    val computers = paired.map { Computer(it.id,nameOf(it.id)) }
    val shown = shownComputers(computers,chosen)
    val names = if (shown.size>1) shown.associate { it.id to it.name } else emptyMap()
    val drafts = remember { mutableStateMapOf<String,String>() }
    var drawer by remember { mutableStateOf(false) }
    // The switcher and the Computers sheet open from pages with a field that may hold the keyboard.
    val later=rememberAfterKeyboard()
    var browsing by remember { mutableStateOf(false) }
    // Words waiting to replace a draft: the computer, the project and the words.
    var discussion by remember { mutableStateOf<Triple<String,String,String>?>(null) }
    var held by rememberSaveable { mutableStateOf<String?>(null) }
    // The Edit box of a waiting sheet, and the row it was last shown with. A job that goes out while the
    // box is open leaves the sheet up with its words: the person closes it, or Save says what happened.
    // Turning the phone does not recreate this screen, so remembering the row is enough.
    var editing by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf<WaitingJob?>(null) }
    var picker by remember { mutableStateOf<Job?>(null) }
    var models by remember { mutableStateOf<List<ModelOption>?>(null) }
    var project by memory.project
    var tab by memory.tab
    var threadId by memory.threadId
    val pages by desk.state.collectAsState()
    val jobs by desk.jobs.collectAsState()
    fun linkOf(id:String) = pages[id]?.link ?: DeskLink.Connecting
    fun liveOf(id:String) = linkOf(id)==DeskLink.Live
    fun versionOf(id:String) = pages[id]?.version ?: 1
    // All of them for finding the open thread, the listed ones for the page.
    // Ages go on while nothing is heard, so the rows are merged again as each minute starts.
    val minute by produceState(0L,life) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { val now=System.currentTimeMillis(); value=now/60000; delay(60000-now%60000) }
        }
    }
    val everyone = remember(computers,pages,minute) { merged(computers,pages) }
    val listed = remember(shown,pages,minute) { merged(shown,pages) }
    // Bots, Home, GitHub and a new task belong to one computer. It is held per visit of a tab.
    val was = remember(chosen,tab) { arrayOf("") }
    val here = peerOf(hereComputer(shown,pages,was[0]).id) ?: return
    was[0]=here.id
    val page = pages[here.id] ?: DeskState()
    val index = listed.index
    var threadPeer by memory.threadPeer
    var asking by remember { mutableStateOf(emptySet<String>()) }
    var sheet by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<ThreadItem?>(null) }
    var copy by remember { mutableStateOf<ThreadCopy?>(null) }
    var gone by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val commands = remember { Commands() }
    var trashed by remember { mutableStateOf<ThreadItem?>(null) }
    var binned by remember { mutableStateOf(false) }
    // The way back after a delete lasts this long on any page; the bin holds the thread after that.
    LaunchedEffect(trashed) { if (trashed!=null) { delay(8000); trashed=null } }
    var refresh by remember { mutableIntStateOf(0) }
    var poll by remember { mutableStateOf<Job?>(null) }
    val thread = everyone.index?.threads?.firstOrNull { it.id==threadId && it.peer==threadPeer }
        ?: copy?.entry?.takeIf { it.id==threadId }?.copy(peer=threadPeer)
        ?: opened?.takeIf { it.id==threadId && it.peer==threadPeer }
    val chat = copy?.chat
    // Which threads finished since this phone last looked at them.
    val seen = remember { SeenThreads(prefs) }
    LaunchedEffect(pages,threadPeer,threadId,copy?.entry?.updated) {
        for ((peer,page) in pages) {
            val threads=page.index?.threads ?: continue
            val open=if (peer==threadPeer) threadId.orEmpty() else ""
            seen.keep(peer,seenMarks(seen.of(peer),threads,open,copy?.entry?.takeIf { it.id==open }?.updated ?: 0L))
        }
    }
    val done = everyone.index?.threads.orEmpty().filter { it.finishedSince(seen.of(it.peer)[it.id]) }.map { it.key }.toSet()
    val dialogs = copy?.requests.orEmpty()
    // The computers that answered an approval with "approvals", and what their status said then.
    val refusals = remember { mutableStateMapOf<String,String>() }
    fun rights(id:String) = desktopOf(id)?.reviews.toString()
    fun blockOf(id:String) = answerBlock(linkOf(id),desktopOf(id)?.reviews,refusals[id]==rights(id),nameOf(id))
    val waitingThreads = computers.flatMap { computer ->
        owedThreads(jobs,computer.id,computer.name).map { (id,rows) ->
            ownKey(computer.id,id) to rows.map { it.waitingOn(linkOf(computer.id),computer.name) }
        }
    }.toMap()
    // Words the computer took but has not shown yet keep their row, instead of blinking out and coming
    // back as somebody else's answer. A removed row was never taken, so it stays gone.
    var pull by remember(threadPeer,threadId) { mutableIntStateOf(0) }
    LaunchedEffect(jobs,threadPeer,threadId) {
        val id=threadId ?: return@LaunchedEffect
        val box=ownKey(threadPeer,id)
        if (linkOf(threadPeer)==DeskLink.Unpaired) { memory.owed.remove(box); memory.sending.remove(box); return@LaunchedEffect }
        val held=jobs.filter { it.peer==threadPeer && it.kind==JobKind.Message && it.thread==id }
        if (memory.follow(box,held,copy?.chat,desk::arrived)) pull++
    }
    LaunchedEffect(copy?.chat) {
        val chat=copy?.chat ?: return@LaunchedEffect
        val box=ownKey(threadPeer,threadId ?: return@LaunchedEffect)
        memory.owed[box]?.let { owed ->
            memory.owed[box]=owed.page(chat.turns.filter { it.mine }.map { it.id },chat.queue.map { it.text })
        }
    }

    // What waited and went while its page was not open: one line, until tapped or the person moves on.
    val log = remember { wentLog(context) }
    val gonePast by log.rows.collectAsState()
    val toTell = unseen(gonePast,paired.map { it.id },threadPeer,threadId)
    // Moving on counts only from a page that had the line on it.
    fun told() { if (thread==null && memory.task.value==null) log.drop(toTell) }
    LaunchedEffect(gonePast,threadPeer,threadId) {
        log.drop(gonePast-toTell.toSet())
        // A thread that took words from here and was not opened since says Done when it is.
        for ((peer,rows) in toTell.filterNot { it.task }.groupBy { it.peer })
            seen.keep(peer,seen.of(peer)+rows.associate { it.thread to 0L })
    }
    fun change(item:ThreadItem?) {
        if (item!=null) told()
        if (item!=null && threadId==item.id && threadPeer==item.peer) {drawer=false;return}
        drawer=false
        held=null
        browsing=false
        threadId?.let { memory.left(ownKey(threadPeer,it),copy?.chat) }
        memory.task.value=null
        memory.starting.value=null
        picker?.cancel()
        models=null
        poll?.cancel()
        commands.cancel()
        opened=null
        gone=false
        threadId=item?.id
        threadPeer=item?.peer.orEmpty()
        copy=null
        error=null
    }
    fun select(next:WorkTab) {
        binned=false
        if (next!=tab) told()
        if (next==tab && thread==null && memory.task.value==null) {threadId=null;refresh++;return}
        change(null)
        tab=next
    }
    fun again() { error=null; refresh++ }
    // Asking at once, whatever the rhythm was doing. The desk keeps the page while the computer is away.
    // The computer on the screen: its list keeps the page's own rhythm and turns the spinner.
    val front = frontComputer(memory.taskPeer.value.takeIf { memory.task.value!=null },thread?.peer,here.id)
    fun reload() { if (front !in asking) refresh++ }
    fun fail(e:Exception) {
        error = (e as? LinkException)?.message ?: tr("Couldn’t reach Ryoni. Check your connection.")
        if (e is LinkException && e.code == 401) actions.refresh()
    }

    fun action(owner:String,ask:Boolean=true,work:suspend ()->Unit) {
        if (commands.on(owner)) { actions.say(tr("Wait for the last action to finish.")); return }
        poll?.cancel()
        error=null
        commands.start(scope,owner) {
            try {
                work()
                // The poll was stopped for this command: without a fresh one the open thread goes quiet.
                if (ask) again() else pull++
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { ensureActive(); fail(e) }
        }
    }

    fun clip(text:String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Ryoni",text))
    }
    // One row's menu. Every move here is the phone's own queue, so a quiet computer never has to answer
    // for it, and "send" only asks the sender to run again now.
    fun outbox(turn:PendingTurn,op:String,take:(OutboxJob)->Unit={}) {
        val owner=jobs.firstOrNull { it.id==turn.id }?.peer ?: threadPeer
        when (op) {
            "copy" -> clip(turn.text)
            // Asked anyway, the computer may be back; while it is not, the tap says why nothing went.
            "send" -> {
                desk.deliver(owner)
                offReason(linkOf(owner),nameOf(owner)).let { if (it.isNotEmpty()) actions.say(it) }
            }
            "again" -> action(owner,ask=false) { desk.retry(owner,turn.id) }
            "edit" -> {
                val job=jobs.firstOrNull { it.id==turn.id && it.peer==owner } ?: return
                action(owner,ask=false) { takeOut(desk,owner,job.id,{ take(job) },actions::say) }
            }
            else -> action(owner,ask=false) { desk.remove(owner,turn.id) }
        }
    }

    fun respond(item:Review,reply:Reply,owner:String) {
        val to=peerOf(owner) ?: return
        if (blockOf(owner).isNotEmpty()) return
        action(owner) {
            try { link.onDesktop(to) { json("ryoni/review/"+item.id.ticket(),item.payload(reply)) } }
            catch (e:LinkException) { if (e.reason=="approvals") refusals[owner]=rights(owner); throw e }
            if (item.thread.isNotEmpty()) copy=copy?.let { it.copy(requests=it.requests-item) }
            if (reply !is Reply.Cancel) actions.say(tr("Answer sent."))
        }
    }

    // One thread's menu, from its row or its own page. A thread that was put away or deleted closes.
    fun organize(target:ThreadItem,request:ThreadAction) {
        val to=peerOf(target.peer) ?: return
        if (!deskAllows(request.name,liveOf(to.id))) { actions.say(offReason(linkOf(to.id),nameOf(to.id))); return }
        action(to.id) {
            link.onDesktop(to) { json("ryoni/threads/"+target.id.ticket(),request.body(version=versionOf(to.id))) }
            seen.forget(to.id,target.id)
            if (request.name=="delete") { trashed=target; tab=WorkTab.Threads }
            if (request.name in listOf("snooze","settle","reopen","wake","delete") && threadId==target.id &&
                threadPeer==target.peer) change(null)
        }
    }
    fun restore(target:ThreadItem) {
        val to=peerOf(target.peer) ?: return
        action(to.id) {
            link.onDesktop(to) { json("ryoni/trash/"+target.id.ticket(),restoreBody()) }
            trashed=null
            actions.say(trf("Restored %s",target.title))
        }
    }
    // The computer a new thread is for. from is a project's key, or empty for none.
    fun writer(from:String) = newThreadComputer(taking(computers,pages),from.substringBefore('/',""),chosen,
        prefs.getString("new-computer","").orEmpty(),here.id)
    // The new thread page with the choices of last time. moved: the words just came from project.
    fun openTask(owner:String,project:String,moved:Boolean=false) = scope.launch {
        drawer=false
        val last=desk.choice(owner)?.newChoice() ?: NewChoice()
        val box=ownKey(owner,newTask)
        memory.taskPeer.value=owner
        memory.task.value=openedChoice(last,project,!moved && (!drafts[box].isNullOrBlank() || box in memory.media))
    }
    // Words from elsewhere fill an empty draft. One with other words in it is asked about first.
    fun fill(owner:String,project:String,words:String) {
        drafts[ownKey(owner,newTask)]=words
        desk.setDraft(owner,newTask,words)
        openTask(owner,project,moved=true)
    }
    fun startThread(from:String,words:String) {
        val owner=writer(from)
        val id=from.substringAfter('/')
        val held=drafts[ownKey(owner,newTask)].orEmpty()
        if (words.isEmpty()) openTask(owner,id)
        else if (held.isBlank() || held==words) fill(owner,id,words)
        else discussion=Triple(owner,id,words)
    }
    fun create(from:String) { startThread(from,"") }

    val ids = paired.map { it.id }
    LaunchedEffect(ids) {
        drafts.clear()
        for (id in ids) desk.drafts(id).forEach { (thread,words) -> drafts[ownKey(id,thread)]=words }
    }
    // A computer taken off the phone takes its open pages with it.
    LaunchedEffect(ids) {
        if (threadId!=null && threadPeer !in ids) change(null)
        if (memory.task.value!=null && memory.taskPeer.value !in ids) { memory.task.value=null; memory.starting.value=null }
    }
    LaunchedEffect(ids) { memory.keepFiles(desk,ids) }
    // Words typed in a box belong to the phone: the desk writes them half a second after the last key,
    // and a page that closes hands them over before its own scope is gone.
    DisposableEffect(threadPeer,threadId) {
        onDispose { desk.flushSoon() }
    }
    LaunchedEffect(showReviews) {
        if (showReviews) { select(WorkTab.Review);consumed() }
    }
    // A notice about another computer than the one listed turns the page to it.
    LaunchedEffect(noticed) {
        if (noticed.isEmpty()) return@LaunchedEffect
        followed(shown,chosen,noticed).let { if (it!=chosen) choose(it) }
        answered()
    }
    LaunchedEffect(index,chosen) {
        if (projectGone(project,shown,pages)) project=""
    }
    // Every computer is asked on its own, so one that is away holds no other back. The one on the screen
    // every six seconds while it answers, the others every thirty. Away, one is asked three times at a
    // quarter of a minute and settles to half a minute, and only while the app is on screen.
    for (computer in paired) key(computer.id) {
        val first=computer.id==front
        val asksStatus=computer.id!=selected
        LaunchedEffect(computer.id,first,asksStatus,refresh,life) {
            life.repeatOnLifecycle(Lifecycle.State.STARTED) {
                desk.open(computer.id)
                var tries=0
                while (isActive) {
                    asking+=computer.id
                    try { desk.refresh(computer.id) } finally { asking-=computer.id }
                    if (!isActive) return@repeatOnLifecycle
                    val live=desk.state.value[computer.id]?.link==DeskLink.Live
                    if (live && first) error=null
                    // The Hub page asks its own computer what this phone may do; for the others it is asked here.
                    if (live && asksStatus) try {
                        desktops[computer.id]=link.status(computer).view(desktops[computer.id])
                    } catch (e:CancellationException) { throw e }
                    catch (e:LinkException) { desktops.remove(computer.id) }
                    tries++
                    delay(listDelay(first,live,tries))
                }
            }
        }
    }
    // One thread: the page the phone holds appears at once and the computer is asked right after, then in
    // the rhythm of a live page, or on the slower one while it is away. One that answers the list
    // meanwhile is asked without waiting that out.
    LaunchedEffect(threadPeer,threadId,tab,refresh,pull,life) {
        poll=currentCoroutineContext().job
        val id=threadId ?: return@LaunchedEffect
        val owner=threadPeer
        val row=thread
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (copy==null) copy=desk.thread(owner,id)
            var tries=0
            while (isActive) {
                val latest=try { desk.loadThread(owner,id) }
                catch (e:CancellationException) { throw e }
                catch (e:Exception) {
                    // A thread the computer says is gone keeps its page open to say so, with its own words.
                    if ((e as? LinkException)?.code==404) { gone=true; copy=null; opened=row } else fail(e)
                    return@repeatOnLifecycle
                }
                if (latest!=null) {
                    copy=latest.let { made -> copy?.let { made.copy(chat=made.chat.merge(it.chat)) } ?: made }
                    error=null
                }
                tries++
                if (desk.state.value[owner]?.link==DeskLink.Live) delay(if (copy?.chat?.busy==true) 1150L else 3100L)
                else withTimeoutOrNull(if (tries<3) 15000L else 30000L) {
                    desk.state.first { it[owner]?.link==DeskLink.Live }
                }
            }
        }
    }
    // A pulled grant or a lost pairing takes the saved pages with it, so an open chat closes itself.
    val owner = if (memory.task.value!=null) memory.taskPeer.value else threadPeer
    CloseWithShut(ids,owner,pages) { change(null) }
    BackHandler { if (drawer) drawer=false else if (thread!=null) change(null) else if(tab!=WorkTab.Threads) select(WorkTab.Threads) else actions.back() }

    discussion?.let { (owner,id,words) ->
        ReplaceDraft({discussion=null}) { fill(owner,id,words) }
    }
    val writing=peerOf(memory.taskPeer.value)
    if (memory.task.value!=null && writing!=null) {
        // The thread is listed where it was made, and the next one starts there.
        fun made() {
            prefs.edit().putString("new-computer",writing.id).apply()
            followed(shown,chosen,writing.id).let { if (it!=chosen) choose(it) }
            memory.madeThread()
        }
        key(writing.id) {
            NewTaskHost(desk,writing,pages[writing.id] ?: DeskState(),desktopOf(writing.id)?.reviews!=false,
                nameOf(writing.id),drafts,memory,scope,opened={ row,saved ->
                    change(row)
                    opened=row
                    copy=saved
                    made()
                    refresh++
                },queued={ target ->
                    change(null)
                    made()
                    if (project!=ownKey(writing.id,target)) project=""
                    list.requestScrollToItem(0)
                },computers=computers.map { Triple(it.id,it.name,offReason(linkOf(it.id),it.name)) },
                pick={ openTask(it,"") })
        }
        return
    }
    val at=peerOf(threadPeer)
    if (thread!=null && at!=null) {
        val path="ryoni/threads/"+thread.id.ticket()
        val box=ownKey(at.id,thread.id)
        val draft=drafts[box].orEmpty()
        val files=memory.media[box].orEmpty()
        val saved=pages[at.id] ?: DeskState()
        val name=nameOf(at.id)
        val live=liveOf(at.id)
        val remote=desktopOf(at.id)
        val why=blockOf(at.id)
        fun keep(value:String) {
            if (value.isEmpty()) drafts.remove(box) else drafts[box]=value
            desk.setDraft(at.id,thread.id,value)
        }
        fun edit(value:String) {
            if (value.length>24000) {error=tr("Messages can have up to 24,000 characters.");return}
            keep(value)
        }
        // A waiting turn taken back into the composer: its words and files first, whatever was typed
        // after them still behind.
        fun back(job:OutboxJob) {
            // A picture read back from the disk has no thumbnail yet.
            val kept=job.attachments.map { if (it.preview!=null || it.data.isEmpty()) it
                else it.copy(preview=runCatching { picture(Base64.getDecoder().decode(it.data),512) }.getOrNull()) }.returned(files)
            if (kept.isEmpty()) memory.media.remove(box) else memory.media[box]=kept
            // The job is gone already, so its words are kept whole; the send says when they are too long.
            keep(givenBack(draft,job.text))
        }
        val folder=saved.index?.projects?.firstOrNull {it.id==thread.project && !it.local}
        val changes=rememberChanges(link,at,thread.id,saved.version,remote,live,chat?.busy==true,
            chat?.turns?.size ?: 0)
        if (browsing && folder!=null && remote?.files==true) {
            ProjectPane(link,at,folder,mention={ path ->
                val mention=if (path.any {it.isWhitespace()}) "@\""+path+"\"" else "@"+path
                edit(listOf(draft.trimEnd(),mention).filter {it.isNotEmpty()}.joinToString(" ")+" ")
                browsing=false
            },close={browsing=false})
            return
        }
        if (changes?.shown==true) {
            ChangesScreen(changes,saved,remote,name,draft,::edit,scope)
            return
        }
        val media=rememberMedia(box,files,{ chosen ->
            if (chosen.isEmpty()) memory.media.remove(box) else memory.media[box]=chosen
        },{insert->edit(listOf(draft.trimEnd(),insert).filter {it.isNotEmpty()}.joinToString(" "))},{error=it})
        // What the phone still owes this thread, with the words the computer took but has not shown.
        val waiting=pendingTurns(jobs,at.id,thread.id,name).map { it.waitingOn(saved.link,name) }+
            memory.owed[box]?.rows.orEmpty()
        fun submit(request:ThreadAction) {
            // A turn that broke goes again as its own send, past the composer's words and files.
            if (request.name=="again") {
                action(at.id,ask=false) {
                    val order=OutboxJob(id=newJobId(),peer=at.id,kind=JobKind.Message,created=0L,thread=thread.id,
                        threadTitle=thread.title,text=request.text)
                    memory.sends(box,order,chat)
                    desk.add(order)
                }
                return
            }
            val sending=request.name in listOf("send","steer","queue")
            if (!deskAllows(request.name,live)) return
            if (sending && files.withAttachments(request.text.trim()).length>24000) {
                error=tr("Use a shorter prompt or remove a file. The limit is 24,000 characters.")
                return
            }
            if (sending && media.loading) return
            if (sending) {
                // One way to send: the words go into the outbox and the sender decides when the computer
                // can take them. Its refusal keeps the draft, and says its own sentence.
                action(at.id,ask=false) {
                    val order=OutboxJob(id=newJobId(),peer=at.id,kind=JobKind.Message,created=0L,thread=thread.id,
                        threadTitle=thread.title,action=request.name,text=request.text.trim(),attachments=files)
                    memory.sends(box,order,chat)
                    desk.add(order)
                    memory.position(box).requestScrollToItem(0)
                    drafts.remove(box)
                    desk.setDraft(at.id,thread.id,"")
                    memory.media.remove(box)
                }
                return
            }
            if (request.name in listOf("snooze","settle","reopen","wake","delete")) {
                organize(thread,request)
                return
            }
            action(at.id) {
                link.onDesktop(at) { json(path,request.body(version=saved.version)) }
                if (request.name=="editQueue") edit(request.text)
            }
        }
        fun chooseModel() {
            if (!deskAllows("model",live)) return
            picker?.cancel()
            models=null
            picker=scope.launch {
                try {
                    val rows=link.onDesktop(at) { json(path+"/models").models() }
                    ensureActive()
                    models=rows
                } catch(e:CancellationException) {throw e}
                catch(e:Exception) {ensureActive();models=emptyList();fail(e)}
            }
        }
        val editor=ThreadEditor(draft,::edit,PromptMedia(files.size,media.photo,media.file,media.dictate),
            commands.on(at.id) || media.loading,::submit,models,::chooseModel,copy=::clip,share={ text ->
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type="text/plain"
                    putExtra(Intent.EXTRA_TEXT,text)
                },null))
            },live=live,name=name,version=saved.version,off=offReason(saved.link,name))
        val folderName=saved.index?.projects?.firstOrNull { it.id==thread.project }?.name ?: "Ryoni"
        key(box) {
            ThreadPage(thread,if (paired.size>1) "$name · $folderName" else folderName,chat,
                editor,memory.position(box),back={change(null)},sidebar={ later { drawer=true } },older={action(at.id) {
                    val shown=chat ?: return@action
                    val first=shown.turns.firstOrNull()?.id ?: return@action
                    val earlier=link.onDesktop(at) {json(path+"?before="+first.ticket()).transcript(thread.id)}
                    copy=copy?.let { it.copy(chat=it.chat.copy(turns=(earlier.turns+it.chat.turns).distinctBy { turn -> turn.id },more=earlier.more)) }
                }},retry=::again,error=error,requests=dialogs,why=why,reply={ item,reply -> respond(item,reply,at.id) },
                saved=copy?.savedAt?.takeIf { it>0L }?.let { trf("Saved copy from %s",savedClock(it)) }.orEmpty(),
                notice=threadNotice(saved.link,name),
                empty=when {
                    gone -> trf("This conversation is not on %s any more.",name)
                    chat!=null -> ""
                    live -> ""
                    else -> trf("Not saved on this phone yet. It opens when %s answers.",name)
                },
                browse=if(folder==null) null else ({
                    if (remote?.files==true) browsing=true
                    // Locked, the computer shows no files whatever the switch says.
                    else error=deskNote(if (remote?.locked==true) DeskLink.Locked else saved.link,name,"")
                        .ifEmpty { trf("Turn on %s to browse projects.",Pc.files) }
                }),
                pendingTurns=waiting,pendingAction={ turn,op -> outbox(turn,op,::back) },
                changes=changes?.entry(deskNote(saved.link,name,"")),
                snoozes={ snoozeChoices(saved.version) }) {
                    AttachmentStrip(files) { item ->
                        if (!commands.on(at.id)) {
                            val remaining=files-item
                            if (remaining.isEmpty()) memory.media.remove(box) else memory.media[box]=remaining
                        }
                    }
                }
        }
        if (drawer) (if (shown.any { it.id==at.id }) listed else everyone).index?.let { all ->
            ThreadSwitcher(all,thread,drafts.keys+memory.media.keys+waitingThreads.keys,::change,::create,names,done,{drawer=false})
        }
        return
    }
    val data=index ?: emptyWorkIndex()
    val blank=index==null && shown.all { linkOf(it.id)==DeskLink.Connecting }
    val attention=data.threads.filter { it.state=="attention" }
    val questions=data.tasks.filter { it.forYou }
    val waiting=listed.reviews.size+attention.size+questions.size
    val queued=waitingRows(jobs,shown,pages,held)
    // An invitation only while some listed computer could answer it; else the first one's own sentence.
    val nothing=if (data.threads.isNotEmpty() || shown.any { linkOf(it.id) in listOf(DeskLink.Live,DeskLink.Connecting) }) null
        else emptyThreads(linkOf(shown.first().id),index!=null,shown.first().name)
    val away=emptyWork(shown.map { linkOf(it.id) },index!=null,shown.first().name)
    val blankMove:(ComputerMove)->Unit={ move -> if (move==ComputerMove.Pair) actions.open(Page.Pair) else reload() }
    val label=if (shown.size>1) tr("your computers") else shown.first().name
    // Bots, Home and GitHub say whose they are once there is more than one to mean.
    val hereName=nameOf(here.id)
    val hereLive=liveOf(here.id)
    val owned:@Composable (@Composable ()->Unit)->Unit={ content ->
        if (paired.size>1) OnComputer(hereName,content) else content()
    }
    // The empty list says the same sentence in full, so the quiet line under the switch stands down there.
    Workspace(label,tab,::select,actions::open,waiting,
        threadsLine(shown,pages,when (tab) {
            WorkTab.Threads -> nothing!=null
            WorkTab.Tasks -> away!=null && data.tasks.isEmpty() && queued.none { it.task }
            WorkTab.Review -> away!=null && waiting==0
            else -> false
        },if (tab==WorkTab.Threads) queued.size else 0),
        commands.any || (front in asking && tab!=WorkTab.Threads) || blank,error,::reload,{ later { sheet=true } },
        sent=wentLine(toTell),openSent={
            val (there,one)=wentTo(toTell)
            val row=one?.let { to -> everyone.index?.threads?.firstOrNull { it.id==to.thread && it.peer==to.peer } }
            (one?.peer ?: toTell.firstOrNull()?.peer)?.let { to -> followed(shown,chosen,to).let { if (it!=chosen) choose(it) } }
            told()
            select(there)
            if (row!=null) change(row) else list.requestScrollToItem(0)
        }) { current ->
        if (!blank && current==tab) when(current) {
            WorkTab.Threads -> if (binned) DeletedPane(link,paired.filter { peer ->
                    shown.any { it.id==peer.id } && versionOf(peer.id)>=dedupVersion
                },shown.map { it.id }.filter(::liveOf).toSet(),names,refresh,::reload,
                restored={ if (trashed?.id==it.id && trashed?.peer==it.peer) trashed=null
                    actions.say(trf("Restored %s",it.title)); again() },close={ binned=false })
            else threadState.SaveableStateProvider("threads") {
                ThreadList(data,list,project,{ project=it; scope.launch { list.scrollToItem(0) } },
                    ::change,::create,{ commands.on(it.peer) },front in asking,::reload,drafts.keys+memory.media.keys,
                    waiting=waitingThreads,blank=nothing,
                    blankMove=blankMove,
                    organize=::organize,moves={ row ->
                        ThreadMoves(versionOf(row.peer),blockOf(row.peer).isEmpty()) { snoozeChoices(versionOf(row.peer)) }
                    },
                    bin=if (shown.none { versionOf(it.id)>=dedupVersion }) null else ({ binned=true }),
                    computers=names,
                    lead={ if (paired.size>1) ComputerChip(if (shown.size>1) tr("All computers") else label) {
                        later { sheet=true }
                    } },
                    off={ row,move ->
                        if (deskAllows(move,liveOf(row.peer))) "" else offReason(linkOf(row.peer),nameOf(row.peer))
                    },
                    below={
                        trashed?.let { row -> DeletedNote(row.title,liveOf(row.peer) && !commands.on(row.peer),{ restore(row) },
                            Modifier.align(Alignment.BottomCenter)) }
                    },unsent=ownKey(writer(project),newTask).let { !drafts[it].isNullOrBlank() || it in memory.media },
                    begun=begunThreads(shown,drafts,memory.media),openBegun={ openTask(it,"") },
                    queued=queued,openJob={ held=it.turn.id },done=done)
            }
            WorkTab.Dashboard -> owned {
                val own=merged(listOf(Computer(here.id,hereName)),pages)
                val work=own.index ?: emptyWorkIndex()
                key(here.id) {
                    DashboardPane(desk,here,refresh,work,own.reviews.size+
                        work.threads.count { it.state=="attention" }+work.tasks.forYou(),hereLive,::select)
                }
            }
            WorkTab.Tasks -> WorkTasks(data.tasks,{ blockOf(it.peer.ifEmpty { here.id }).isEmpty() },
                { commands.on(it.peer.ifEmpty { here.id }) },error,
                {select(WorkTab.Review)},
                blocked={ task ->
                    val owner=task.peer.ifEmpty { here.id }
                    if (liveOf(owner)) "" else deskNote(linkOf(owner),nameOf(owner),"")
                },
                queued=queued,openJob={ held=it.turn.id },
                waits={ task ->
                    val owner=task.peer.ifEmpty { here.id }
                    taskWait(linkOf(owner),nameOf(owner))
                },
                on={ if (paired.size>1) nameOf(it) else "" },home=here.id,away=away,move=blankMove,
                submit={ task,op,text,done ->
                    val to=peerOf(task.peer.ifEmpty { here.id })
                    // A new task is an order the phone keeps; everything else needs the computer there.
                    if (to!=null && op=="create") action(to.id,ask=false) {
                        desk.add(OutboxJob(id="",peer=to.id,kind=JobKind.Task,created=0L,text=text.trim(),
                            projectName=tr("New task")))
                        done()
                    } else if (to!=null && liveOf(to.id)) action(to.id) {
                        val key=if(task.id=="new") task.id else task.id.ticket()
                        val body=JSONObject().put("action",op).put("text",text)
                        link.onDesktop(to){json("ryoni/tasks/"+key,body)}
                        done()
                        if (op=="answer") actions.say(sentFromTask(task.state))
                    }
                })
            WorkTab.Issues -> owned {
                // A page already read stays when the computer goes quiet: "discuss" only needs the phone.
                var read by remember(here.id) { mutableStateOf(false) }
                if (hereLive) SideEffect { read=true }
                if (!hereLive && !read) DeskWaiting(trf("GitHub opens when %s is on.",hereName),::reload)
                else key(here.id) {
                    // The computer's own list: this page's menu and requests go by bare project ids.
                    Repositories(link,here,page.index ?: emptyWorkIndex(),
                        if (project.substringBefore('/',"")==here.id) project.substringAfter('/') else "",refresh,
                        discuss={ id,words -> startThread(ownKey(here.id,id),words) },back={select(WorkTab.Threads)})
                }
            }
            WorkTab.Review -> ReviewPane(listed.reviews,attention,{ blockOf(it.peer) },
                (listed.reviews.filter { it.waits }.map { it.peer }+questions.map { it.peer }).distinct().map(::blockOf)
                    .filter { it.isNotEmpty() }.distinct().joinToString("\n"),
                { !commands.on(it.peer) },::change,{ item,reply -> respond(item,reply,item.peer) },
                questions.size,names,on={ nameOf(it.peer) },away=away,move=blankMove) {select(WorkTab.Tasks)}
            WorkTab.Bots -> owned {
                if (!hereLive) DeskWaiting(trf("Bots answer when %s is on.",hereName),::reload)
                else key(here.id) {
                    WorkspaceBots(link,here,actions,refresh,blockOf(here.id).isEmpty()) { select(WorkTab.Review) }
                }
            }
        }
    }
    shownJob(queued,held,editing,last)?.let { job ->
        peerOf(job.peer)?.let { WaitingJobSheet(desk,it,job,memory,drafts,scope,::fail,
            { editing=it; last=if (it) job else null }) { held=null;editing=false;last=null } }
    }
    if (sheet) Computers(desk,link,here,selected,actions,reload=::reload,cleared={ again() },
        dropped={ drafts.remove(it) },chosen=if (shown.size>1) "" else chosen,choose=::choose,dismiss={ sheet=false })
}

// A turn taken back into the composer keeps its place before what was picked since, and a file the person
// already added is not put in twice. Nothing is dropped to fit: the send says there are too many.
internal fun List<Attachment>.returned(after:List<Attachment>):List<Attachment> = (this+after).distinct()

@Composable
private fun WorkspaceBots(link:LinkClient,peer:Peer,actions:Actions,refresh:Int,reviews:Boolean,review:()->Unit) {
    val scope=rememberCoroutineScope()
    var kit by remember { mutableStateOf(KitState(tab=KitTab.Bots)) }
    val controller=remember { KitController(scope,link) {kit=it} }
    val local=remember { object: Actions by actions {
        override fun kit(event:KitEvent) = controller.dispatch(event)
    } }
    val life=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(life) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            controller.update(peer,true,false,true)
            try { awaitCancellation() } finally { controller.update(peer,false,false,true) }
        }
    }
    LaunchedEffect(refresh) { if (refresh>0) controller.dispatch(KitEvent.Refresh) }
    BackHandler(kit.bot!=null) { controller.dispatch(KitEvent.Back) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        val bot=kit.bot
        if (bot==null) Fleet(kit,local) else key(bot.id) {
            var managing by remember { mutableStateOf<Bot?>(null) }
            var pending by remember { mutableStateOf(false) }
            var failure by remember { mutableStateOf<String?>(null) }
            Conversation(kit,bot,local,review) {failure=null;managing=bot}
            managing?.let { target ->
                val stale=target.thread!=bot.thread
                ManageBot(target,reviews,pending || kit.pending,
                    if (stale) tr("This conversation changed. Reopen controls to continue.") else failure,
                    dismiss={managing=null}) { op,text,permission ->
                    if (!stale && !pending && !kit.pending) {
                        pending=true
                        failure=null
                        scope.launch {
                            try {
                                val body=JSONObject().put("thread",target.thread.ticket()).put("action",op)
                                    .put("text",text).put("permission",permission)
                                link.onDesktop(peer) {json("ryoni/bots/"+target.id.ticket(),body)}
                                managing=null
                                controller.dispatch(KitEvent.Refresh)
                            } catch(e:CancellationException) { throw e }
                            catch(e:Exception) {failure=(e as? LinkException)?.message ?: tr("Couldn’t update this bot.")}
                            finally {pending=false}
                        }
                    }
                }
            }
        }
    }
}

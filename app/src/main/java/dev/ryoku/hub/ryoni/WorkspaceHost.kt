package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import androidx.activity.compose.BackHandler
import android.content.ClipboardManager
import android.content.ClipData
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ryoku.hub.kit.KitController
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
internal fun WorkspaceHost(link:LinkClient,peer:Peer,desktop:Desktop,actions:Actions,memory:ConversationMemory,
                           showReviews:Boolean,consumed:()->Unit) {
    val scope = rememberCoroutineScope()
    val life = LocalLifecycleOwner.current.lifecycle
    val list = rememberLazyListState()
    val context=LocalContext.current
    val threadState=rememberSaveableStateHolder()
    val drafts=memory.drafts
    var drawer by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    var creation by remember { mutableStateOf<Pair<String,String>?>(null) }
    var engines by remember { mutableStateOf<List<EngineChoice>?>(null) }
    var picker by remember { mutableStateOf<Job?>(null) }
    var models by remember { mutableStateOf<List<ModelOption>?>(null) }
    var project by memory.project
    var tab by memory.tab
    var refreshing by remember { mutableStateOf(false) }
    var index by remember { mutableStateOf<WorkIndex?>(null) }
    var threadId by memory.threadId
    val thread=index?.threads?.firstOrNull { it.id==threadId }
    var chat by remember { mutableStateOf<Transcript?>(null) }
    var reviews by remember { mutableStateOf(emptyList<Review>()) }
    var dialogs by remember { mutableStateOf(emptyList<Review>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var command by remember { mutableStateOf<Job?>(null) }
    var poll by remember { mutableStateOf<Job?>(null) }

    fun change(item:ThreadItem?) {
        if (item!=null && threadId==item.id) {drawer=false;return}
        drawer=false
        browsing=false
        creation=null
        picker?.cancel()
        models=null
        poll?.cancel()
        command?.cancel()
        pending=false
        refreshing=false
        dialogs=emptyList()
        threadId=item?.id
        chat=null
        error=null
    }
    fun select(next:WorkTab) {
        if (next==tab && thread==null) {threadId=null;refresh++;return}
        change(null)
        tab=next
    }
    fun again() { error=null; refresh++ }
    fun reload() {
        if (pending || refreshing) return
        refreshing=true
        again()
    }
    fun fail(e:Exception) {
        refreshing=false
        error = (e as? LinkException)?.message ?: tr("Couldn’t reach Ryoni. Check your connection.")
        if (e is LinkException && e.code in listOf(401,403)) {
            browsing=false
            creation=null
            chat=null
            index=null
            reviews=emptyList()
            dialogs=emptyList()
            memory.clear()
            actions.refresh()
        }
    }

    fun action(work:suspend ()->Unit) {
        if (pending) return
        poll?.cancel()
        pending=true
        error=null
        command=scope.launch {
            try {
                work()
                again()
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { ensureActive(); fail(e) }
            finally { if (isActive) pending=false }
        }
    }

    fun respond(item:Review,reply:Reply) {
        if (!desktop.reviews || error!=null) return
        action {
            link.onDesktop(peer) { json("ryoni/review/"+item.id.ticket(),item.payload(reply)) }
            if (item.thread.isEmpty()) reviews=reviews-item else dialogs=dialogs-item
        }
    }

    fun startThread(id:String,draft:String) {
        if (pending) return
        drawer=false
        error=null
        creation=id to draft
    }
    fun createThread(id:String,draft:String,model:String) = action {
        val target=if (id=="local") id else id.ticket()
        val body=JSONObject().apply { if (model.isNotEmpty()) put("model",model.ticket()) }
        val created=link.onDesktop(peer) { json("ryoni/projects/"+target,body).getJSONObject("thread").threadEntry() }
        creation=null
        browsing=false
        picker?.cancel()
        drawer=false
        dialogs=emptyList()
        models=null
        chat=null
        tab=WorkTab.Threads
        if (draft.isNotEmpty()) drafts[created.id]=draft
        index=index?.withThread(created)
        project=created.project
        threadId=created.id
    }
    fun create(id:String) = startThread(id,"")

    LaunchedEffect(showReviews) {
        if (showReviews) { select(WorkTab.Review);consumed() }
    }
    LaunchedEffect(thread?.id,tab,refresh,life) {
        poll=currentCoroutineContext().job
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try {
                    if (thread==null) {
                        val data=link.onDesktop(peer) { json("ryoni") }
                        ensureActive()
                        val updated=data.workspace()
                        reviews=data.reviews()
                        index=updated
                        if (threadId!=null && updated.threads.none { it.id==threadId }) threadId=null
                        if (updated.projects.none { it.id==project }) project=""
                    } else {
                        val data=link.onDesktop(peer) { json("ryoni/threads/"+thread.id.ticket()) }
                        ensureActive()
                        val latest=data.transcript(thread.id)
                        dialogs=data.reviews(thread.id)
                        chat=chat?.let { latest.merge(it) } ?: latest
                        index=index?.withThread(data.getJSONObject("thread").threadEntry())
                    }
                    error=null
                    refreshing=false
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) { ensureActive(); fail(e); return@repeatOnLifecycle }
                delay(if (thread!=null && chat?.busy==true) 1150L else if (thread!=null) 3100L else 6000L)
            }
        }
    }
    BackHandler { if (drawer) drawer=false else if (thread!=null) change(null) else if(tab!=WorkTab.Threads) select(WorkTab.Threads) else actions.back() }

    creation?.let { (target,draft) ->
        LaunchedEffect(peer.id,target) {
            try {
                engines=link.onDesktop(peer) {
                    json("ryoni/engines").rows("options") { EngineChoice(it.getString("id").ticket(),
                        it.getString("engine"),it.getString("model"),it.optBoolean("default")) }
                }
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {engines=emptyList()}
        }
        NewThreadSheet(index?.projects.orEmpty(),target,draft,engines,pending,error,
            dismiss={creation=null;again()},create={id,model->createThread(id,draft,model)})
    }
    if (thread!=null) {
        val path="ryoni/threads/"+thread.id.ticket()
        val draft=drafts[thread.id].orEmpty()
        val files=memory.media[thread.id].orEmpty()
        fun edit(value:String) {
            if (value.length>24000) {error=tr("Messages can have up to 24,000 characters.");return}
            if (value.isEmpty()) drafts.remove(thread.id) else drafts[thread.id]=value
        }
        val folder=index?.projects?.firstOrNull {it.id==thread.project && !it.local}
        if (browsing && folder!=null && desktop.files) {
            ProjectPane(link,peer,folder,mention={ path ->
                val mention=if (path.any {it.isWhitespace()}) "@\""+path+"\"" else "@"+path
                edit(listOf(draft.trimEnd(),mention).filter {it.isNotEmpty()}.joinToString(" ")+" ")
                browsing=false
            },close={browsing=false})
            return
        }
        val media=rememberMedia(thread.id,files,{ chosen ->
            if (chosen.isEmpty()) memory.media.remove(thread.id) else memory.media[thread.id]=chosen
        },{insert->edit(listOf(draft.trimEnd(),insert).filter {it.isNotEmpty()}.joinToString(" "))},{error=it})
        fun submit(request:ThreadAction) {
            val sending=request.name in listOf("send","steer","queue")
            if (sending && files.withAttachments(request.text.trim()).length>24000) {
                error=tr("Use a shorter prompt or remove a file. The limit is 24,000 characters.")
                return
            }
            if (sending && (media.loading || chat?.hasDraft==true)) return
            action {
                link.onDesktop(peer) { json(path,request.body(if (sending) files else emptyList())) }
                if (sending) {
                    memory.position(thread.id).requestScrollToItem(0)
                    drafts.remove(thread.id)
                    memory.media.remove(thread.id)
                }
                if (request.name=="editQueue") edit(request.text)
                if (request.name in listOf("snooze","settle","reopen","wake")) {
                    threadId=null
                    chat=null
                    dialogs=emptyList()
                }
            }
        }
        fun chooseModel() {
            picker?.cancel()
            models=null
            picker=scope.launch {
                try {
                    val rows=link.onDesktop(peer) { json(path+"/models").models() }
                    ensureActive()
                    models=rows
                } catch(e:CancellationException) {throw e}
                catch(e:Exception) {ensureActive();models=emptyList();fail(e)}
            }
        }
        val editor=ThreadEditor(draft,::edit,PromptMedia(files.size,media.photo,media.file,media.dictate),
            pending || media.loading,::submit,models,::chooseModel,copy={ text ->
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Ryoni",text))
            },share={ text ->
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type="text/plain"
                    putExtra(Intent.EXTRA_TEXT,text)
                },null))
            })
        key(thread.id) {
            ThreadPage(thread,index?.projects?.firstOrNull { it.id==thread.project }?.name ?: "Ryoni",chat,
                editor,memory.position(thread.id),back={change(null)},sidebar={drawer=true},older={action {
                    val shown=chat ?: return@action
                    val first=shown.turns.firstOrNull()?.id ?: return@action
                    val earlier=link.onDesktop(peer) {json(path+"?before="+first.ticket()).transcript(thread.id)}
                    chat=shown.copy(turns=(earlier.turns+shown.turns).distinctBy { it.id },more=earlier.more)
                }},retry=::again,error=error,requests=dialogs,granted=desktop.reviews,reply=::respond,
                browse=if(folder==null) null else ({
                    if (desktop.files) browsing=true
                    else error=tr("Allow file sharing in Super + K → Phone to browse projects.")
                })) {
                    AttachmentStrip(files) { item ->
                        if (!pending) {
                            val remaining=files-item
                            if (remaining.isEmpty()) memory.media.remove(thread.id) else memory.media[thread.id]=remaining
                        }
                    }
                }
        }
        if (drawer) index?.let { all ->
            ThreadSwitcher(all,thread,drafts.keys+memory.media.keys,::change,::create,{drawer=false})
        }
        return
    }
    val data=index
    val attention=data?.threads.orEmpty().filter { it.state=="attention" }
    val questions=data?.tasks.orEmpty().count {it.state=="ask"}
    val waiting=reviews.size+attention.size+questions
    Workspace(desktop.name,tab,::select,actions::open,waiting,data!=null,
        pending || (refreshing && tab!=WorkTab.Threads),error,::reload) { selected ->
        if (data!=null && selected==tab) when(selected) {
            WorkTab.Threads -> threadState.SaveableStateProvider("threads") {
                ThreadList(data,list,project,{ project=it; scope.launch { list.scrollToItem(0) } },
                    ::change,::create,pending,refreshing,::reload,drafts.keys+memory.media.keys) { target,op -> action {
                        link.onDesktop(peer) { json("ryoni/threads/"+target.id.ticket(),ThreadAction(op).body()) }
                    } }
            }
            WorkTab.Dashboard -> DashboardPane(link,peer,refresh,data,waiting,::select)
            WorkTab.Tasks -> WorkTasks(data.tasks,desktop.reviews,pending,error,{select(WorkTab.Review)}) { id,op,text,done ->
                action {
                    val key=if(id=="new") id else id.ticket()
                    val body=JSONObject().put("action",op).put("text",text)
                    link.onDesktop(peer){json("ryoni/tasks/"+key,body)}
                    done()
                }
            }
            WorkTab.Issues -> Repositories(link,peer,data,project,refresh,
                discuss=::startThread,back={select(WorkTab.Threads)})
            WorkTab.Review -> ReviewPane(reviews,attention,desktop.reviews,!pending && error==null,::change,::respond,
                questions) {select(WorkTab.Tasks)}
            WorkTab.Bots -> WorkspaceBots(link,peer,actions,refresh,desktop.reviews) { select(WorkTab.Review) }
        }
    }
}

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

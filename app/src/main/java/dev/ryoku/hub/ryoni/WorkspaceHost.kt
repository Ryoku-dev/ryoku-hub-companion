package dev.ryoku.hub.ryoni

import androidx.activity.compose.BackHandler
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
internal fun WorkspaceHost(link:LinkClient,peer:Peer,desktop:Desktop,actions:Actions) {
    val scope = rememberCoroutineScope()
    val life = LocalLifecycleOwner.current.lifecycle
    val list = rememberLazyListState()
    val drafts = remember { mutableStateMapOf<String,String>() }
    var project by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(WorkTab.Threads) }
    var index by remember { mutableStateOf<WorkIndex?>(null) }
    var current by remember { mutableStateOf<ThreadItem?>(null) }
    var chat by remember { mutableStateOf<Transcript?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var command by remember { mutableStateOf<Job?>(null) }
    var poll by remember { mutableStateOf<Job?>(null) }

    fun change(item:ThreadItem?) {
        poll?.cancel()
        command?.cancel()
        pending=false
        current=item
        chat=null
        error=null
    }
    fun select(next:WorkTab) {
        change(null)
        tab=next
    }
    fun again() { error=null; refresh++ }
    fun fail(e:Exception) {
        error = (e as? LinkException)?.message ?: "Couldn’t reach Ryoni. Check your connection."
        if (e is LinkException && e.code in listOf(401,403)) {
            chat=null
            index=null
            drafts.clear()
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

    val thread = current
    LaunchedEffect(thread?.id,tab,refresh,life) {
        poll=currentCoroutineContext().job
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try {
                    if (thread==null) {
                        val data=link.onDesktop(peer) { json("ryoni") }
                        ensureActive()
                        val updated=data.workspace()
                        index=updated
                        if (updated.projects.none { it.id==project }) project=""
                    } else {
                        val data=link.onDesktop(peer) { json("ryoni/threads/"+thread.id.ticket()) }
                        ensureActive()
                        val latest=data.transcript(thread.id)
                        chat=chat?.let { latest.merge(it) } ?: latest
                        current=data.getJSONObject("thread").threadEntry()
                    }
                    error=null
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) { ensureActive(); fail(e); return@repeatOnLifecycle }
                delay(if (thread!=null && chat?.busy==true) 1150L else if (thread!=null) 3100L else 6000L)
            }
        }
    }
    BackHandler { if (thread!=null) change(null) else if(tab!=WorkTab.Threads) select(WorkTab.Threads) else actions.back() }

    if (thread!=null) {
        val path="ryoni/threads/"+thread.id.ticket()
        val draft=drafts[thread.id].orEmpty()
        ThreadPage(thread,index?.projects?.firstOrNull { it.id==thread.project }?.name ?: "Ryoni",chat,
            draft,{ if (it.length<=24000) drafts[thread.id]=it },
            send={ action {
                val op=if (chat?.busy==true) "queue" else "send"
                link.onDesktop(peer) { json(path,JSONObject().put("action",op).put("text",draft.trim())) }
                drafts.remove(thread.id)
            } },pending=pending,stop={action { link.onDesktop(peer) {json(path,JSONObject().put("action","stop"))} }},
            back={change(null)}, older={action {
                val shown=chat ?: return@action
                val first=shown.turns.firstOrNull()?.id ?: return@action
                val earlier=link.onDesktop(peer) {json(path+"?before="+first.ticket()).transcript(thread.id)}
                chat=shown.copy(turns=(earlier.turns+shown.turns).distinctBy { it.id },more=earlier.more)
            }},retry=::again,error=error)
        return
    }
    val data=index
    Workspace(desktop.name,tab,::select,actions::back,pending || (data==null && error==null),error,::again) { selected ->
        if (data!=null && selected==tab) when(selected) {
            WorkTab.Threads -> ThreadList(data,list,project,{ project=it; scope.launch { list.scrollToItem(0) } },
                ::change,new={ id -> action {
                    val target=if (id=="local") id else id.ticket()
                    current=link.onDesktop(peer) { json("ryoni/projects/"+target,JSONObject()).getJSONObject("thread").threadEntry() }
                } },pending=pending)
            WorkTab.Tasks -> WorkTasks(data.tasks)
            WorkTab.Bots -> WorkspaceBots(link,peer,actions)
        }
    }
}

@Composable
private fun WorkspaceBots(link:LinkClient,peer:Peer,actions:Actions) {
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
    BackHandler(kit.bot!=null) { controller.dispatch(KitEvent.Back) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        val bot=kit.bot
        if (bot!=null) Conversation(kit,bot,local) else Fleet(kit,local)
    }
}

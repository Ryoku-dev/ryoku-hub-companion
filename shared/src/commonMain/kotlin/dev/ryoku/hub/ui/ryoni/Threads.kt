package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun ProjectMenu(projects:List<Project>, selected:String, choose:(String)->Unit) {
    var visible by remember { mutableStateOf(false) }
    TextButton({ visible=true },shape = form.action) {
        Icon(icons.FolderOpen,null,Modifier.size(19.dp))
        Text(projects.find { it.key==selected }?.name ?: tr("All projects"),
            Modifier.padding(horizontal = 6.dp).weight(1f,fill = false),maxLines = 1,overflow = TextOverflow.Ellipsis)
        Icon(icons.ExpandMore,null,Modifier.size(18.dp))
    }
    if (visible) ProjectPicker(tr("Projects"),projects,selected,{ visible=false },choose)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectPicker(title:String, projects:List<Project>, selected:String?, close:()->Unit, choose:(String)->Unit) {
    var query by remember { mutableStateOf("") }
    val matches = projects.filter { it.name.contains(query.trim(),true) }
    ModalBottomSheet(close,shape=form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.padding(horizontal=18.dp).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(title,style=type.titleLarge)
            if (projects.size>7) OutlinedTextField(query,{ query=it },Modifier.fillMaxWidth(),singleLine = true,
                shape = form.panel,leadingIcon = { Icon(icons.Search,null) },placeholder = { Text(tr("Find a project")) })
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                if (matches.isEmpty()) item { Text(tr("No matching projects"),Modifier.padding(vertical = 16.dp)) }
                items(matches,key = {it.key}) { entry ->
                    Row(Modifier.fillMaxWidth().clip(form.panel).clickable(role = Role.Button) { close(); choose(entry.key) }
                        .heightIn(min = 52.dp).padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(if (entry.local) icons.Forum else icons.FolderOpen,null,Modifier.size(20.dp))
                        Text(entry.name,Modifier.weight(1f),style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        if (entry.key==selected) Icon(icons.Check,tr("Selected"),tint = colors.primary)
                    }
                }
            }
        }
    }
}

internal enum class ThreadFilter {
    Recent, Attention, Working, Drafts, History;
    val label get() = when (this) {
        Recent -> tr("Recent")
        Attention -> tr("Needs you")
        Working -> tr("Working")
        Drafts -> tr("Drafts")
        History -> tr("History")
    }
}

internal fun WorkIndex.threadGroups(project:String,query:String,filter:ThreadFilter,drafts:Set<String>):Map<Project,List<ThreadItem>> {
    val names = projects.associateBy { it.key }
    val text = query.trim()
    return threads.filter { entry ->
        val archived = entry.state=="snoozed" || entry.state=="settled"
        (project.isEmpty() || entry.projectKey==project) &&
            (text.isEmpty() || entry.title.contains(text,true) || names[entry.projectKey]?.name?.contains(text,true)==true) &&
            when (filter) {
                ThreadFilter.Recent -> !archived || text.isNotEmpty()
                ThreadFilter.History -> archived
                ThreadFilter.Working -> entry.state=="working"
                ThreadFilter.Attention -> entry.state=="attention"
                ThreadFilter.Drafts -> entry.key in drafts
            }
    }.sortedBy {
        when {
            it.state=="attention" -> 0
            it.state=="working" -> 1
            it.key in drafts -> 2
            else -> 3
        }
    }.groupBy { names[it.projectKey] ?: Project(it.project,tr("Project"),false,it.peer) }
}

internal fun List<ThreadItem>.previewLimit(position:Int,drafts:Set<String>):Int {
    val priority=takeWhile { it.state=="attention" || it.state=="working" || it.key in drafts }.size
    return if (position<3 || priority>0) maxOf(4,priority) else 0
}

// The number the Drafts chip shows. It runs through the same filter the chip opens, so the number and
// the rows under it cannot drift apart on one computer, on two, or with a project chosen. begun counts
// the new threads the phone holds words for, which ride above the rows as their own lines.
internal fun WorkIndex.draftCount(project:String,drafts:Set<String>,begun:Int):Int =
    threadGroups(project,"",ThreadFilter.Drafts,drafts).values.sumOf { it.size }+begun

internal fun ThreadItem.organizeActions() = when (state) {
    "attention" -> emptyList()
    "working" -> listOf("snooze")
    "snoozed" -> listOf("wake","settle")
    "settled" -> listOf("reopen")
    else -> listOf("settle","snooze")
}

// How a thread stands, in a word on its row. done is one that finished since this phone last opened it.
internal fun ThreadItem.standing(done:Boolean):String = when {
    state=="attention" -> tr("Needs you")
    state=="working" -> tr("Working")
    state=="snoozed" -> tr("Snoozed")
    state=="settled" -> tr("Settled")
    failed -> tr("Failed")
    stopped -> tr("Stopped")
    done -> tr("Done")
    else -> ""
}

// A new thread somebody began to write and has not started: its computer, its first words, and where it
// goes when there are several.
data class BegunThread(val peer:String,val title:String,val where:String="")

// What a thread's row says about the words the phone still owes it, and whether one of them came back
// unsent. Only the refusal is the primary colour: a send that waits is the phone's own errand.
internal fun waitingLine(rows:List<PendingTurn>):Pair<String,Boolean> = when {
    rows.isEmpty() -> "" to false
    rows.any { it.state==PendingState.Failed } -> tr("Message not sent") to true
    rows.size==1 -> tr("1 message waiting") to false
    else -> trf("%d messages waiting",rows.size) to false
}

@OptIn(ExperimentalComposeUiApi::class,ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
fun ThreadList(index:WorkIndex, list:LazyListState, project:String, select:(String)->Unit, open:(ThreadItem)->Unit,
               new:(String)->Unit, pending:(ThreadItem)->Boolean, refreshing:Boolean, refresh:()->Unit, drafts:Set<String> = emptySet(),
               waiting:Map<String,List<PendingTurn>> = emptyMap(),
               organize:(ThreadItem,ThreadAction)->Unit = {_,_->}, moves:(ThreadItem)->ThreadMoves={ ThreadMoves() },
               unsent:Boolean=false,
               begun:List<BegunThread> = emptyList(), openBegun:(String)->Unit = {},
               blank:ThreadsBlank?=null, blankMove:(ComputerMove)->Unit = {},
               queued:List<WaitingJob> = emptyList(), openJob:(WaitingJob)->Unit = {},
               bin:(()->Unit)?=null,
               // With several computers on the page: which one a row is on, the way to choose among them,
               // and why one row's move cannot be made now.
               computers:Map<String,String> = emptyMap(), lead:@Composable ()->Unit = {},
               off:(ThreadItem,String)->String = {_,_->""},
               done:Set<String> = emptySet(),
               below:@Composable BoxScope.()->Unit = {}) {
    val pick = threadMovePicker(moves,organize)
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(ThreadFilter.Recent) }
    var closed by rememberSaveable(project,query,filter) { mutableStateOf(emptyList<String>()) }
    var opened by rememberSaveable(project,query,filter) { mutableStateOf(emptyList<String>()) }
    var more by rememberSaveable(project,query,filter) { mutableStateOf(emptyList<String>()) }
    val selected = index.projects.find { it.key==project }
    val history = filter==ThreadFilter.History
    val overview = project.isEmpty() && query.isBlank() && (history || filter==ThreadFilter.Recent)
    // A thread the phone still owes words stays in view like a draft, but only typed words are one.
    val holding = drafts+waiting.keys
    val groups = remember(index.threads,index.projects,project,query,filter,holding,drafts) {
        index.threadGroups(project,query,filter,if (filter==ThreadFilter.Drafts) drafts else holding)
    }
    val counts = remember(index.threads,project,drafts,begun) {
        val rows = index.threads.filter { project.isEmpty() || it.projectKey==project }
        listOf(ThreadFilter.Attention to rows.count { it.state=="attention" },
            ThreadFilter.Working to rows.count { it.state=="working" },
            ThreadFilter.Drafts to index.draftCount(project,drafts,begun.size))
    }
    fun switch(next:ThreadFilter) {
        filter = if (next==filter) ThreadFilter.Recent else next
        list.requestScrollToItem(0)
    }
    fun closeSearch() {
        searching=false
        query=""
        list.requestScrollToItem(0)
    }
    // Back to the recent list, so what is started from here is in view when the person returns.
    fun start(id:String) {
        if (filter!=ThreadFilter.Recent) switch(ThreadFilter.Recent)
        new(id)
    }
    fun compose() = start(selected?.key.orEmpty())
    BackHandler(searching || filter!=ThreadFilter.Recent) {
        if (searching) closeSearch() else switch(ThreadFilter.Recent)
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        if (searching) {
            val focus = remember { FocusRequester() }
            val keyboard = LocalFocusManager.current
            OutlinedTextField(query,{ query=it; list.requestScrollToItem(0) },
                Modifier.fillMaxWidth().focusRequester(focus),singleLine=true,shape=form.action,
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                keyboardActions=KeyboardActions(onSearch={ keyboard.clearFocus() }),
                leadingIcon={ Icon(icons.Search,null) },placeholder={ Text(tr("Threads or projects")) },
                trailingIcon={ IconButton(::closeSearch) { Icon(icons.Close,tr("Close search")) } })
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(if (history) tr("History") else tr("Threads"),Modifier.weight(1f).semantics { heading() },
                style=type.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
            IconButton({switch(ThreadFilter.History)}) {
                if (history) Icon(icons.Forum,tr("Recent threads"),tint=colors.primary)
                else Icon(icons.History,tr("Thread history"))
            }
            IconButton({ searching=true }) { Icon(icons.Search,tr("Search threads")) }
            BadgedBox({ if (unsent) Badge(containerColor=colors.onSurface) }) {
                FilledIconButton(::compose,shape=form.action) {
                    Icon(icons.Add,if (unsent) tr("New thread, draft saved") else tr("New thread"))
                }
            }
        }
        // Wraps instead of scrolling: "Needs you" stood past the edge behind the computer and project menus.
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),
            itemVerticalAlignment=Alignment.CenterVertically) {
            lead()
            Box(Modifier.widthIn(max=280.dp)) {
                ProjectMenu(listOf(Project("",tr("All projects"),false))+index.projects,project,select)
            }
            if (!history) for ((kind,n) in counts) if (n>0 || filter==kind) FilterChip(filter==kind,{ switch(kind) },
                shape=form.action,label={ Text("${kind.label}  $n",style=type.labelMedium) },
                leadingIcon=if (filter==kind) ({ Icon(icons.Check,null,Modifier.size(16.dp)) }) else null)
        }
        val owed=if (filter==ThreadFilter.Recent) queued.shown(project,query) else emptyList()
        val written=if (filter==ThreadFilter.Recent || filter==ThreadFilter.Drafts) begun.filter {
            query.isBlank() || it.title.contains(query.trim(),true)
        } else emptyList()
        // Rows keep their place by key, so a group that moves to the top would arrive above the screen.
        // A list that stood at its top stays there.
        val head=if (written.isNotEmpty()) "begun" else if (owed.isNotEmpty()) "waiting" else groups.keys.firstOrNull()?.let { ownKey(it.peer,it.id) }.orEmpty()
        var was by rememberSaveable { mutableStateOf(head) }
        if (head!=was) {
            Snapshot.withoutReadObservation {
                if (list.firstVisibleItemIndex==0 && list.firstVisibleItemScrollOffset==0) list.requestScrollToItem(0)
            }
            was=head
        }
        PullToRefreshBox(refreshing,refresh,Modifier.fillMaxSize()) {
            if (groups.isEmpty() && owed.isEmpty() && written.isEmpty()) {
                when {
                    query.isNotBlank() -> RyoniIntro(tr("No matching threads")) {
                        TextButton(::closeSearch,shape=form.action) { Text(tr("Clear search")) }
                    }
                    history -> RyoniIntro(tr("No history"),tr("Settled and snoozed threads will appear here.")) {
                        if (bin!=null) TextButton(bin,shape=form.action) { Text(tr("Deleted threads")) }
                    }
                    filter!=ThreadFilter.Recent -> RyoniIntro(when (filter) {
                        ThreadFilter.Drafts -> tr("No drafts on this phone")
                        ThreadFilter.Attention -> tr("You’re caught up")
                        else -> tr("No threads running")
                    }) { TextButton({ switch(ThreadFilter.Recent) },shape=form.action) { Text(tr("All threads")) } }
                    blank!=null -> RyoniIntro(blank.title,blank.detail) {
                        Action(blank.move.label(),blank.move.icon) { blankMove(blank.move) }
                        if (blank.write) Action(tr("New thread"),icons.Edit,filled=false,onClick=::compose)
                    }
                    else -> RyoniIntro(tr("What are we working on?")) {
                        Action(tr("New thread"),icons.Edit,onClick=::compose)
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(bottom=20.dp)) {
                    begunRows(written,openBegun)
                    waitingGroup(owed,openJob)
                    groups.entries.forEachIndexed { position, (group,threads) ->
                        val id = group.key
                        val preview=if (overview) threads.previewLimit(position,holding) else threads.size
                        val expanded=id in opened || (preview>0 && id !in closed)
                        val limit=if (overview && id !in more) maxOf(4,preview) else threads.size
                        item(key = "group/$id",contentType = "group") {
                            if (position>0 || owed.isNotEmpty() || written.isNotEmpty()) Spacer(Modifier.height(10.dp))
                            ProjectHeader(group,threads.size,expanded,
                                toggle={
                                    closed=if (expanded) closed+id else closed-id
                                    opened=if (expanded) opened-id else opened+id
                                },add={ start(id) })
                        }
                        if (expanded) {
                            val visible=threads.take(limit)
                            itemsIndexed(visible,key={ _,row -> row.key },contentType={ _,_ -> "thread" }) { i,entry ->
                                ThreadRow(entry,entry.key in done,entry.key in drafts,waiting[entry.key].orEmpty(),computers[entry.peer].orEmpty(),
                                    pending(entry),open,moves(entry).version,{ off(entry,it) },pick,i==0,i==visible.lastIndex,Modifier.animateItem())
                            }
                            if (overview && maxOf(4,preview)<threads.size) item(key = "more/$id") {
                                TextButton({more=if (id in more) more-id else more+id},shape = form.action,
                                    modifier = Modifier.padding(start = 24.dp)) {
                                    Text(if (id in more) tr("Show fewer") else trf("Show %d more",threads.size-limit),style = type.labelMedium)
                                }
                            }
                        }
                    }
                    // The bin closes the history, under everything that is only put away.
                    if (history && bin!=null && query.isBlank()) item(key = "bin",contentType = "bin") {
                        Row(Modifier.fillMaxWidth().padding(top=10.dp).clip(form.panel).clickable(role=Role.Button,onClick=bin)
                            .heightIn(min=56.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Icon(icons.Delete,null,Modifier.size(20.dp),tint=colors.onSurfaceVariant)
                            Text(tr("Deleted threads"),Modifier.weight(1f),style=type.titleMedium)
                            Icon(icons.ChevronRight,null,Modifier.size(20.dp),tint=colors.onSurfaceVariant)
                        }
                    }
                }
            }
            below()
        }
    }
}

@Composable
private fun ProjectHeader(project:Project,count:Int,expanded:Boolean,toggle:()->Unit,add:()->Unit) {
    val turn by animateFloatAsState(if (expanded) 90f else 0f,tween(form.press,easing = form.curve))
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(form.panel).clickable(role = Role.Button,
            onClickLabel = if (expanded) tr("Collapse project") else tr("Expand project"),onClick = toggle)
            .semantics { heading(); stateDescription=if (expanded) tr("Expanded") else tr("Collapsed") }
            .heightIn(min = 48.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(icons.ChevronRight,null,Modifier.size(20.dp).rotate(turn),tint = colors.onSurfaceVariant)
            Icon(if (project.local) icons.Forum else icons.Folder,null,Modifier.size(18.dp),tint = colors.primary)
            Text(project.name,Modifier.weight(1f,fill = false),style = type.titleMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
            Text(count.toString(),style = type.labelMedium,color = colors.onSurfaceVariant)
        }
        IconButton(add) { Icon(icons.Add,trf("New thread in %s",project.name),Modifier.size(20.dp)) }
    }
}

@Composable
private fun ThreadRow(entry:ThreadItem,done:Boolean,draft:Boolean,waiting:List<PendingTurn>,computer:String,pending:Boolean,
                      open:(ThreadItem)->Unit,version:Int,off:(String)->String,pick:(ThreadItem,String)->Unit,
                      first:Boolean,last:Boolean,modifier:Modifier) {
    var menu by remember(entry.state) { mutableStateOf(false) }
    val status = entry.standing(done)
    val failed = status==tr("Failed")
    val (owed,refused) = waitingLine(waiting)
    val highlighted = entry.state=="attention" || entry.state=="working" || draft || refused || failed
    val material=form.style==Design.Material
    val lithic=form.style==Design.Lithic
    val shape=if (material) {
        val outer=MaterialTheme.shapes.large
        val inner=MaterialTheme.shapes.extraSmall
        val top=if (first) outer.topStart else inner.topStart
        val bottom=if (last) outer.bottomStart else inner.bottomStart
        outer.copy(topStart=top,topEnd=top,bottomStart=bottom,bottomEnd=bottom)
    } else form.panel
    val fill=when {
        entry.state=="attention" -> colors.primaryContainer
        lithic -> colors.surface
        material -> colors.surfaceContainer
        else -> colors.surface
    }
    Row(modifier.fillMaxWidth().padding(bottom=if (material) 2.dp else 4.dp).clip(shape)
        .background(fill).then(if (form.style==Design.Fluent) Modifier.border(1.dp,colors.outlineVariant,shape) else Modifier)
        .combinedClickable(role = Role.Button,
        onLongClickLabel = tr("Thread actions"),onLongClick = if (pending) null else ({ menu=true }),
        onClick = { open(entry) }).heightIn(min=if (material) 72.dp else 64.dp).padding(start=16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp),contentAlignment = Alignment.Center) {
            when {
                entry.state=="working" -> CircularProgressIndicator(Modifier.size(20.dp),strokeWidth = 2.dp)
                entry.state=="attention" -> Icon(icons.PendingActions,null,tint = colors.primary)
                refused -> Icon(icons.ErrorOutline,null,tint = colors.primary)
                draft -> Icon(icons.Edit,null,tint = colors.primary)
                waiting.isNotEmpty() -> Icon(icons.Schedule,null,tint = colors.onSurfaceVariant)
                failed -> Icon(icons.ErrorOutline,null,tint = colors.primary)
                status==tr("Done") -> Icon(icons.CheckCircleOutline,null,tint = colors.onSurface)
                entry.state=="snoozed" -> Icon(icons.Snooze,null,tint = colors.onSurfaceVariant)
                entry.state=="settled" -> Icon(icons.DoneAll,null,tint = colors.onSurfaceVariant)
                else -> Icon(icons.ChatBubbleOutline,null,Modifier.size(20.dp),tint = colors.outline)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal=12.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(entry.title,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
            val note = listOf(if (draft) tr("Draft") else "",owed,status,computer,entry.model)
                .filter { it.isNotBlank() }.joinToString(" · ")
            if (note.isNotEmpty()) Text(note,style = type.bodyMedium,maxLines = 1,overflow = TextOverflow.Ellipsis,
                color = if (highlighted) colors.primary else colors.onSurfaceVariant)
        }
        Text(entry.age,style = type.labelMedium,color = colors.onSurfaceVariant)
        Box {
            IconButton({ menu=true },enabled = !pending) {
                Icon(icons.MoreHoriz,trf("Actions for %s",entry.title),Modifier.size(19.dp),tint = colors.onSurfaceVariant)
            }
            DropdownMenu(menu,{menu=false},shape = form.panel) {
                ThreadMoveItems(entry,version,{ !pending },off,{ menu=false }) { menu=false; pick(entry,it) }
            }
        }
    }
}

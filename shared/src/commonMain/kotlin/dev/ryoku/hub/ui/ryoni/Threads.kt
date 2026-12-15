package dev.ryoku.hub.ui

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
        Text(projects.find { it.id==selected }?.name ?: "All projects",
            Modifier.padding(horizontal = 6.dp).weight(1f,fill = false),maxLines = 1,overflow = TextOverflow.Ellipsis)
        Icon(icons.ExpandMore,null,Modifier.size(18.dp))
    }
    if (visible) ProjectPicker("Projects",projects,selected,{ visible=false },choose)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectPicker(title:String, projects:List<Project>, selected:String?, close:()->Unit, choose:(String)->Unit) {
    var query by remember { mutableStateOf("") }
    val matches = projects.filter { it.name.contains(query.trim(),true) }
    ModalBottomSheet(close,shape=form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.padding(horizontal=18.dp).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(title,style=type.titleLarge)
            if (projects.size>7) OutlinedTextField(query,{ query=it },Modifier.fillMaxWidth(),singleLine = true,
                shape = form.panel,leadingIcon = { Icon(icons.Search,null) },placeholder = { Text("Find a project") })
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                if (matches.isEmpty()) item { Text("No matching projects",Modifier.padding(vertical = 16.dp)) }
                items(matches,key = {it.id}) { entry ->
                    Row(Modifier.fillMaxWidth().clip(form.panel).clickable(role = Role.Button) { close(); choose(entry.id) }
                        .heightIn(min = 52.dp).padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(if (entry.local) icons.Forum else icons.FolderOpen,null,Modifier.size(20.dp))
                        Text(entry.name,Modifier.weight(1f),style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        if (entry.id==selected) Icon(icons.Check,"Selected",tint = colors.primary)
                    }
                }
            }
        }
    }
}

internal enum class ThreadFilter(val label:String) {
    Recent("Recent"), Attention("Needs you"), Working("Working"), Drafts("Drafts"), History("History")
}

internal fun WorkIndex.threadGroups(project:String,query:String,filter:ThreadFilter,drafts:Set<String>):Map<Project,List<ThreadItem>> {
    val names = projects.associateBy { it.id }
    val text = query.trim()
    return threads.filter { entry ->
        val archived = entry.state=="snoozed" || entry.state=="settled"
        (project.isEmpty() || entry.project==project) &&
            (text.isEmpty() || entry.title.contains(text,true) || names[entry.project]?.name?.contains(text,true)==true) &&
            when (filter) {
                ThreadFilter.Recent -> !archived || text.isNotEmpty()
                ThreadFilter.History -> archived
                ThreadFilter.Working -> entry.state=="working"
                ThreadFilter.Attention -> entry.state=="attention"
                ThreadFilter.Drafts -> entry.id in drafts
            }
    }.sortedBy {
        when {
            it.state=="attention" -> 0
            it.state=="working" -> 1
            it.id in drafts -> 2
            else -> 3
        }
    }.groupBy { names[it.project] ?: Project(it.project,"Project",false) }
}

internal fun List<ThreadItem>.previewLimit(position:Int,drafts:Set<String>):Int {
    val priority=takeWhile { it.state=="attention" || it.state=="working" || it.id in drafts }.size
    return if (position<3 || priority>0) maxOf(4,priority) else 0
}

internal fun ThreadItem.organizeActions() = when (state) {
    "attention" -> emptyList()
    "working" -> listOf("snooze")
    "snoozed" -> listOf("wake","settle")
    "settled" -> listOf("reopen")
    else -> listOf("settle","snooze")
}

@OptIn(ExperimentalComposeUiApi::class,ExperimentalMaterial3Api::class)
@Composable
fun ThreadList(index:WorkIndex, list:LazyListState, project:String, select:(String)->Unit, open:(ThreadItem)->Unit,
               new:(String)->Unit, pending:Boolean, refreshing:Boolean, refresh:()->Unit, drafts:Set<String> = emptySet(),
               organize:(ThreadItem,String)->Unit = {_,_->}) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(ThreadFilter.Recent) }
    var adding by remember { mutableStateOf(false) }
    var closed by rememberSaveable(project,query,filter) { mutableStateOf(emptyList<String>()) }
    var opened by rememberSaveable(project,query,filter) { mutableStateOf(emptyList<String>()) }
    var more by rememberSaveable(project,query,filter) { mutableStateOf(emptyList<String>()) }
    val selected = index.projects.find { it.id==project }
    val history = filter==ThreadFilter.History
    val overview = project.isEmpty() && query.isBlank() && (history || filter==ThreadFilter.Recent)
    val groups = remember(index.threads,index.projects,project,query,filter,drafts) {
        index.threadGroups(project,query,filter,drafts)
    }
    val counts = remember(index.threads,project,drafts) {
        val rows = index.threads.filter { project.isEmpty() || it.project==project }
        listOf(ThreadFilter.Attention to rows.count { it.state=="attention" },
            ThreadFilter.Working to rows.count { it.state=="working" },
            ThreadFilter.Drafts to rows.count { it.id in drafts })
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
    fun compose() {
        val target=selected ?: index.projects.singleOrNull()
        if (target==null) adding=true else new(target.id)
    }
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
                leadingIcon={ Icon(icons.Search,null) },placeholder={ Text("Threads or projects") },
                trailingIcon={ IconButton(::closeSearch) { Icon(icons.Close,"Close search") } })
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(if (history) "History" else "Threads",Modifier.weight(1f).semantics { heading() },
                style=type.headlineLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
            IconButton({switch(ThreadFilter.History)}) {
                if (history) Icon(icons.Forum,"Recent threads",tint=colors.primary)
                else Icon(icons.History,"Thread history")
            }
            IconButton({ searching=true }) { Icon(icons.Search,"Search threads") }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Box(Modifier.widthIn(max=200.dp)) {
                ProjectMenu(listOf(Project("","All projects",false))+index.projects,project,select)
            }
            if (!history) for ((kind,n) in counts) if (n>0 || filter==kind) FilterChip(filter==kind,{ switch(kind) },
                shape=form.action,label={ Text("${kind.label}  $n",style=type.labelMedium) },
                leadingIcon=if (filter==kind) ({ Icon(icons.Check,null,Modifier.size(16.dp)) }) else null)
        }
        PullToRefreshBox(refreshing,refresh,Modifier.fillMaxSize()) {
            if (groups.isEmpty()) {
                when {
                    query.isNotBlank() -> RyoniIntro("No matching threads") {
                        TextButton(::closeSearch,shape=form.action) { Text("Clear search") }
                    }
                    history -> RyoniIntro("No history","Settled and snoozed threads will appear here.")
                    filter!=ThreadFilter.Recent -> RyoniIntro(when (filter) {
                        ThreadFilter.Drafts -> "No drafts on this phone"
                        ThreadFilter.Attention -> "You’re caught up"
                        else -> "No threads running"
                    }) { TextButton({ switch(ThreadFilter.Recent) },shape=form.action) { Text("All threads") } }
                    else -> RyoniIntro("What are we working on?") {
                        Action("New thread",icons.Edit,enabled=!pending,onClick=::compose)
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(bottom=92.dp)) {
                    groups.entries.forEachIndexed { position, (group,threads) ->
                        val id = group.id
                        val preview=if (overview) threads.previewLimit(position,drafts) else threads.size
                        val expanded=id in opened || (preview>0 && id !in closed)
                        val limit=if (overview && id !in more) maxOf(4,preview) else threads.size
                        item(key = "group/$id",contentType = "group") {
                            if (position>0) Spacer(Modifier.height(10.dp))
                            ProjectHeader(group,threads.size,expanded,!pending,
                                toggle={
                                    closed=if (expanded) closed+id else closed-id
                                    opened=if (expanded) opened-id else opened+id
                                },add={ new(id) })
                        }
                        if (expanded) {
                            val visible=threads.take(limit)
                            itemsIndexed(visible,key={ _,row -> row.id },contentType={ _,_ -> "thread" }) { i,entry ->
                                ThreadRow(entry,entry.id in drafts,pending,open,organize,i==0,i==visible.lastIndex,Modifier.animateItem())
                            }
                            if (overview && maxOf(4,preview)<threads.size) item(key = "more/$id") {
                                TextButton({more=if (id in more) more-id else more+id},shape = form.action,
                                    modifier = Modifier.padding(start = 24.dp)) {
                                    Text(if (id in more) "Show fewer" else "Show ${threads.size-limit} more",style = type.labelMedium)
                                }
                            }
                        }
                    }
                }
                val expanded by remember(list) { derivedStateOf { list.firstVisibleItemIndex==0 } }
                if (!searching && !history && !pending) ExtendedFloatingActionButton(
                    onClick=::compose,icon={ Icon(icons.Edit,if (expanded) null else "New thread") },text={ Text("New thread") },
                    modifier=Modifier.align(Alignment.BottomEnd).padding(bottom=16.dp),expanded=expanded,
                    shape=if (form.style==Design.Material) MaterialTheme.shapes.large else form.action,
                    containerColor=colors.primary,contentColor=colors.onPrimary)
            }
        }
    }
    if (adding) ProjectPicker("New thread",index.projects,null,{ adding=false },new)
}

@Composable
private fun ProjectHeader(project:Project,count:Int,expanded:Boolean,enabled:Boolean,toggle:()->Unit,add:()->Unit) {
    val turn by animateFloatAsState(if (expanded) 90f else 0f,tween(form.press,easing = form.curve))
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(form.panel).clickable(role = Role.Button,
            onClickLabel = if (expanded) "Collapse project" else "Expand project",onClick = toggle)
            .semantics { heading(); stateDescription=if (expanded) "Expanded" else "Collapsed" }
            .heightIn(min = 48.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(icons.ChevronRight,null,Modifier.size(20.dp).rotate(turn),tint = colors.onSurfaceVariant)
            Icon(if (project.local) icons.Forum else icons.Folder,null,Modifier.size(18.dp),tint = colors.primary)
            Text(project.name,Modifier.weight(1f,fill = false),style = type.titleMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
            Text(count.toString(),style = type.labelMedium,color = colors.onSurfaceVariant)
        }
        IconButton(add,enabled = enabled) { Icon(icons.Add,"New thread in ${project.name}",Modifier.size(20.dp)) }
    }
}

@Composable
private fun ThreadRow(entry:ThreadItem,draft:Boolean,pending:Boolean,open:(ThreadItem)->Unit,
                      organize:(ThreadItem,String)->Unit,first:Boolean,last:Boolean,modifier:Modifier) {
    var menu by remember(entry.state) { mutableStateOf(false) }
    val actions = entry.organizeActions()
    val status = when (entry.state) {
        "attention" -> "Needs you"
        "working" -> "Working"
        "snoozed" -> "Snoozed"
        "settled" -> "Settled"
        else -> ""
    }
    val highlighted = entry.state=="attention" || entry.state=="working" || draft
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
        onLongClickLabel = "Thread actions",onLongClick = if (actions.isEmpty()) null else ({ menu=true }),
        onClick = { open(entry) }).heightIn(min=if (material) 72.dp else 64.dp).padding(start=16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp),contentAlignment = Alignment.Center) {
            when {
                entry.state=="working" -> CircularProgressIndicator(Modifier.size(20.dp),strokeWidth = 2.dp)
                entry.state=="attention" -> Icon(icons.PendingActions,null,tint = colors.primary)
                draft -> Icon(icons.Edit,null,tint = colors.primary)
                entry.state=="snoozed" -> Icon(icons.Snooze,null,tint = colors.onSurfaceVariant)
                entry.state=="settled" -> Icon(icons.DoneAll,null,tint = colors.onSurfaceVariant)
                else -> Icon(icons.ChatBubbleOutline,null,Modifier.size(20.dp),tint = colors.outline)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal=12.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(entry.title,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
            val note = listOf(if (draft) "Draft" else "",status,entry.model).filter { it.isNotBlank() }.joinToString(" · ")
            if (note.isNotEmpty()) Text(note,style = type.bodyMedium,maxLines = 1,overflow = TextOverflow.Ellipsis,
                color = if (highlighted) colors.primary else colors.onSurfaceVariant)
        }
        Text(entry.age,style = type.labelMedium,color = colors.onSurfaceVariant)
        Box {
            if (actions.isEmpty()) Icon(icons.ChevronRight,null,Modifier.size(48.dp).padding(14.dp),tint = colors.primary)
            else IconButton({ menu=true },enabled = !pending) {
                Icon(icons.MoreHoriz,"Actions for ${entry.title}",Modifier.size(19.dp),tint = colors.onSurfaceVariant)
            }
            DropdownMenu(menu,{menu=false},shape = form.panel) {
                for (action in actions) DropdownMenuItem(text = {
                    Text(when (action) {
                        "settle" -> "Settle"
                        "snooze" -> "Snooze for 1 hour"
                        "wake" -> "Wake now"
                        else -> "Reopen"
                    })
                },enabled = !pending,onClick = { menu=false; organize(entry,action) })
            }
        }
    }
}

@Composable
fun WorkTasks(tasks:List<WorkItem>,review:()->Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Header("Tasks") }
        if (tasks.isEmpty()) item {
            Box(Modifier.fillParentMaxHeight(.8f)) { RyoniIntro("No active tasks","Tasks you give your bots will appear here.") }
        }
        items(tasks) { task ->
            var expanded by remember(task.title) { mutableStateOf(false) }
            Panel {
                Column(Modifier.fillMaxWidth().clickable { expanded=!expanded }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(task.bot+" · "+when(task.state) {
                        "ask" -> "Needs you"
                        "work" -> "Working"
                        "held" -> "Stopped"
                        "check" -> "Checking"
                        else -> task.state.replaceFirstChar { it.uppercase() }
                    },style = type.labelLarge,color = colors.primary)
                    Text(task.title,style = type.titleMedium)
                    if (task.detail.isNotBlank()) Text(task.detail,style = type.bodyMedium,color = colors.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    if (task.state=="ask") FilledTonalButton(review,shape=form.action) { Text("Review questions") }
                }
            }
        }
    }
}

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
        Text(projects.find { it.id==selected }?.name ?: tr("All projects"),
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
                items(matches,key = {it.id}) { entry ->
                    Row(Modifier.fillMaxWidth().clip(form.panel).clickable(role = Role.Button) { close(); choose(entry.id) }
                        .heightIn(min = 52.dp).padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(if (entry.local) icons.Forum else icons.FolderOpen,null,Modifier.size(20.dp))
                        Text(entry.name,Modifier.weight(1f),style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        if (entry.id==selected) Icon(icons.Check,tr("Selected"),tint = colors.primary)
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
    }.groupBy { names[it.project] ?: Project(it.project,tr("Project"),false) }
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
        new(selected?.id ?: "local")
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
            FilledIconButton(::compose,enabled=!pending,shape=form.action) { Icon(icons.Add,tr("New thread")) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Box(Modifier.widthIn(max=200.dp)) {
                ProjectMenu(listOf(Project("",tr("All projects"),false))+index.projects,project,select)
            }
            if (!history) for ((kind,n) in counts) if (n>0 || filter==kind) FilterChip(filter==kind,{ switch(kind) },
                shape=form.action,label={ Text("${kind.label}  $n",style=type.labelMedium) },
                leadingIcon=if (filter==kind) ({ Icon(icons.Check,null,Modifier.size(16.dp)) }) else null)
        }
        PullToRefreshBox(refreshing,refresh,Modifier.fillMaxSize()) {
            if (groups.isEmpty()) {
                when {
                    query.isNotBlank() -> RyoniIntro(tr("No matching threads")) {
                        TextButton(::closeSearch,shape=form.action) { Text(tr("Clear search")) }
                    }
                    history -> RyoniIntro(tr("No history"),tr("Settled and snoozed threads will appear here."))
                    filter!=ThreadFilter.Recent -> RyoniIntro(when (filter) {
                        ThreadFilter.Drafts -> tr("No drafts on this phone")
                        ThreadFilter.Attention -> tr("You’re caught up")
                        else -> tr("No threads running")
                    }) { TextButton({ switch(ThreadFilter.Recent) },shape=form.action) { Text(tr("All threads")) } }
                    else -> RyoniIntro(tr("What are we working on?")) {
                        Action(tr("New thread"),icons.Edit,enabled=!pending,onClick=::compose)
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(bottom=20.dp)) {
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
                                    Text(if (id in more) tr("Show fewer") else trf("Show %d more",threads.size-limit),style = type.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectHeader(project:Project,count:Int,expanded:Boolean,enabled:Boolean,toggle:()->Unit,add:()->Unit) {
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
        IconButton(add,enabled = enabled) { Icon(icons.Add,trf("New thread in %s",project.name),Modifier.size(20.dp)) }
    }
}

@Composable
private fun ThreadRow(entry:ThreadItem,draft:Boolean,pending:Boolean,open:(ThreadItem)->Unit,
                      organize:(ThreadItem,String)->Unit,first:Boolean,last:Boolean,modifier:Modifier) {
    var menu by remember(entry.state) { mutableStateOf(false) }
    val actions = entry.organizeActions()
    val status = when (entry.state) {
        "attention" -> tr("Needs you")
        "working" -> tr("Working")
        "snoozed" -> tr("Snoozed")
        "settled" -> tr("Settled")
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
        onLongClickLabel = tr("Thread actions"),onLongClick = if (actions.isEmpty()) null else ({ menu=true }),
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
            val note = listOf(if (draft) tr("Draft") else "",status,entry.model).filter { it.isNotBlank() }.joinToString(" · ")
            if (note.isNotEmpty()) Text(note,style = type.bodyMedium,maxLines = 1,overflow = TextOverflow.Ellipsis,
                color = if (highlighted) colors.primary else colors.onSurfaceVariant)
        }
        Text(entry.age,style = type.labelMedium,color = colors.onSurfaceVariant)
        Box {
            if (actions.isEmpty()) Icon(icons.ChevronRight,null,Modifier.size(48.dp).padding(14.dp),tint = colors.primary)
            else IconButton({ menu=true },enabled = !pending) {
                Icon(icons.MoreHoriz,trf("Actions for %s",entry.title),Modifier.size(19.dp),tint = colors.onSurfaceVariant)
            }
            DropdownMenu(menu,{menu=false},shape = form.panel) {
                for (action in actions) DropdownMenuItem(text = {
                    Text(when (action) {
                        "settle" -> tr("Settle")
                        "snooze" -> tr("Snooze for 1 hour")
                        "wake" -> tr("Wake now")
                        else -> tr("Reopen")
                    })
                },enabled = !pending,onClick = { menu=false; organize(entry,action) })
            }
        }
    }
}

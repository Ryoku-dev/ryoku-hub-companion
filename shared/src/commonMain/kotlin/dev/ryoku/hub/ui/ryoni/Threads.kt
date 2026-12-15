package dev.ryoku.hub.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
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

@Composable
private fun ProjectPicker(title:String, projects:List<Project>, selected:String?, close:()->Unit, choose:(String)->Unit) {
    var query by remember { mutableStateOf("") }
    val matches = projects.filter { it.name.contains(query.trim(),true) }
    AlertDialog(onDismissRequest = close,shape = form.shape(form.dialog),title = { Text(title) },text = {
        Column {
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
    },confirmButton = { TextButton(close,shape = form.action) { Text("Cancel") } })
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

internal fun ThreadItem.organizeActions() = when (state) {
    "attention" -> emptyList()
    "working" -> listOf("snooze")
    "snoozed" -> listOf("wake","settle")
    "settled" -> listOf("reopen")
    else -> listOf("settle","snooze")
}

@Composable
fun ThreadList(index:WorkIndex, list:LazyListState, project:String, select:(String)->Unit, open:(ThreadItem)->Unit,
               new:(String)->Unit, pending:Boolean, drafts:Set<String> = emptySet(),
               organize:(ThreadItem,String)->Unit = {_,_->}) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(ThreadFilter.Recent) }
    var adding by remember { mutableStateOf(false) }
    var toggled by rememberSaveable(project,query,filter) { mutableStateOf(emptyList<String>()) }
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
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        if (searching) {
            val focus = remember { FocusRequester() }
            OutlinedTextField(query,{ query=it; list.requestScrollToItem(0) },
                Modifier.fillMaxWidth().focusRequester(focus),singleLine = true,shape = form.action,
                leadingIcon = { Icon(icons.Search,null) },placeholder = { Text("Threads or projects") },
                trailingIcon = {
                    IconButton({ searching=false; query=""; list.requestScrollToItem(0) }) { Icon(icons.Close,"Close search") }
                })
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else Row(Modifier.fillMaxWidth().padding(start = 5.dp,top = 3.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (history) "History" else "Threads",Modifier.weight(1f).semantics { heading() },
                style = type.headlineLarge,maxLines = 1,overflow = TextOverflow.Ellipsis)
            IconButton({ searching=true }) { Icon(icons.Search,"Search threads") }
            Button({ if (selected!=null) new(selected.id) else adding=true },enabled = !pending,
                shape = form.action,contentPadding = PaddingValues(horizontal = 15.dp)) {
                Icon(icons.Add,null,Modifier.size(20.dp))
                Text("New",Modifier.padding(start = 5.dp).semantics { contentDescription="New thread" })
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ProjectMenu(listOf(Project("","All projects",false))+index.projects,project,select)
            }
            TextButton({ switch(ThreadFilter.History) },shape = form.action) {
                Icon(if (history) icons.Forum else icons.History,null,Modifier.size(18.dp))
                Text(if (history) "Recent" else "History",Modifier.padding(start = 5.dp))
            }
        }
        if (!history && counts.any { it.second>0 || filter==it.first }) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                for ((kind,n) in counts) if (n>0 || filter==kind) FilterChip(filter==kind,{ switch(kind) },
                    shape = form.action,label = { Text("${kind.label}  $n",style = type.labelMedium) },
                    leadingIcon = if (filter==kind) ({ Icon(icons.Check,null,Modifier.size(16.dp)) }) else null)
            }
        }
        LazyColumn(Modifier.fillMaxSize(),state = list,contentPadding = PaddingValues(bottom = 24.dp)) {
            if (groups.isEmpty()) item {
                Text(when {
                    query.isNotBlank() -> "No matching threads."
                    history -> "No settled or snoozed threads."
                    filter!=ThreadFilter.Recent -> "Nothing here right now."
                    else -> "Start a new thread to begin."
                },Modifier.padding(horizontal = 6.dp,vertical = 24.dp),style = type.bodyLarge,color = colors.onSurfaceVariant)
            }
            groups.entries.forEachIndexed { position, (group,threads) ->
                val id = group.id
                val expanded = (!overview || position<3) != (id in toggled)
                val limit = if (overview && id !in more) 4 else threads.size
                item(key = "group/$id",contentType = "group") {
                    if (position>0) HorizontalDivider(Modifier.padding(top = 5.dp),color = colors.outlineVariant)
                    ProjectHeader(group,threads.size,expanded,!pending,
                        toggle = { toggled=if (id in toggled) toggled-id else toggled+id },add = { new(id) })
                }
                if (expanded) {
                    items(threads.take(limit),key = {it.id},contentType = {"thread"}) { entry ->
                        ThreadRow(entry,entry.id in drafts,pending,open,organize,Modifier.animateItem())
                    }
                    if (overview && threads.size>4) item(key = "more/$id") {
                        TextButton({more=if (id in more) more-id else more+id},shape = form.action,
                            modifier = Modifier.padding(start = 24.dp)) {
                            Text(if (id in more) "Show fewer" else "Show ${threads.size-4} more",style = type.labelMedium)
                        }
                    }
                }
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
                      organize:(ThreadItem,String)->Unit,modifier:Modifier) {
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
    Row(modifier.fillMaxWidth().clip(form.panel).combinedClickable(role = Role.Button,
        onLongClickLabel = "Thread actions",onLongClick = if (actions.isEmpty()) null else ({ menu=true }),
        onClick = { open(entry) }).heightIn(min = 52.dp).padding(start = 27.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp),contentAlignment = Alignment.Center) {
            when {
                entry.state=="working" -> CircularProgressIndicator(Modifier.size(15.dp),strokeWidth = 2.dp)
                entry.state=="attention" -> Icon(icons.PendingActions,null,tint = colors.primary)
                draft -> Icon(icons.Edit,null,tint = colors.primary)
                entry.state=="snoozed" -> Icon(icons.Snooze,null,tint = colors.onSurfaceVariant)
                entry.state=="settled" -> Icon(icons.DoneAll,null,tint = colors.onSurfaceVariant)
                else -> Icon(icons.ChatBubbleOutline,null,Modifier.size(15.dp),tint = colors.outline)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp,vertical = 7.dp)) {
            Text(entry.title,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
            val note = listOf(if (draft) "Draft" else "",status,entry.model).filter { it.isNotBlank() }.joinToString(" · ")
            if (note.isNotEmpty()) Text(note,style = type.bodySmall,maxLines = 1,overflow = TextOverflow.Ellipsis,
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
        if (tasks.isEmpty()) item { Text("No tasks yet.",color = colors.onSurfaceVariant) }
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

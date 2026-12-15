package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun ProjectMenu(projects:List<Project>, selected:String, choose:(String)->Unit) {
    var visible by remember { mutableStateOf(false) }
    Box {
        TextButton({ visible=true },shape = form.action) {
            Icon(icons.FolderOpen,null,Modifier.size(20.dp))
            Text(projects.find { it.id==selected }?.name ?: "All projects",
                Modifier.padding(horizontal = 6.dp).weight(1f,fill = false),maxLines = 1,overflow = TextOverflow.Ellipsis)
            Icon(icons.ExpandMore,null)
        }
        DropdownMenu(visible,{visible=false},shape = form.panel) {
            for (project in projects) DropdownMenuItem(text = { Text(project.name) }, onClick = {
                visible=false
                choose(project.id)
            },trailingIcon = { if (selected==project.id) Icon(icons.Check,null) })
        }
    }
}

@Composable
fun ThreadList(index:WorkIndex, list:LazyListState, project:String, select:(String)->Unit, open:(ThreadItem)->Unit,
               new:(String)->Unit, pending:Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val projects = index.projects
    val selected = projects.find { it.id==project }
    val rows = remember(index.threads,project,query,archived) {
        index.threads.filter { item ->
            (project==""||item.project==project) && item.title.contains(query.trim(),true) &&
                (if (query.isNotBlank()) true else (item.state in listOf("settled","snoozed"))==archived)
        }.groupBy { it.project }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Header("Threads") {
            Glyph(if (searching) icons.Close else icons.Search,"Search threads") { searching = !searching; query="" }
            FilledIconButton({if (selected!=null) new(selected.id) else adding=true},enabled = !pending,shape = form.action) {
                Icon(icons.Add,"New thread")
            }
        }
        if (searching) OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine = true,
            shape = form.panel, placeholder = { Text("Find a conversation") })
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ProjectMenu(listOf(Project("","All projects",false))+projects,project,select)
            }
            if (!searching) TextButton({archived=!archived},shape = form.action) {
                Icon(if (archived) icons.Forum else icons.History,null,Modifier.size(18.dp))
                Text(if (archived) " Active" else " History")
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list,contentPadding = PaddingValues(bottom = 32.dp)) {
            if (rows.isEmpty()) item {
                Text(when {
                    searching -> "No matching conversations."
                    archived -> "No settled or snoozed threads."
                    else -> "Tap + to start a conversation."
                },Modifier.padding(vertical = 32.dp),style = type.bodyLarge,color = colors.onSurfaceVariant)
            }
            rows.forEach { (group, threads) ->
                item(key = "group/$group") {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp,bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icons.Folder,null,Modifier.size(18.dp),tint = colors.primary)
                        Text(projects.find { it.id==group }?.name ?: "Project",Modifier.weight(1f),
                            style = type.titleSmall,color = colors.primary,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Text(threads.size.toString(),style = type.labelMedium,color = colors.onSurfaceVariant)
                    }
                }
                items(threads,key = {it.id}) { entry ->
                    Row(Modifier.fillMaxWidth().animateItem().padding(vertical = 2.dp).clip(form.panel)
                        .background(colors.surfaceContainer).clickable(role = Role.Button) { open(entry) }
                        .padding(horizontal = 14.dp,vertical = 13.dp),verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val ink = if (entry.state in listOf("working","attention")) colors.primary else colors.outline
                        when (entry.state) {
                            "working" -> CircularProgressIndicator(Modifier.size(17.dp),strokeWidth = 2.dp)
                            "attention" -> Icon(icons.PendingActions,"Needs you",Modifier.size(18.dp),tint = ink)
                            else -> Icon(icons.ChatBubbleOutline,null,Modifier.size(17.dp),tint = ink)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(entry.title,style = type.titleSmall,maxLines = 2,overflow = TextOverflow.Ellipsis)
                            val caption = listOf(when(entry.state) {
                                "attention" -> "Needs you"
                                "working" -> "Working"
                                "snoozed" -> "Snoozed"
                                "settled" -> "Settled"
                                else -> ""
                            },entry.model).filter(String::isNotBlank).joinToString(" · ")
                            if (caption.isNotEmpty()) Text(caption,Modifier.padding(top = 3.dp),
                                style = type.bodySmall,color = colors.onSurfaceVariant,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                        Text(entry.age,style = type.labelMedium,color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (adding) AlertDialog(onDismissRequest = {adding=false},shape = form.shape(form.dialog),
        title = { Text("New thread") },text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(projects,key = {it.id}) { entry ->
                    ListItem(leadingContent = { Icon(if (entry.local) icons.Forum else icons.Folder,null) },
                        headlineContent = {Text(entry.name)},modifier = Modifier.clickable {adding=false; new(entry.id)})
                }
            }
        },confirmButton = { TextButton({adding=false}) {Text("Cancel")} })
}

@Composable
fun WorkTasks(tasks:List<WorkItem>) {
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
                }
            }
        }
    }
}

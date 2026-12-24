package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal val WorkItem.lane get()=when (state) {
    "ask","review","held" -> "Needs you"
    "done","canceled","cancelled","complete" -> "Finished"
    "ready","planned","assign","queued" -> "Queued"
    else -> "Running"
}

private val WorkItem.status get()=when (state) {
    "ask" -> tr("Question")
    "assign" -> tr("Assigning")
    "parts" -> tr("Delegated")
    "check" -> tr("Checking")
    "work" -> tr("In progress")
    "held" -> tr("Paused")
    else -> state.replaceFirstChar { it.uppercase() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkTasks(tasks:List<WorkItem>,reviews:Boolean,pending:Boolean,error:String?,review:()->Unit,
              submit:(String,String,String,()->Unit)->Unit) {
    val lanes=listOf("Needs you","Running","Queued","Finished")
    val groups=remember(tasks) { tasks.groupBy { it.lane } }
    var filter by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<WorkItem?>(null) }
    val scroll=rememberLazyListState()
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(tr("Tasks"),Modifier.weight(1f),style=type.titleLarge)
            FilledTonalButton({selected=WorkItem(tr("New task"),"","Controller","new","new",true)},shape=form.action) {
                Icon(icons.Add,null,Modifier.size(18.dp))
                Text(tr("New task"))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for (lane in listOf("")+lanes) {
                val count=if (lane.isEmpty()) tasks.size else groups[lane]?.size ?: 0
                if (count!=0 || filter==lane || lane=="") FilterChip(filter==lane,{
                    filter=lane
                    scroll.requestScrollToItem(0)
                },label={Text((if (lane.isEmpty()) tr("All") else laneLabel(lane))+"  "+count)},shape=form.action)
            }
        }
        LazyColumn(Modifier.fillMaxSize(),state=scroll,contentPadding=PaddingValues(bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if (tasks.isEmpty()) item { RyoniIntro(tr("No tasks yet"),tr("Create a task for Controller or assign one from a bot’s chat.")) }
            if (filter!="" && groups[filter].isNullOrEmpty()) item { Text(tr("Nothing here"),Modifier.padding(vertical=20.dp)) }
            for (lane in lanes) {
                val rows=groups[lane] ?: continue
                if (filter!="" && filter!=lane) continue
                if (filter=="") item { Section(laneLabel(lane)+"  ·  "+rows.size) }
                items(rows) { task ->
                    Surface(onClick={selected=task},shape=form.panel,color=colors.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().padding(14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            val accent=when (lane) {
                                "Needs you"->colors.tertiary
                                "Running"->colors.primary
                                else->colors.onSurfaceVariant
                            }
                            Icon(when(lane) {
                                "Needs you"->icons.PendingActions
                                "Running"->icons.PlayCircle
                                "Queued"->icons.Schedule
                                else->icons.CheckCircleOutline
                            },null,Modifier.size(20.dp),tint=accent)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                Text(task.title,style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                                if (task.state=="ask") Text(task.detail,style=type.bodyMedium,maxLines=3,overflow=TextOverflow.Ellipsis)
                                Text(listOf(task.bot,task.status,task.age).filter { it.isNotBlank() }.joinToString("  ·  "),
                                    style=type.labelMedium,color=accent)
                            }
                        }
                    }
                }
            }
        }
    }
    selected?.let { task ->
        val creating=task.id=="new"
        val stale=!creating && task.id.isNotBlank() && tasks.none { it.id==task.id }
        var text by remember(task.id) { mutableStateOf("") }
        fun perform(action:String) = submit(task.id,action,text.trim()) { selected=null }
        ModalBottomSheet({if (!pending) selected=null},shape=form.shape(form.dialog),
            sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal=20.dp)
                .padding(bottom=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(task.title,style=type.titleLarge)
                Text(if (creating) tr("Controller will choose a bot and start work.") else task.bot+" · "+task.status,
                    style=type.labelLarge,color=colors.primary)
                if (task.detail.isNotBlank()) SelectionContainer { RyoniText(task.detail) }
                if (pending) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error!=null) Text(error,color=colors.error)
                when {
                    stale -> Text(tr("This task changed on your computer. Reopen it for the latest actions."))
                    !task.flow -> if (task.lane=="Needs you") Action(tr("Open review"),icons.PendingActions,onClick=review)
                    creating -> {
                        OutlinedTextField(text,{if (it.length<=4000) text=it},Modifier.fillMaxWidth(),
                            placeholder={Text(tr("What should the bot do?"))},minLines=3,maxLines=7,shape=form.panel)
                        Action(tr("Start task"),icons.PlayArrow,enabled=!pending && text.isNotBlank()) {perform("create")}
                    }
                    else -> {
                        val answerable=task.state in listOf("ask","held","done")
                        if (answerable && reviews) {
                            OutlinedTextField(text,{if (it.length<=4000) text=it},Modifier.fillMaxWidth(),shape=form.panel,
                                placeholder={Text(if(task.state=="ask") tr("Your answer") else tr("Follow-up instructions"))},maxLines=6)
                            Action(if(task.state=="ask") tr("Answer") else tr("Continue with note"),icons.ArrowUpward,
                                enabled=!pending && text.isNotBlank()) { perform("answer") }
                        } else if (answerable) AccessHint()
                        if (task.state=="held") Action(tr("Resume task"),icons.PlayArrow,filled=false,enabled=!pending) { perform("resume") }
                        if (task.state !in listOf("done","held")) Action(tr("Pause task"),icons.Pause,filled=false,enabled=!pending) { perform("stop") }
                        if (reviews && task.state in listOf("ready","held","ask")) Action(tr("Mark done"),icons.Check,
                            filled=false,enabled=!pending) { perform("done") }
                    }
                }
            }
        }
    }
}

private fun laneLabel(lane: String) = when (lane) {
    "Needs you" -> tr("Needs you")
    "Running" -> tr("Running")
    "Queued" -> tr("Queued")
    else -> tr("Finished")
}

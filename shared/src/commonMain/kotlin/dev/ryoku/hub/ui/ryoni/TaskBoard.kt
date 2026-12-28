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

// "Needs you" holds what Review holds too: a question, a review and a run that broke. A paused task or
// one still on this phone waits for no answer.
internal val WorkItem.lane get()=when (state) {
    "ask","review" -> "Needs you"
    "held" -> if (failed) "Needs you" else "Paused"
    "unsent" -> "Queued"
    "done","canceled","cancelled","complete" -> "Finished"
    "ready","planned","assign","queued","waiting" -> "Queued"
    else -> "Running"
}

// Public: Home words its task rows with this too.
val WorkItem.status get()=when (state) {
    "ask" -> tr("Question")
    "assign" -> tr("Assigning")
    "parts" -> tr("Delegated")
    "check" -> tr("Checking")
    "work" -> tr("In progress")
    "held" -> if (failed) tr("Failed") else tr("Paused")
    "review" -> tr("Review\u0004state")
    "planned" -> tr("Planned")
    "ready" -> tr("Ready")
    "canceled","cancelled" -> tr("Canceled")
    "done","complete" -> tr("Done")
    else -> tr(state.replaceFirstChar { it.uppercase() })
}

// A task still on this phone stands on the board like the others, so the counts and filters hold it too.
// Its second line says what it waits for, or why it did not go.
internal fun boardTasks(tasks:List<WorkItem>,queued:List<WaitingJob>):List<WorkItem> =
    queued.filter { it.task }.map {
        WorkItem(it.title(),pendingLine(it.turn),"",if (it.turn.stuck) "unsent" else "waiting",
            "job/"+it.turn.id,peer=it.peer)
    }+tasks

private val WorkItem.onPhone get()=state=="waiting" || state=="unsent"

// Planned, with no flow the phone could drive: only the computer can start it.
internal val WorkItem.startsElsewhere get()=!flow && state in listOf("planned","ready")

// The new task's sheet keeps the computer it was opened for: the page may move to another meanwhile.
internal fun askRyoni(home:String) = WorkItem(tr("Ask Ryoni"),"","Controller","new","new",true,peer=home)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkTasks(tasks:List<WorkItem>,reviews:(WorkItem)->Boolean,
              // A command runs on the computer this task is on: its buttons wait, the others' do not.
              running:(WorkItem)->Boolean,error:String?,review:()->Unit,
              submit:(WorkItem,String,String,()->Unit)->Unit,blocked:(WorkItem)->String={""},
              queued:List<WaitingJob> = emptyList(),openJob:(WaitingJob)->Unit={},
              // What a new task says while its computer does not answer.
              waits:(WorkItem)->String={""},
              // The computer a new task goes to, and its name when the page holds more than one.
              on:(String)->String={""},home:String="",
              // Said instead of "No tasks yet" while no computer answers.
              away:ThreadsBlank?=null,move:(ComputerMove)->Unit={}) {
    val lanes=listOf("Needs you","Running","Queued","Paused","Finished")
    val board=boardTasks(tasks,queued)
    val groups=board.groupBy { it.lane }
    var filter by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<WorkItem?>(null) }
    val scroll=rememberLazyListState()
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(tr("Tasks"),Modifier.weight(1f),style=type.titleLarge)
            FilledTonalButton({selected=askRyoni(home)},enabled=!running(askRyoni(home)),shape=form.action) {
                Icon(icons.Add,null,Modifier.size(18.dp))
                Text(tr("Ask Ryoni"))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for (lane in listOf("")+lanes) {
                val count=if (lane.isEmpty()) board.size else groups[lane]?.size ?: 0
                if (count!=0 || filter==lane || lane=="") FilterChip(filter==lane,{
                    filter=lane
                    scroll.requestScrollToItem(0)
                },label={Text((if (lane.isEmpty()) tr("All") else laneLabel(lane))+"  "+count)},shape=form.action)
            }
        }
        LazyColumn(Modifier.fillMaxSize(),state=scroll,contentPadding=PaddingValues(bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {
            // The intro fills and scrolls, so inside a list it needs the list's height or the page dies.
            if (board.isEmpty()) item { Box(Modifier.fillParentMaxSize()) {
                if (away!=null) RyoniAway(away,move)
                else RyoniIntro(tr("No tasks yet"),tr("Create a task for Controller or assign one from a bot’s chat."))
            } }
            if (filter!="" && groups[filter].isNullOrEmpty()) item { Text(tr("Nothing here"),Modifier.padding(vertical=20.dp)) }
            for (lane in lanes) {
                val rows=groups[lane] ?: continue
                if (filter!="" && filter!=lane) continue
                if (filter=="") item { Section(laneLabel(lane)+"  ·  "+rows.size) }
                items(rows) { task ->
                    Surface(onClick={
                        if (task.onPhone) queued.firstOrNull { "job/"+it.turn.id==task.id }?.let(openJob)
                        else selected=task
                    },shape=form.panel,color=colors.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().padding(14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            val accent=when {
                                task.state=="unsent" || task.failed->colors.primary
                                task.onPhone->colors.onSurfaceVariant
                                else->when (lane) {
                                "Needs you"->colors.tertiary
                                "Running"->colors.primary
                                else->colors.onSurfaceVariant
                            }}
                            Icon(when {
                                task.state=="unsent" || task.failed->icons.ErrorOutline
                                lane=="Needs you"->icons.PendingActions
                                lane=="Running"->icons.PlayCircle
                                lane=="Queued"->icons.Schedule
                                lane=="Paused"->icons.Pause
                                else->icons.CheckCircleOutline
                            },null,Modifier.size(20.dp),tint=accent)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                Text(task.title,style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                                if (task.state=="ask") Text(task.detail,style=type.bodyMedium,maxLines=3,overflow=TextOverflow.Ellipsis)
                                Text(if (task.onPhone) task.detail
                                    else listOf(task.bot,task.status,task.age).filter { it.isNotBlank() }.joinToString("  ·  "),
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
        val stale=!creating && task.id.isNotBlank() && tasks.none { it.id==task.id && it.peer==task.peer }
        val off=blocked(task)
        val pending=running(task)
        val later=creating && off.isNotBlank()
        val granted=reviews(task)
        var text by remember(task.id) { mutableStateOf("") }
        fun perform(action:String) = submit(task,action,text.trim()) { selected=null }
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
                val target=if (creating) on(task.peer) else ""
                if (target.isNotEmpty()) Text(target,style=type.bodyMedium,color=colors.onSurfaceVariant)
                if (off.isNotBlank()) Text(if (later) waits(task) else off,style=type.bodyMedium,
                    color=colors.onSurfaceVariant)
                when {
                    stale -> Text(tr("This task changed on your computer. Reopen it for the latest actions."))
                    task.startsElsewhere -> Text(tr("Start this task on your computer."),style=type.bodyMedium,
                        color=colors.onSurfaceVariant)
                    !task.flow -> if (task.lane=="Needs you") Action(tr("Open review"),icons.PendingActions,onClick=review)
                    creating -> {
                        OutlinedTextField(text,{if (it.length<=4000) text=it},Modifier.fillMaxWidth(),
                            placeholder={Text(tr("What should the bot do?"))},minLines=3,maxLines=7,shape=form.panel)
                        Action(tr("Start task"),if (later) icons.Schedule else icons.PlayArrow,
                            enabled=!pending && text.isNotBlank()) {perform("create")}
                    }
                    else -> {
                        val answerable=task.state in listOf("ask","held","done")
                        if (answerable && granted) {
                            OutlinedTextField(text,{if (it.length<=4000) text=it},Modifier.fillMaxWidth(),shape=form.panel,
                                placeholder={Text(if(task.state=="ask") tr("Your answer") else tr("Follow-up instructions"))},maxLines=6)
                            Action(if(task.state=="ask") tr("Answer") else tr("Continue with note"),icons.ArrowUpward,
                                enabled=!pending && text.isNotBlank() && off.isEmpty()) { perform("answer") }
                        } else if (answerable && !pending && off.isEmpty()) AccessHint()
                        if (task.state=="held") Action(if (task.failed) tr("Try again") else tr("Resume task"),
                            if (task.failed) icons.Refresh else icons.PlayArrow,filled=false,
                            enabled=!pending && off.isEmpty()) { perform("resume") }
                        if (task.state !in listOf("done","held")) Action(tr("Pause task"),icons.Pause,filled=false,
                            enabled=!pending && off.isEmpty()) { perform("stop") }
                        if (granted && task.state in listOf("ready","held","ask")) Action(tr("Mark done"),icons.Check,
                            filled=false,enabled=!pending && off.isEmpty()) { perform("done") }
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
    "Paused" -> tr("Paused")
    else -> tr("Finished")
}

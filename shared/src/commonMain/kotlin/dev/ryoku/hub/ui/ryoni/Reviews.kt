package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ryoku.hub.Pc

data class Review(val id:String,val thread:String,val origin:String,val kind:String,val title:String,
                  val detail:String,val options:List<String>,val questions:List<Question>,val peer:String="")
data class Question(val id:String,val text:String,val options:List<String>,val multi:Boolean) {
    fun accepts(reply:Choice) = (multi || reply.picks.size<=1) && options.containsAll(reply.picks) &&
        (reply.picks.isNotEmpty() || reply.text.isNotBlank()) && reply.text.encodeToByteArray().size<=12000
}
data class Choice(val picks:Set<String> = emptySet(), val text:String = "")
fun String.validAnswer() = isNotBlank() && encodeToByteArray().size<=12000
sealed interface Reply {
    data class Confirm(val allow:Boolean):Reply
    data class Text(val value:String):Reply
    data class Answers(val values:Map<String,Choice>):Reply
    data object Cancel:Reply
}

// An approval: a yes or no of its own, or the engine's choice that offers to refuse.
internal val Review.approval get() = kind=="confirm" || kind=="select" && "Deny" in options

// Whether Ryoni stands still until this is answered. A desktop card holds it only when it is a request
// too long for the phone; any other one says why a run failed, and nothing there waits for an answer.
val Review.waits get() = kind!="desktop" || title=="Continue on your computer"

// A run that broke: a card that says why and asks nothing. Which model it takes is set on the computer.
internal val Review.failedRun get() = kind=="desktop" && !waits
// The card has no question to say it, so the word stands beside the name of who ran it.
internal val Review.byline:String get() = if (failedRun) listOf(origin,tr("Failed")).filter { it.isNotBlank() }.joinToString(" · ") else origin
internal val Review.aboutModel get() = failedRun && detail.contains("model",ignoreCase=true)

// The engine names what it wants to use in a line of its own, "Allow tool: bash": first in the title of
// its own question, or in the detail of the desktop's "Allow this action?". Nowhere else is it read, so
// words that are about to be sent cannot name a tool.
private const val allowTool="Allow tool: "
internal val Review.tool:String get() {
    if (!approval) return ""
    val from=if (title.startsWith(allowTool)) title else if (title=="Allow this action?") detail else return ""
    return from.lineSequence().firstOrNull { it.startsWith(allowTool) }?.removePrefix(allowTool)?.trim().orEmpty()
}

// The request in one plain sentence, naming the computer. Any other request keeps its own title.
internal fun Review.headline(computer:String):String = when (tool.lowercase()) {
    "" -> title
    "bash","shell","exec_command" -> trf("Ryoni wants to run a command on %s",computer)
    "edit","write","apply_patch" -> trf("Ryoni wants to change a file on %s",computer)
    "read" -> trf("Ryoni wants to read a file on %s",computer)
    else -> trf("Ryoni wants to use %1\$s on %2\$s",tool,computer)
}

// What is asked about, without the word the engine puts in front of it. What else the title held, such
// as why it asks, stays.
internal val Review.asked get() = if (tool.isEmpty() || !title.startsWith(allowTool)) detail else
    (title.lines().drop(1)+detail.removePrefix("Arguments: ")).filter { it.isNotBlank() }.joinToString("\n")

internal fun optionWord(label:String) = when (label) {
    // Oh My Pi's own word for the same single yes is "Approve".
    "Approve Once","Approve" -> tr("Allow once")
    "Approve for This Chat" -> tr("Allow for this chat")
    "Deny" -> tr("Deny")
    else -> label
}

@Composable
fun ReviewPane(items:List<Review>,threads:List<ThreadItem>,why:(Review)->String,note:String,enabled:(Review)->Boolean,
               open:(ThreadItem)->Unit,reply:(Review,Reply)->Unit,questions:Int=0,computers:Map<String,String> = emptyMap(),
               on:(Review)->String={""},away:ThreadsBlank?=null,move:(ComputerMove)->Unit={},tasks:()->Unit={}) {
    val groups=remember(items) { items.groupBy { it.origin } }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(horizontal = 18.dp,vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth().heightIn(min=42.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(tr("Review"),Modifier.weight(1f),style=type.titleLarge)
                val waiting=items.size+threads.size+questions
                if (waiting>0) Text(trf("%d waiting",waiting),style=type.labelLarge,color=colors.primary)
            }
        }
        if (questions>0) item {
            Panel { Item(icons.Checklist,tr("Tasks for you"),trf("%d waiting",questions),tasks) }
        }
        val none=items.isEmpty() && threads.isEmpty() && questions==0
        if (none && away!=null) item { Box(Modifier.fillParentMaxHeight(.85f)) { RyoniAway(away,move) } }
        else if (none) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 56.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icons.DoneAll,null,Modifier.size(38.dp),tint = colors.primary)
                Text(tr("You’re caught up"),style = type.titleLarge,modifier = Modifier.padding(top = 12.dp))
            }
        }
        for ((origin,rows) in groups) {
            item { Section(origin.ifBlank { tr("Requests") }+"  ·  "+rows.size) }
            items(rows,key = {ownKey(it.peer,it.id)}) { item ->
                Box(Modifier.animateItem()) {
                    ReviewCard(item,why(item),enabled(item),reply,showOrigin=false,computer=on(item),tasks=tasks)
                }
            }
        }
        if (items.isNotEmpty() || note.isNotBlank() && questions>0) item { RequestsNote(note,items.any { it.waits }) }
        if (threads.isNotEmpty()) item { Text(tr("In threads"),style = type.titleMedium,modifier = Modifier.padding(top = 10.dp)) }
        items(threads,key = {it.key}) { thread ->
            val detail=listOf(computers[thread.peer].orEmpty(),thread.model).filter { it.isNotBlank() }.joinToString(" · ")
            Panel(Modifier.animateItem()) { Item(icons.Forum,thread.title,detail,{open(thread)}) }
        }
    }
}

@Composable
internal fun AccessHint() {
    Text(trf("Turn on %s for this phone.",Pc.approvals),
        color = colors.onSurfaceVariant,style = type.bodyMedium)
}

// Said once under the requests: nothing moves on its own, and why this phone cannot answer right now.
// why is empty when it can. An answer is never kept to be sent later.
@Composable
internal fun RequestsNote(why:String,waiting:Boolean=true) {
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if (waiting) Text(tr("Ryoni waits. Nothing runs until you answer."),style=type.labelMedium,color=colors.onSurfaceVariant)
        if (why.isNotBlank()) Text(why,style=type.bodyMedium,color=colors.onSurfaceVariant)
    }
}

@Composable
fun ReviewCard(item:Review,why:String,enabled:Boolean,reply:(Review,Reply)->Unit,showOrigin:Boolean=true,
               computer:String="",tasks:(()->Unit)?=null) = key(item.id) {
    var opened by remember { mutableStateOf(false) }
    Surface(shape = form.panel,color = colors.surfaceContainer,
        onClick = { opened=true },modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp),horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(when (item.kind) {
                "confirm" -> icons.PendingActions
                "desktop" -> icons.Computer
                else -> Icons.AutoMirrored.Outlined.HelpOutline
            },null)
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (showOrigin) Text(item.byline,style = type.labelLarge)
                else if (item.failedRun) Text(tr("Failed"),style = type.labelLarge,color = colors.primary)
                Text(item.headline(computer),style = type.titleMedium)
                val summary=if (item.tool.isNotEmpty()) item.asked.lineSequence().firstOrNull().orEmpty() else when (item.kind) {
                    "confirm","input" -> item.detail.lineSequence().firstOrNull().orEmpty()
                    "ask" -> item.questions.firstOrNull()?.text.orEmpty()
                    else -> if (item.failedRun) item.detail.lineSequence().firstOrNull().orEmpty() else ""
                }
                if (summary.isNotBlank()) Text(summary,style=type.bodyMedium,maxLines=2,
                    overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Icon(icons.ChevronRight,tr("Open request"))
        }
    }
    if (opened) ReviewDialog(item,computer,why,enabled,{opened=false},tasks) { response ->
        opened=false
        reply(item,response)
    }
}

@Composable
private fun ReviewDialog(item:Review,computer:String,why:String,enabled:Boolean,dismiss:()->Unit,tasks:(()->Unit)?,
                         send:(Reply)->Unit) {
    val granted=why.isEmpty()
    var value by remember { mutableStateOf("") }
    val answers=remember { mutableStateMapOf<String,Choice>() }
    val active=item.kind in listOf("confirm","ask","input","select")
    // An approval's choices are the buttons themselves: one tap answers, and Deny is the way out.
    val direct=item.kind=="select" && item.approval
    val ready=enabled && granted && when(item.kind) {
        "input" -> value.validAnswer()
        "select" -> value in item.options
        "ask" -> item.questions.isNotEmpty() && item.questions.all { it.accepts(answers[it.id] ?: Choice()) }
        "confirm" -> true
        else -> false
    }
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = form.panel, color = colors.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().imePadding().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.byline,style = type.labelLarge,modifier = Modifier.weight(1f),color = colors.primary,maxLines = 2)
                    IconButton(dismiss) { Icon(icons.Close,tr("Close")) }
                }
                Column(Modifier.weight(1f,fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(item.headline(computer),style = type.titleLarge)
                    if (item.asked.isNotBlank()) SelectionContainer { Text(item.asked,style = type.bodyMedium) }
                    if (!granted && item.kind!="desktop") Text(why,color=colors.onSurfaceVariant,style=type.bodyMedium)
                    if (item.aboutModel) Text(tr("You change the model on your computer."),
                        color=colors.onSurfaceVariant,style=type.bodyMedium)
                    if (active) when(item.kind) {
                        "input" -> AnswerField(value,granted) { value=it }
                        "select" -> if (!direct) Options(item.options,false,setOf(value),granted) { value=it }
                        "ask" -> for (q in item.questions) {
                            val a=answers[q.id] ?: Choice()
                            Text(q.text,style = type.bodyLarge)
                            Options(q.options,q.multi,a.picks,granted) { label ->
                                answers[q.id]=a.copy(picks=when {
                                    label in a.picks -> a.picks-label
                                    q.multi -> a.picks+label
                                    else -> setOf(label)
                                })
                            }
                            AnswerField(a.text,granted) { answers[q.id]=a.copy(text=it) }
                        }
                    }
                }
                // The task itself, where Try again is, is on Tasks.
                if (item.failedRun && tasks!=null) Button({ dismiss();tasks() },Modifier.fillMaxWidth().heightIn(min=48.dp),
                    shape=form.action) { Text(tr("Open Tasks")) }
                if (direct) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (label in item.options) {
                        val press={ send(Reply.Text(label)) }
                        val wide=Modifier.fillMaxWidth().heightIn(min=48.dp)
                        if (label==item.options.firstOrNull { it!="Deny" }) Button(press,wide,enabled = enabled && granted,
                            shape = form.action) { Text(optionWord(label)) }
                        else OutlinedButton(press,wide,enabled = enabled && granted,shape = form.action) { Text(optionWord(label)) }
                    }
                }
                else if (active) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    if (item.kind=="confirm") {
                        OutlinedButton({send(Reply.Confirm(false))},enabled = enabled && granted,shape = form.action) { Text(tr("Deny")) }
                        Spacer(Modifier.width(12.dp))
                        Button({send(Reply.Confirm(true))},enabled = ready,shape = form.action) { Text(tr("Allow")) }
                    } else {
                        if (item.thread.isNotEmpty()) TextButton({send(Reply.Cancel)},enabled = enabled && granted) { Text(tr("Cancel request")) }
                        Button({ send(if (item.kind=="ask") Reply.Answers(answers.toMap()) else Reply.Text(value)) },
                            enabled = ready,shape = form.action) { Text(tr("Send")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnswerField(value:String,enabled:Boolean,change:(String)->Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),enabled = enabled,shape = form.action,maxLines = 6,
        isError = value.encodeToByteArray().size>12000,placeholder = { Text(tr("Your answer")) })
}

@Composable
private fun Options(labels:List<String>,multi:Boolean,selected:Set<String>,enabled:Boolean,choose:(String)->Unit) {
    Column {
        labels.forEach { label ->
            Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { choose(label) }.heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
                if (multi) Checkbox(label in selected,null,enabled = enabled)
                else RadioButton(label in selected,null,enabled = enabled)
                Text(label,style = type.bodyMedium,color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
            }
        }
    }
}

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

data class Review(val id:String,val thread:String,val origin:String,val kind:String,val title:String,
                  val detail:String,val options:List<String>,val questions:List<Question>)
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

@Composable
fun ReviewPane(items:List<Review>,threads:List<ThreadItem>,granted:Boolean,enabled:Boolean,
               open:(ThreadItem)->Unit,reply:(Review,Reply)->Unit,questions:Int=0,tasks:()->Unit={}) {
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
            Panel { Item(icons.Checklist,tr("Task questions"),trf("%d waiting for an answer",questions),tasks) }
        }
        if (!granted) item { AccessHint() }
        if (items.isEmpty() && threads.isEmpty() && questions==0) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 56.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icons.DoneAll,null,Modifier.size(38.dp),tint = colors.primary)
                Text(tr("You’re caught up"),style = type.titleLarge,modifier = Modifier.padding(top = 12.dp))
            }
        }
        for ((origin,rows) in groups) {
            item { Section(origin.ifBlank { tr("Requests") }+"  ·  "+rows.size) }
            items(rows,key = {it.id}) { item ->
                Box(Modifier.animateItem()) { ReviewCard(item,granted,enabled,reply,showOrigin=false) }
            }
        }
        if (threads.isNotEmpty()) item { Text(tr("In threads"),style = type.titleMedium,modifier = Modifier.padding(top = 10.dp)) }
        items(threads,key = {it.id}) { thread ->
            Panel(Modifier.animateItem()) { Item(icons.Forum,thread.title,thread.model,{open(thread)}) }
        }
    }
}

@Composable
internal fun AccessHint() {
    Text(tr("To reply here, open Super + K → Phone → Access → Tools on your desktop and turn on Ryoni approvals."),
        color = colors.onSurfaceVariant,style = type.bodyMedium)
}

@Composable
fun ReviewCard(item:Review,granted:Boolean,enabled:Boolean,reply:(Review,Reply)->Unit,showOrigin:Boolean=true) = key(item.id) {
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
                if (showOrigin) Text(item.origin,style = type.labelLarge)
                Text(item.title,style = type.titleMedium)
                val summary=when (item.kind) {
                    "confirm","input" -> item.detail.lineSequence().firstOrNull().orEmpty()
                    "ask" -> item.questions.firstOrNull()?.text.orEmpty()
                    else -> ""
                }
                if (summary.isNotBlank()) Text(summary,style=type.bodyMedium,maxLines=2,
                    overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Icon(icons.ChevronRight,tr("Open request"))
        }
    }
    if (opened) ReviewDialog(item,granted,enabled,{opened=false}) { response ->
        opened=false
        reply(item,response)
    }
}

@Composable
private fun ReviewDialog(item:Review,granted:Boolean,enabled:Boolean,dismiss:()->Unit,send:(Reply)->Unit) {
    var value by remember { mutableStateOf("") }
    val answers=remember { mutableStateMapOf<String,Choice>() }
    val active=granted && item.kind in listOf("confirm","ask","input","select")
    val ready=enabled && when(item.kind) {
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
                    Text(item.origin,style = type.labelLarge,modifier = Modifier.weight(1f),color = colors.primary,maxLines = 2)
                    IconButton(dismiss) { Icon(icons.Close,tr("Close")) }
                }
                Column(Modifier.weight(1f,fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(item.title,style = type.titleLarge)
                    if (item.detail.isNotBlank()) SelectionContainer { Text(item.detail,style = type.bodyMedium) }
                    if (!granted && item.kind!="desktop") AccessHint()
                    if (active) when(item.kind) {
                        "input" -> AnswerField(value) { value=it }
                        "select" -> Options(item.options,false,setOf(value)) { value=it }
                        "ask" -> for (q in item.questions) {
                            val a=answers[q.id] ?: Choice()
                            Text(q.text,style = type.bodyLarge)
                            Options(q.options,q.multi,a.picks) { label ->
                                answers[q.id]=a.copy(picks=when {
                                    label in a.picks -> a.picks-label
                                    q.multi -> a.picks+label
                                    else -> setOf(label)
                                })
                            }
                            AnswerField(a.text) { answers[q.id]=a.copy(text=it) }
                        }
                    }
                }
                if (active) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    if (item.kind=="confirm") {
                        OutlinedButton({send(Reply.Confirm(false))},enabled = enabled,shape = form.action) { Text(tr("Deny")) }
                        Spacer(Modifier.width(12.dp))
                        Button({send(Reply.Confirm(true))},enabled = ready,shape = form.action) { Text(tr("Allow")) }
                    } else {
                        if (item.thread.isNotEmpty()) TextButton({send(Reply.Cancel)},enabled = enabled) { Text(tr("Cancel request")) }
                        Button({ send(if (item.kind=="ask") Reply.Answers(answers.toMap()) else Reply.Text(value)) },
                            enabled = ready,shape = form.action) { Text(tr("Send")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnswerField(value:String,change:(String)->Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),shape = form.action,maxLines = 6,
        isError = value.encodeToByteArray().size>12000,placeholder = { Text(tr("Your answer")) })
}

@Composable
private fun Options(labels:List<String>,multi:Boolean,selected:Set<String>,choose:(String)->Unit) {
    Column {
        labels.forEach { label ->
            Row(Modifier.fillMaxWidth().clickable { choose(label) }.heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
                if (multi) Checkbox(label in selected,null) else RadioButton(label in selected,null)
                Text(label,style = type.bodyMedium)
            }
        }
    }
}

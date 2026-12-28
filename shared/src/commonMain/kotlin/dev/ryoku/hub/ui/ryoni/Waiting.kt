package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class JobFile(val name:String,val image:Boolean)

// A new thread or a task the phone still has to hand over. thread is set once the thread exists and the
// list has not heard of it yet, so its words have no thread row to stand under.
data class WaitingJob(val turn:PendingTurn,val project:String,val where:String,val task:Boolean=false,
                      val thread:String="",val choices:List<Pair<String,String>> = emptyList(),
                      val files:List<JobFile> = emptyList(),val peer:String="",
                      // Its computer does not answer, so there is no sending it now.
                      val away:Boolean=false)

// A message for a thread the list does not have. It stays a message: no way back to the New task page.
internal val WaitingJob.message get()=!task && thread.isNotEmpty()

internal fun WaitingJob.options()=pendingOptions(turn,back=!message).filterNot { away && it=="send" }

internal val PendingTurn.stuck get() = state==PendingState.Failed || state==PendingState.Unsure

internal fun WaitingJob.title():String = turn.text.trim().lineSequence().first().ifBlank { pendingFiles(turn) }

// The ones that need the person first, the rest in the order they were given.
internal fun List<WaitingJob>.shown(project:String,query:String):List<WaitingJob> = filter {
    val text=query.trim()
    (project.isEmpty() || ownKey(it.peer,it.project)==project) &&
        (text.isEmpty() || it.turn.text.contains(text,true) || it.where.contains(text,true))
}.sortedBy { !it.turn.stuck }

internal fun LazyListScope.waitingGroup(jobs:List<WaitingJob>,open:(WaitingJob)->Unit) {
    if (jobs.isEmpty()) return
    item(key="waiting",contentType="group") {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).semantics(mergeDescendants=true) { heading() },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Icon(icons.Outbox,null,Modifier.padding(start=1.dp).size(18.dp),tint=colors.onSurfaceVariant)
            Text(tr("Waiting to send"),style=type.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(jobs.size.toString(),style=type.labelMedium,color=colors.onSurfaceVariant)
        }
    }
    items(jobs,key={ "job/"+it.turn.id },contentType={ "job" }) { WaitingRow(it,open) }
}

// The new threads somebody began and left: without a row, words taken back to be edited seem gone.
internal fun LazyListScope.begunRows(rows:List<BegunThread>,open:(String)->Unit) =
    items(rows,key={ "begun/"+it.peer },contentType={ "job" }) { row ->
        PhoneRow({ open(row.peer) },{ Icon(icons.Edit,null,tint=colors.primary) }) {
            Text(row.title.ifBlank { tr("New thread") },style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(listOf(tr("Draft"),tr("New thread"),row.where).filter { it.isNotEmpty() }.joinToString(" · "),
                style=type.bodyMedium,color=colors.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }

@Composable
private fun WaitingRow(job:WaitingJob,open:(WaitingJob)->Unit) {
    val stuck=job.turn.stuck
    PhoneRow({ open(job) },{
        when {
            job.turn.state==PendingState.Sending -> CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
            stuck -> Icon(icons.ErrorOutline,null,tint=colors.primary)
            else -> Icon(icons.Schedule,null,tint=colors.onSurfaceVariant)
        }
    }) {
        Text(job.title(),style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
        Text(job.where,style=type.bodyMedium,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(pendingLine(job.turn),style=type.bodyMedium,maxLines=if (stuck) 3 else 1,overflow=TextOverflow.Ellipsis,
            color=if (stuck) colors.primary else colors.onSurfaceVariant)
    }
}

// A row for something only this phone has.
@Composable
private fun PhoneRow(open:()->Unit,mark:@Composable ()->Unit,words:@Composable ColumnScope.()->Unit) {
    Surface(onClick=open,shape=form.panel,
        color=if (form.style==Design.Material) colors.surfaceContainer else colors.surface,
        border=if (form.style==Design.Fluent) BorderStroke(1.dp,colors.outlineVariant) else null,
        modifier=Modifier.fillMaxWidth().padding(bottom=4.dp)) {
        Row(Modifier.heightIn(min=64.dp).padding(start=16.dp,end=14.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(24.dp),contentAlignment=Alignment.Center) { mark() }
            Column(Modifier.weight(1f).padding(horizontal=12.dp,vertical=10.dp),
                verticalArrangement=Arrangement.spacedBy(3.dp),content=words)
            Icon(icons.ChevronRight,null,Modifier.size(20.dp),tint=colors.onSurfaceVariant)
        }
    }
}

// One waiting job in full, with the moves its state allows. asking says whether "Remove it?" is up.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaitingSheet(job:WaitingJob,dismiss:()->Unit,asking:(Boolean)->Unit={},editing:(Boolean)->Unit={},save:(String)->Unit={},trouble:String?=null,act:(String)->Unit) {
    // A task has no page of its own to go back to, so its words are changed here.
    var words by rememberSaveable(job.turn.id) { mutableStateOf<String?>(null) }
    var removing by remember(job.turn.id) { mutableStateOf(false) }
    LaunchedEffect(removing) { asking(removing) }
    LaunchedEffect(words) { editing(words != null) }
    ModalBottomSheet(dismiss,shape=form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal=20.dp)
            .padding(bottom=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(when { job.task -> tr("New task"); job.message -> job.where; else -> tr("New thread") },style=type.titleLarge)
            Text(pendingLine(job.turn),style=type.labelLarge,
                color=if (job.turn.stuck) colors.primary else colors.onSurfaceVariant)
            if (job.turn.state==PendingState.Unsure) Text(pendingDoubt(job.turn),style=type.bodyMedium,
                color=colors.onSurfaceVariant)
            words?.let { typed ->
                OutlinedTextField(typed,{ if (it.length<=4000) words=it },Modifier.fillMaxWidth(),minLines=3,maxLines=7,shape=form.panel,
                    label={ Text(tr("Task")) })
                if (!trouble.isNullOrEmpty()) Text(trouble,style=type.bodyMedium,color=colors.primary)
                Action(tr("Save"),icons.Check,enabled=typed.isNotBlank()) { save(typed.trim()) }
                return@Column
            }
            if (job.turn.text.isNotBlank()) SelectionContainer { Text(job.turn.text,style=type.bodyLarge) }
            for (file in job.files) Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Icon(if (file.image) icons.Image else icons.AttachFile,null,Modifier.size(18.dp),tint=colors.onSurfaceVariant)
                Text(file.name,style=type.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            if (job.choices.isNotEmpty()) Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                for ((label,value) in job.choices) Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(label,Modifier.width(80.dp),style=type.bodyMedium,color=colors.onSurfaceVariant)
                    Text(value,Modifier.weight(1f),style=type.bodyMedium)
                }
            }
            job.options().forEachIndexed { position,option ->
                val (label,icon)=when (option) {
                    "send" -> tr("Send now") to icons.ArrowUpward
                    "again" -> tr("Send again") to icons.Refresh
                    "edit" -> tr("Edit") to icons.Edit
                    "copy" -> tr("Copy") to icons.ContentCopy
                    else -> tr("Remove") to icons.Delete
                }
                Action(label,icon,filled=position==0) {
                    // Words or a file that are nowhere but here are asked about before they go.
                    if (option=="remove" && (job.turn.text.isNotBlank() || job.turn.files>0)) removing=true
                    else if (option=="edit" && job.task) words=job.turn.text
                    else act(option)
                }
            }
        }
    }
    if (removing) Confirm(tr("Remove it?"),tr("Its words and files are only on this phone."),tr("Remove"),
        { removing=false }) { act("remove") }
}

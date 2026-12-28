package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// A time to wake a thread. until is epoch milliseconds, and 0 leaves the hour to the desktop, which
// every version of it knows how to count with its own clock.
data class SnoozeChoice(val label:String,val until:Long)

// What a thread's menu needs beyond the thread itself.
data class ThreadMoves(val version:Int=1,val reviews:Boolean=false,val snoozes:()->List<SnoozeChoice> = {emptyList()})

// One list for a row's menu and the thread page's, in one order. A desktop below version 2 cannot
// change access or delete, so those are not offered at all.
internal fun ThreadItem.moves(version:Int):List<String> {
    val organize=organizeActions()
    return listOf("rename","access","settle","reopen","snooze","wake","delete").filter {
        when (it) {
            "rename" -> true
            "access","delete" -> version>=2
            else -> it in organize
        }
    }
}

// What "Try again" sends after a turn that broke, by the desktop's own rule: the words nothing
// answered go once more, or "Continue" when part of the work is there. The engine's "retry" only
// cuts an automatic wait short and does nothing for a broken turn. A cut off text is not the words,
// nor is one the computer headed with "▧ name" for a picture: the chat still holds that turn.
internal fun Transcript.again():String? {
    if (busy || progress.error.isEmpty()) return null
    val last=turns.lastOrNull() ?: return null
    val words=last.mine && last.text.isNotBlank() && last.text.length<=24000 && !last.text.startsWith("▧ ")
    return if (words) last.text else "Continue"
}

// Worth shortening: more than seven tenths of what the model can hold is in use.
internal fun ProgressInfo.filling() = limit>0 && used*10>limit*7

// The page knows of a running turn and of its requests before the list's row does.
internal fun ThreadItem.asOpen(busy:Boolean,asked:Boolean) =
    if ((busy || asked) && state!="attention" && state!="snoozed") copy(state=if (asked) "attention" else "working")
    else this

// The desktop changes nothing about a thread whose turn is still open.
internal fun ThreadItem.holds(move:String) =
    (state=="working" || state=="attention") && move in listOf("rename","access","delete")

@Composable
internal fun ThreadMoveItems(entry:ThreadItem,version:Int,enabled:(String)->Boolean,why:(String)->String,
                             close:()->Unit,pick:(String)->Unit) {
    val moves=entry.moves(version)
    for (move in moves) {
        val name=when (move) {
            "rename" -> tr("Rename")
            "access" -> tr("Access")
            "settle" -> tr("Settle")
            "reopen" -> tr("Reopen")
            "snooze" -> tr("Snooze")
            "wake" -> tr("Wake now")
            else -> tr("Delete")
        }
        val reason=why(move)
        MenuWhy(reason,name,close) {
            DropdownMenuItem({Text(name)},{pick(move)},enabled=reason.isEmpty() && !entry.holds(move) && enabled(move),
                leadingIcon={Icon(when (move) {
                    "rename" -> icons.Edit
                    "access" -> icons.Lock
                    "settle" -> icons.CheckCircle
                    "reopen" -> icons.Restore
                    "snooze" -> icons.Schedule
                    "wake" -> icons.Alarm
                    else -> icons.Delete
                },null)})
        }
    }
    if (moves.any(entry::holds)) Text(if (version>=2) tr("Rename, access and delete wait until this turn ends.")
        else tr("Rename waits until this turn ends."),
        Modifier.padding(horizontal=16.dp,vertical=8.dp).widthIn(max=240.dp),
        style=type.bodySmall,color=colors.onSurfaceVariant)
}

// A menu's off entry says why when tapped, and the menu closes so the sentence can be read.
@Composable
internal fun MenuWhy(why:String,label:String,close:()->Unit,content:@Composable ()->Unit) {
    val say=LocalSay.current
    CompositionLocalProvider(LocalSay provides { close();say(it) }) { WhyOff(why,label,content) }
}

// Answers with the pick a menu calls. A move with something left to say opens its own small dialog
// first; the rest go straight out.
@Composable
internal fun threadMovePicker(moves:(ThreadItem)->ThreadMoves,act:(ThreadItem,ThreadAction)->Unit):(ThreadItem,String)->Unit {
    var asked by remember { mutableStateOf<Pair<ThreadItem,String>?>(null) }
    var times by remember { mutableStateOf(emptyList<SnoozeChoice>()) }
    asked?.let { (entry,move) ->
        fun done(action:ThreadAction) { asked=null; act(entry,action) }
        val close={ asked=null }
        when (move) {
            "rename" -> RenameThread(entry.title,close) { done(ThreadAction("rename",it)) }
            "access" -> ThreadAccess(entry,moves(entry).reviews,close) { done(ThreadAction("access",it.id.ifEmpty { "default" })) }
            else -> SnoozeThread(times,close) { done(ThreadAction("snooze",if (it>0L) it.toString() else "")) }
        }
    }
    return { entry,move ->
        if (move=="snooze") times=moves(entry).snoozes()
        if (move=="rename" || move=="access" || (move=="snooze" && times.size>1)) asked=entry to move
        else act(entry,ThreadAction(move))
    }
}

// The desktop keeps 120 characters. A longer name is said to be too long, not cut off while it is typed.
internal fun renameFault(name:String):String =
    if (name.trim().length>120) trf("Use up to %d characters.",120) else ""

@Composable
private fun RenameThread(title:String,close:()->Unit,save:(String)->Unit) {
    var name by remember { mutableStateOf(TextFieldValue(title,TextRange(0,title.length))) }
    val focus=remember { FocusRequester() }
    AlertDialog(close,title={Text(tr("Rename thread"))},shape=form.shape(form.dialog),
        text={
            val fault=renameFault(name.text)
            OutlinedTextField(name,{if (it.text.length<=1000) name=it},Modifier.focusRequester(focus),
                singleLine=true,shape=form.panel,isError=fault.isNotEmpty(),
                supportingText=if (fault.isEmpty()) null else ({Text(fault)}))
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        dismissButton={TextButton(close) {Text(tr("Cancel"))}},
        confirmButton={Button({save(name.text.trim())},enabled=name.text.isNotBlank() && renameFault(name.text).isEmpty(),shape=form.action) {Text(tr("Save"))}})
}

// An existing thread on the default follows its engine's setting on the computer. The phone is not told
// it, so no level is guessed.
internal fun threadAccessNote(access:Access) = if (access==Access.Default)
    tr("Uses the access set in Ryoni. It may run commands without asking.") else accessNote(access)

@Composable
private fun ThreadAccess(entry:ThreadItem,reviews:Boolean,close:()->Unit,save:(Access)->Unit) {
    val now=Access.entries.firstOrNull { it.id==entry.permission } ?: Access.Default
    var chosen by remember { mutableStateOf(now) }
    var sure by remember { mutableStateOf(false) }
    if (sure) AlertDialog(close,title={Text(trf("Change access for %s?",entry.title))},shape=form.shape(form.dialog),
        text={Text(tr("This chat will be able to run commands and edit files without asking you first."))},
        dismissButton={TextButton(close) {Text(tr("Cancel"))}},
        confirmButton={Button({save(chosen)},shape=form.action) {Text(tr("Change access"))}})
    else AlertDialog(close,title={Text(tr("Access"))},shape=form.shape(form.dialog),
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                // The desktop takes no change of access, its own default included, without approvals.
                if (!reviews) AccessHint()
                for (access in Access.entries) Row(Modifier.fillMaxWidth().clip(form.panel)
                    .selectable(chosen==access,enabled=reviews,role=Role.RadioButton) { chosen=access }
                    .heightIn(min=48.dp).padding(vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    RadioButton(chosen==access,onClick=null,enabled=reviews)
                    Column(Modifier.weight(1f)) {
                        Text(accessTitle(access),style=type.titleSmall)
                        Text(threadAccessNote(access),style=type.bodySmall,color=colors.onSurfaceVariant)
                    }
                }
            }
        },
        dismissButton={TextButton(close) {Text(tr("Cancel"))}},
        confirmButton={Button({ if (chosen==Access.Full) sure=true else save(chosen) },
            enabled=reviews && chosen!=now,shape=form.action) {Text(tr("Save"))}})
}

@Composable
private fun SnoozeThread(times:List<SnoozeChoice>,close:()->Unit,choose:(Long)->Unit) {
    AlertDialog(close,title={Text(tr("Snooze"))},shape=form.shape(form.dialog),
        text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (time in times) Row(Modifier.fillMaxWidth().clip(form.panel)
                    .clickable(role=Role.Button) { choose(time.until) }.heightIn(min=48.dp).padding(horizontal=8.dp),
                    verticalAlignment=Alignment.CenterVertically) { Text(time.label,style=type.bodyLarge) }
            }
        },
        confirmButton={TextButton(close) {Text(tr("Cancel"))}})
}

// A delete asks nothing, so the way back stays on the page for a while. It stands clear of the fade
// the bottom bar draws over the page.
@Composable
fun DeletedNote(title:String,enabled:Boolean,undo:()->Unit,modifier:Modifier=Modifier) {
    Snackbar(modifier.padding(bottom=26.dp),shape=form.panel,action={
        TextButton(undo,enabled=enabled,colors=ButtonDefaults.textButtonColors(contentColor=colors.inversePrimary)) {
            Text(tr("Undo"))
        }
    }) { Text(trf("Deleted %s",title),maxLines=2,overflow=TextOverflow.Ellipsis) }
}

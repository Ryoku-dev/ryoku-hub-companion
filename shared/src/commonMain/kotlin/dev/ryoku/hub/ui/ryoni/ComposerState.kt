package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf

data class WorkStep(val name:String, val state:String)
data class PromptCommand(val name:String,val description:String)
data class QueuedMessage(val text:String,val kind:String)
data class ModelOption(val id:String,val name:String,val provider:String,val current:Boolean)
data class ProgressInfo(
    val model:String="",val effort:String="",val levels:List<String> = emptyList(),
    val used:Long=0,val limit:Long=0,val tools:List<WorkStep> = emptyList(),
    val plan:List<WorkStep> = emptyList(),val commands:List<PromptCommand> = emptyList(),
    val error:String=""
)
data class PromptMedia(val count:Int,val photo:()->Unit,val file:()->Unit,val dictate:(()->Unit)?)
data class ThreadAction(val name:String,val text:String="",val queue:String="")
data class ThreadEditor(
    val draft:String,val edit:(String)->Unit,val media:PromptMedia,val pending:Boolean,
    val action:(ThreadAction)->Unit,val models:List<ModelOption>?,val loadModels:()->Unit,
    val copy:(String)->Unit,val share:(String)->Unit,val live:Boolean=true,
    val name:String="",val version:Int=1,
    // The sentence a tap on an off control says, empty while the computer answers.
    val off:String=""
) {
    fun allows(action:String)=deskAllows(action,live)
    fun whyNot(action:String)=if (allows(action)) "" else off
}

// What a computer that does not answer takes away. Typing, sending, starting a thread or a task, copying a reply,
// sharing it, opening a saved page and going back stay the phone's own, and every control keeps its
// place on the screen. A send goes into the outbox, so the phone answers for it while the PC is quiet.
private val pcOnly = setOf("stop","model","effort","access","rename","settle","snooze","wake","reopen","delete","compact",
    "organise","answer","older","queueEdit","approve")

fun deskAllows(action:String,live:Boolean):Boolean = live || action !in pcOnly

enum class PendingState { Waiting, Sending, Unsure, Failed, Sent }

// A turn the phone still owes its computer, or took back from it. note is the word the row's line
// needs: the computer's name, or the sentence it said back when it refused. Sent is a turn the computer
// accepted and has not shown on the page yet.
// held is a turn behind one that did not go: it cannot be sent until that one is dealt with.
data class PendingTurn(val id:String,val text:String,val files:Int,val state:PendingState,val note:String,
                       val held:Boolean=false,
                       // What stops a waiting turn when its computer is not simply away.
                       val wait:String="")

// The line under a waiting turn. A Sent one is what the computer took and has not written into the
// page yet, mostly the turn being answered, so it says nothing about waiting.
internal fun pendingLine(turn:PendingTurn):String = when (turn.state) {
    PendingState.Waiting -> turn.wait.ifEmpty { trf("Waiting for %s",turn.note) }
    PendingState.Sending -> tr("Sending…")
    PendingState.Unsure -> trf("%s may have this already",turn.note)
    PendingState.Failed -> if (turn.note.isBlank()) tr("Not sent") else trf("Not sent: %s",turn.note)
    PendingState.Sent -> tr("Sent")
}

// The ring turns only while something runs. A turn still waiting for its computer keeps a clock.
internal fun pendingRuns(state:PendingState,busy:Boolean) =
    state==PendingState.Sending || state==PendingState.Sent && busy

// What a turn's menu holds: only the moves that fit it, in the order the person reads them. A message
// whose thread the list does not have has no composer to come back to: back is false for it.
internal fun pendingOptions(turn:PendingTurn,back:Boolean=true):List<String> =
    listOf("send","edit","again","copy","remove").filter { fits(turn,it,back) }

private fun fits(turn:PendingTurn,option:String,back:Boolean):Boolean = when (option) {
    "send" -> turn.state==PendingState.Waiting && !turn.held
    "copy" -> turn.text.isNotBlank()
    // Once the computer has been asked about these words, putting them back in their place would edit
    // an answer that may already be on its way. The desk keeps that rule too.
    "edit" -> back && turn.state in listOf(PendingState.Waiting,PendingState.Failed)
    "again" -> turn.state in listOf(PendingState.Failed,PendingState.Unsure)
    "remove" -> turn.state!=PendingState.Sending && turn.state!=PendingState.Sent
    else -> true
}

// Said before the menu of a turn the computer may have run: sending it again could run it twice.
internal fun pendingDoubt(turn:PendingTurn):String =
    trf("%s may have done this. Sending again could do it twice.",turn.note)

// A turn with no words is a picture or a text file, so the row names what it carries instead.
internal fun pendingFiles(turn:PendingTurn):String =
    if (turn.files==1) tr("1 file") else trf("%d files",turn.files)

// What the send button does: while the computer is answering, a follow-up waits in its queue and steering
// rides along on the running turn. A picture only ever goes as its own send, so the phone can keep it.
internal fun sendVerb(busy:Boolean,steering:Boolean,files:Int):String =
    if (!busy || files>0) "send" else if (steering) "steer" else "queue"

// The mark on that button: while the computer is quiet every send waits on the phone, so it says so.
internal fun sendLook(verb:String,live:Boolean):String = if (live) verb else "later"

// A turn taken back into the composer comes before whatever was typed since it waited.
fun givenBack(draft:String,text:String):String {
    val back=text.trimEnd()
    if (back.isEmpty()) return draft
    return if (draft.isBlank()) back else back+"\n\n"+draft
}

internal fun String.quoteInDraft(quote:String):String {
    val cited=quote.trim().lines().joinToString("\n") { "> $it" }
    return listOf(trimEnd(),cited).filter { it.isNotBlank() }.joinToString("\n\n")+"\n\n"
}

internal fun ProgressInfo.suggestions(text:String):List<PromptCommand> {
    if (!text.startsWith('/') || text.any {it.isWhitespace()} || text.length>100) return emptyList()
    return commands.filter { it.name.startsWith(text.drop(1),true) }.take(6)
}

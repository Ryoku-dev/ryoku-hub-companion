package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.ui.*

// The words of a new thread that the computer has not written into it yet. While their order still
// waits, the thread's own row shows them, and it may go before the page is first drawn. A new thread had
// no turn of the person's before these.
internal fun ConversationMemory.opens(order:OutboxJob,jobs:List<OutboxJob>,thread:String) {
    val box=ownKey(order.peer,thread)
    val waiting=jobs.filter { it.peer==order.peer && it.thread==thread }
    if (waiting.isEmpty()) owed[box]=Owed().took(listOf(sentRow(order)),"")
    else sending[box]=waiting.map { it to "" }
}

private fun sentRow(order:OutboxJob) = PendingTurn(order.id,order.text,order.attachments.size,PendingState.Sent,"")

private fun newestOwn(chat:Transcript?) = chat?.let { it.turns.lastOrNull { turn -> turn.mine }?.id.orEmpty() }

// Said as Send is pressed. The page can be left before the order shows up in the queue.
internal fun ConversationMemory.sends(box:String,job:OutboxJob,chat:Transcript?) {
    sending[box]=sending[box].orEmpty()+(job to newestOwn(chat))
}

// The waiting messages of one thread as its page sees them now. One the computer took since the last
// look, on this page or while another was shown, becomes a row the page owes itself. True when there is
// a new one, so the page is worth reading again.
internal fun ConversationMemory.follow(box:String,held:List<OutboxJob>,chat:Transcript?,arrived:(String)->Boolean):Boolean {
    val newest=newestOwn(chat)
    val before=sending[box].orEmpty()
    // The turn noted while a message first waited stays with it: the computer cannot have written it yet.
    val noted=before.associate { (job,mark) -> job.id to mark }
    val (gone,unqueued)=before.filter { (job,_) -> held.none { it.id==job.id } }.partition { arrived(it.first.id) }
    sending[box]=held.map { it to (noted[it.id] ?: newest) }+unqueued
    if (gone.isEmpty()) return false
    owed[box]=(owed[box] ?: Owed()).took(gone.map { sentRow(it.first) },gone.first().second ?: newest.orEmpty())
    return true
}

// A waiting turn taken back to be changed. Its job file is gone, so the words are written at once, and
// the person is told that nothing is going to send them now.
internal suspend fun takeOut(desk:RyoniDesk,peer:String,id:String,take:()->Unit,say:(String)->Unit) {
    desk.remove(peer,id)
    take()
    desk.flush()
    say(tr("Back in the box. It will not send until you send it."))
}

// "Waiting for desktop" reads as away. A computer that answers and cannot take words says what stops them.
internal fun PendingTurn.waitingOn(link:DeskLink,name:String):PendingTurn =
    if (state!=PendingState.Waiting || link in listOf(DeskLink.Connecting,DeskLink.Live,DeskLink.Away)) this
    else copy(wait=deskNote(link,name,""))

// A sent note closes the task's sheet with nothing else to see, so it is said like an answer.
internal fun sentFromTask(state:String) = if (state=="ask") tr("Answer sent.") else tr("Note sent.")

// The quiet lines over a thread. A locked computer also says which switch lets the phone in.
internal fun threadNotice(link:DeskLink,name:String):String =
    listOf(deskNote(link,name,""),if (link==DeskLink.Locked) deskAdvice(link,name) else "")
        .filter(String::isNotBlank).joinToString("\n")

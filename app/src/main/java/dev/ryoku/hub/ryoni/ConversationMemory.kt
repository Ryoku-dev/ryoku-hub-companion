package dev.ryoku.hub.ryoni

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import dev.ryoku.hub.ui.NewChoice
import dev.ryoku.hub.ui.Transcript
import dev.ryoku.hub.ui.WorkTab
import dev.ryoku.hub.ui.ownKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Longer than the slowest rhythm of a page whose computer answers.
private const val unread=10_000L

// Projects, picked files and scroll places are kept by computer and id, see ownKey.
internal class ConversationMemory {
    val tab=mutableStateOf(WorkTab.Threads)
    val project=mutableStateOf("")
    val threadId=mutableStateOf<String?>(null)
    // The computer of the open thread and of the new thread page. Another one chosen on the Hub page
    // leaves both where they are.
    val threadPeer=mutableStateOf("")
    val taskPeer=mutableStateOf("")
    // The new thread page is open while this holds its choices; starting is the order it waits on.
    val task=mutableStateOf<NewChoice?>(null)
    val starting=mutableStateOf<OutboxJob?>(null)
    val media=mutableStateMapOf<String,List<Attachment>>()
    // Words a computer took and its page does not show yet, by thread, so another page and back keeps them.
    val owed=mutableStateMapOf<String,Owed>()
    // The waiting messages each thread's page last saw, with its newest own turn of then. See follow.
    val sending=mutableMapOf<String,List<Pair<OutboxJob,String?>>>()
    // A page left while nothing runs will never write them, so they are not carried along for ever.
    // Words taken a moment ago stay: that page may not have been read again since they went.
    fun left(box:String,chat:Transcript?,now:Long=System.currentTimeMillis()) {
        if (chat!=null && !chat.busy && now-(owed[box]?.at ?: 0L)>unread) owed.remove(box)
    }
    // What the disk holds of the picked files, by computer, once it has been read for that one.
    private val kept=mutableMapOf<String,Map<String,List<Attachment>>>()
    // Picked files go to disk as they change, so a killed app keeps them beside the words. The disk is
    // read once: after that this memory is the truth, and a file taken off stays off.
    suspend fun keepFiles(desk:RyoniDesk,peers:List<String>) {
        for (peer in peers) if (peer !in kept) {
            val saved=withContext(Dispatchers.Default) { desk.files(peer).mapValues { (_,files) -> files.map { it.pictured() } } }
            saved.forEach { (box,files) -> media.getOrPut(ownKey(peer,box)) { files } }
            kept[peer]=saved
        }
        snapshotFlow { media.toMap() }.collect { now ->
            for (peer in peers) {
                val own=now.filterKeys { it.startsWith("$peer/") }.mapKeys { it.key.removePrefix("$peer/") }
                if (own!=kept[peer]) { desk.keepFiles(peer,own);kept[peer]=own }
            }
        }
    }
    // A thread just made from the new thread page is about to open. The list behind it keeps the
    // filter the person chose: moving it to the thread's project hid every other one.
    fun madeThread() {
        tab.value=WorkTab.Threads
    }
    // A thread page holds words, requests and notes of the thread it shows. A notice names another one
    // past the page's own way of opening it, so it gets a page of its own.
    val page=mutableIntStateOf(0)
    fun noticed(peer:String,thread:String) {
        page.intValue++
        threadId.value=thread
        threadPeer.value=peer
        task.value=null
        starting.value=null
    }
    private val positions=mutableMapOf<String,LazyListState>()
    fun position(id:String) = positions.getOrPut(id) { LazyListState() }
}

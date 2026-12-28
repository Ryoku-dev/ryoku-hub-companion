package dev.ryoku.hub.ryoni

import android.content.Context
import android.content.SharedPreferences
import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.WorkTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// A message or task that had to wait and has gone out, kept until the person has been told.
internal data class Went(val id:String,val peer:String,val thread:String,val task:Boolean)

// Waiting is what the person saw: refused once, or older than a send takes. A send that goes straight
// out is its own news.
private const val waitedFor=15_000L
internal fun waited(job:OutboxJob,now:Long) =
    (job.kind==JobKind.Message || job.kind==JobKind.Task) && (job.tries>0 || now-job.created>waitedFor)

// What is left to tell: not what the thread on screen already shows, nor a computer that is gone. The
// Tasks page tells too: a task that left while the app was away only moves down its list.
internal fun unseen(rows:List<Went>,peers:Collection<String>,peer:String,thread:String?) =
    rows.filter { row -> row.peer in peers && (thread==null || row.peer!=peer || row.thread!=thread) }

// One line for all of it, or nothing.
internal fun wentLine(rows:List<Went>):String {
    val tasks=rows.count { it.task }
    val messages=rows.size-tasks
    fun said(n:Int,one:String,many:String) = if (n==1) tr(one) else trf(many,n)
    return when {
        messages>0 && tasks>0 -> trf("%1\$s and %2\$s sent",said(messages,"1 message","%d messages"),said(tasks,"1 task","%d tasks"))
        messages>0 -> said(messages,"1 message sent","%d messages sent")
        tasks>0 -> said(tasks,"1 task sent","%d tasks sent")
        else -> ""
    }
}

// Where the line leads: the one thread that took words, else the list of them, else the Tasks page.
internal fun wentTo(rows:List<Went>):Pair<WorkTab,Went?> {
    val messages=rows.filterNot { it.task }
    if (messages.isEmpty()) return WorkTab.Tasks to null
    return WorkTab.Threads to messages.first().takeIf { one -> messages.all { it.peer==one.peer && it.thread==one.thread } }
}

// On the disk, so what the background sent with the app closed is still told. Ids only, no words.
internal class WentLog(private val prefs:SharedPreferences) {
    private val held=MutableStateFlow(read())
    val rows:StateFlow<List<Went>> = held

    private fun read():List<Went> = prefs.getStringSet("went",null).orEmpty().mapNotNull { row ->
        val part=row.split('|')
        if (part.size!=4) null else Went(part[0],part[1],part[2],part[3]=="task")
    }

    fun add(job:OutboxJob) = change { it+Went(job.id,job.peer,job.thread,job.kind==JobKind.Task) }

    fun drop(told:Collection<Went>) { if (told.isNotEmpty()) change { it-told.toSet() } }

    // The sender and the screen both write, from their own threads.
    @Synchronized private fun change(next:(List<Went>)->List<Went>) {
        val rows=next(held.value)
        held.value=rows
        prefs.edit().putStringSet("went",rows.map {
            listOf(it.id,it.peer,it.thread,if (it.task) "task" else "message").joinToString("|")
        }.toSet()).apply()
    }
}

private var log:WentLog?=null

@Synchronized
internal fun wentLog(context:Context):WentLog =
    log ?: WentLog(context.applicationContext.getSharedPreferences("ryoni",0)).also { log=it }

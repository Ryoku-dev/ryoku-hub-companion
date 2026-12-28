package dev.ryoku.hub.ryoni

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.Snapshot
import dev.ryoku.hub.ui.ThreadItem
import org.json.JSONObject

// How far each thread had moved when this phone last looked: the open one follows its own page, one
// listed for the first time starts where it stands. 0 is one that took words from here and was not opened.
internal fun seenMarks(old:Map<String,Long>,threads:List<ThreadItem>,open:String,openAt:Long=0):Map<String,Long> =
    old+threads.associate { row ->
        row.id to if (row.id==open) maxOf(row.updated,openAt) else old[row.id] ?: row.updated
    }

// Quiet now, and further than the phone has seen it: it finished without being looked at.
internal fun ThreadItem.finishedSince(mark:Long?) = mark!=null && updated>mark && !failed && !stopped &&
    state !in listOf("attention","working","snoozed","settled")

// The marks of every computer, kept across starts. Only thread ids and times, no words.
internal class SeenThreads(private val prefs:SharedPreferences) {
    private val held=mutableStateMapOf<String,Map<String,Long>>()
    fun of(peer:String):Map<String,Long> = held[peer] ?: read(peer)
    private fun read(peer:String):Map<String,Long> {
        val box=runCatching { JSONObject(prefs.getString("seen/$peer",null) ?: "{}") }.getOrElse { JSONObject() }
        return box.keys().asSequence().associateWith { box.optLong(it) }
    }
    fun keep(peer:String,marks:Map<String,Long>) = Snapshot.withoutReadObservation {
        if (marks!=of(peer)) prefs.edit().putString("seen/$peer",JSONObject(marks).toString()).apply()
        held[peer]=marks
    }
    // Renamed or put away from here: the change is the person's own, not something that finished.
    fun forget(peer:String,thread:String) = keep(peer,of(peer)-thread)
}

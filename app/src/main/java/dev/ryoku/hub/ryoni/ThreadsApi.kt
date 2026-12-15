package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.*
import dev.ryoku.hub.link.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.json.JSONObject

private val handle = Regex("[0-9a-f]{32}")
internal fun String.ticket():String = also { require(handle.matches(it)) }

internal fun <T> JSONObject.rows(name:String, read:(JSONObject)->T):List<T> {
    val array = optJSONArray(name) ?: return emptyList()
    return List(array.length()) { read(array.getJSONObject(it)) }
}

private fun clock(at:Long):String {
    if (at<=0) return ""
    return Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
}
private fun age(at:Long):String {
    if (at<=0) return ""
    val min = (System.currentTimeMillis()-at).coerceAtLeast(0)/60000
    return when {
        min < 1 -> "now"
        min < 60 -> min.toString()+"m"
        min < 1440 -> (min/60).toString()+"h"
        min < 10080 -> (min/1440).toString()+"d"
        else -> Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d"))
    }
}

internal fun JSONObject.threadEntry() = ThreadItem(getString("id").ticket(),getString("title"),
    getString("project").also { if (it!="local") it.ticket() },optString("state"),optString("model"),
    optString("permission"),age(optLong("updated")))

internal fun JSONObject.workspace() = WorkIndex(
    rows("projects") { Project(it.getString("id").also { id -> if (id!="local") id.ticket() },
        it.getString("name"),it.optBoolean("local")) },
    rows("threads") { it.threadEntry() },
    rows("tasks") { WorkItem(it.getString("title"),it.optString("detail"),it.optString("bot"),it.optString("state")) }
)

internal fun JSONObject.transcript(thread:String):Transcript {
    require(getJSONObject("thread").getString("id")==thread)
    val queue=optJSONArray("queued")
    return Transcript(rows("messages") {
        Turn(it.getString("id").ticket(),it.optBoolean("mine"),it.getString("text"),clock(it.optLong("at")))
    },optBoolean("busy"),optString("status"),optString("stream"),optBoolean("more"),
        List(queue?.length() ?: 0) { queue!!.getString(it) },optBoolean("draft"))
}

internal fun Transcript.merge(older:Transcript):Transcript {
    val anchor = turns.firstOrNull()?.id ?: return this
    if (!more) return this
    val prior=older.turns.indexOfFirst { it.id==anchor }
    return if (prior<=0) this else copy(turns=older.turns.take(prior)+turns,more=older.more)
}

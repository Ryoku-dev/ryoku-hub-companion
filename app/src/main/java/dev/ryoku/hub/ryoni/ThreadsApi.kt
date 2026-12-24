package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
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
        min < 1 -> tr("now")
        min < 60 -> trf("%dm",min)
        min < 1440 -> trf("%dh",min/60)
        min < 10080 -> trf("%dd",min/1440)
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
    rows("tasks") { WorkItem(it.getString("title"),it.optString("detail"),it.optString("bot"),it.optString("state"),
        it.optString("id").also { key->if(key.isNotBlank()) key.ticket() },it.optBoolean("flow"),age(it.optLong("updated"))) }
)

internal fun WorkIndex.withThread(item:ThreadItem):WorkIndex {
    val position=threads.indexOfFirst { it.id==item.id }
    if (position<0) return copy(threads=listOf(item)+threads)
    if (threads[position]==item) return this
    return copy(threads=threads.toMutableList().apply { this[position]=item })
}

internal fun JSONObject.transcript(thread:String):Transcript {
    require(getJSONObject("thread").getString("id")==thread)
    val queue=optJSONArray("queued")
    return Transcript(rows("messages") {
        Turn(it.getString("id").ticket(),it.optBoolean("mine"),it.getString("text"),clock(it.optLong("at")),it.tools())
    },optBoolean("busy"),optString("status"),optString("stream"),optBoolean("more"),
        List(queue?.length() ?: 0) { queue!!.getString(it) },optBoolean("draft"),
        optJSONObject("progress")?.progress() ?: ProgressInfo(),
        rows("queue") { QueuedMessage(it.getString("text"),it.optString("type")) })
}

internal fun Transcript.merge(older:Transcript):Transcript {
    val anchor = turns.firstOrNull()?.id ?: return this
    if (!more) return this
    val prior=older.turns.indexOfFirst { it.id==anchor }
    return if (prior<=0) this else copy(turns=older.turns.take(prior)+turns,more=older.more)
}

private fun JSONObject.tools() = rows("tools") { WorkStep(it.getString("name"),it.getString("state")) }

private fun JSONObject.progress():ProgressInfo {
    val usage=optJSONObject("context")
    val levels=optJSONArray("levels")
    return ProgressInfo(optString("model"),optString("thinking"),
        List(levels?.length() ?: 0) { levels!!.getString(it) },
        usage?.optLong("contextTokens") ?: 0,usage?.optLong("contextLimit") ?: 0,tools(),
        rows("plan") { WorkStep(it.getString("text"),it.optString("state")) },
        rows("commands") { PromptCommand(it.getString("name"),it.optString("description")) },
        optString("error"))
}

internal fun JSONObject.models() = rows("models") {
    ModelOption(it.getString("id").ticket(),it.getString("name"),it.getString("provider"),it.optBoolean("current"))
}.distinctBy { it.id }

internal fun ThreadAction.body(files:List<Attachment> = emptyList()) = JSONObject().apply {
    put("action",if (name=="editQueue") "remove" else name)
    if (name=="model") put("model",text.ticket())
    else if (name in listOf("send","steer","queue")) {
        val prompt=files.withAttachments(text.trim())
        require(prompt.length<=24000)
        if (prompt.isNotEmpty()) put("text",prompt)
        val images=files.filter { it.data.isNotEmpty() }
        if (images.isNotEmpty()) {
            require(name=="send" && images.size<=2)
            put("images",org.json.JSONArray().apply {
                images.forEach { put(JSONObject().put("name",it.name).put("mimeType",it.mime).put("data",it.data)) }
            })
        }
    } else if (text.isNotEmpty()) put("text",text)
    if (queue.isNotBlank()) put("queue",queue)
}

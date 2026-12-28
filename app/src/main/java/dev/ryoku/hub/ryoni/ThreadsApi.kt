package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.*
import dev.ryoku.hub.link.*
import java.time.Instant
import java.time.LocalDate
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

// A message, or when the phone last wrote a page: the time of day for today, the date with it for anything older.
internal fun savedClock(at:Long):String {
    if (at<=0) return ""
    val moment=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    val day=if (moment.toLocalDate()==LocalDate.now()) "" else moment.format(DateTimeFormatter.ofPattern("MMM d"))+" "
    return day+moment.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
}
internal fun age(at:Long):String {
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

// The engine calls a thread "New conversation" until it has words, and a newer desktop sends nothing
// for that: neither is a name.
internal fun givenTitle(title:String) = if (title=="New conversation") "" else title

internal fun JSONObject.threadEntry() = ThreadItem(getString("id").ticket(),getString("title"),
    getString("project").also { if (it!="local") it.ticket() },optString("state"),optString("model"),
    optString("permission"),age(optLong("updated")),optLong("updated"),failed=optBoolean("failed"),
    stopped=optBoolean("stopped"))

internal fun JSONObject.workspace() = WorkIndex(
    rows("projects") { Project(it.getString("id").also { id -> if (id!="local") id.ticket() },
        it.getString("name"),it.optBoolean("local")) },
    rows("threads") { it.threadEntry() },
    rows("tasks") { WorkItem(it.getString("title"),it.optString("detail"),it.optString("bot"),it.optString("state"),
        it.optString("id").also { key->if(key.isNotBlank()) key.ticket() },it.optBoolean("flow"),age(it.optLong("updated")),
        updated=it.optLong("updated"),failed=it.optBoolean("failed")) }
)

internal fun JSONObject.transcript(thread:String):Transcript {
    require(getJSONObject("thread").getString("id")==thread)
    val queue=optJSONArray("queued")
    return Transcript(rows("messages") {
        Turn(it.getString("id").ticket(),it.optBoolean("mine"),it.getString("text"),savedClock(it.optLong("at")),it.tools(),it.optBoolean("stopped"))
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

// A POST that changes something may carry the job's request id: the same id from the same phone
// gives the first answer again, so a send whose answer was lost is not a send done twice. A desktop
// below version 2 refuses fields it has not met, so nothing new goes to it.
internal fun ThreadAction.body(files:List<Attachment> = emptyList(),request:String = "",version:Int = 1) = JSONObject().apply {
    put("action",if (name=="editQueue") "remove" else name)
    if (version >= dedupVersion && request.isNotEmpty()) put("request",request.ticket())
    if (name=="model") put("model",text.ticket())
    else if (name in listOf("send","steer","queue")) {
        val prompt=files.withAttachments(text.trim())
        require(prompt.length<=24000)
        if (prompt.isNotEmpty()) put("text",prompt)
        val images=files.filter { it.data.isNotEmpty() }
        if (images.isNotEmpty()) {
            require(name=="send" && images.size<=imageCount)
            put("images",org.json.JSONArray().apply {
                images.forEach { put(JSONObject().put("name",it.name).put("mimeType",it.mime).put("data",it.data)) }
            })
        }
    } else if (name=="access") {
        require(text in permissions)
        put("permission",text)
    } else if (name=="snooze" && version >= dedupVersion) {
        val until=text.toLongOrNull()?.takeIf { it>0L }
        if (until!=null) put("until",until)
    } else if (text.isNotEmpty()) put("text",text)
    if (queue.isNotBlank()) put("queue",queue)
}

internal fun JSONObject.desktopVersion() = optInt("version",1)

internal fun JSONObject.engines():List<EngineChoice> = rows("options") { row ->
    val levels=row.optJSONArray("efforts")
    // An engine with no list of models sends one row for its own choice: it goes by the engine's name.
    val engine=row.getString("engine")
    EngineChoice(row.getString("id").ticket(),engine,row.getString("model").let { if (it=="Default model") engine else it },
        row.optBoolean("default"),
        List(levels?.length() ?: 0) { levels!!.getString(it) },row.optString("effort"))
}

// What the computer gives a new thread when the phone names nothing. An older desktop says nothing.
internal fun JSONObject.threadDefault():ThreadDefault = optJSONObject("default").let {
    ThreadDefault(it?.optString("model").orEmpty().take(80),it?.optString("effort").orEmpty().take(effortLimit),
        it?.optString("access").orEmpty())
}

// A new thread takes the model, the effort and how much the phone may let Ryoni do. Old desktops
// only ever see the model.
internal fun newThreadBody(model:String,effort:String,permission:String,request:String,version:Int) = JSONObject().apply {
    if (model.isNotEmpty()) put("model",model.ticket())
    if (version >= dedupVersion) {
        if (effort.isNotEmpty()) {
            require(effort.length<=effortLimit)
            put("effort",effort)
        }
        if (permission.isNotEmpty()) {
            require(permission in permissions)
            put("permission",permission)
        }
        if (request.isNotEmpty()) put("request",request.ticket())
    }
}

// A task is one prompt for the desktop to run. It takes words, nothing else.
internal fun taskBody(job:OutboxJob,version:Int) = JSONObject().apply {
    put("action","create")
    val prompt=job.text.trim()
    require(prompt.isNotEmpty() && prompt.length<=taskLimit)
    put("text",prompt)
    if (version >= dedupVersion) put("request",job.id.ticket())
}

internal fun JSONObject.trash():List<TrashedThread> = rows("threads") {
    TrashedThread(it.getString("id").ticket(),givenTitle(it.getString("title")).ifBlank { tr("Conversation") }.take(200),
        it.optString("project"),it.optLong("deleted"))
}

internal fun restoreBody() = JSONObject().put("action","restore")

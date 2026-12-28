package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.validId
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.ChangeFile
import dev.ryoku.hub.ui.ChangePatch
import dev.ryoku.hub.ui.Changes
import org.json.JSONArray
import org.json.JSONObject

// The two read routes of one thread: the list of files, and the patch of one of them.
internal fun changesPath(thread:String, file:String=""):String =
    "ryoni/threads/"+thread.ticket()+"/changes"+if (file.isEmpty()) "" else "/"+file.ticket()

// A commit runs Git hooks, a drafted message waits on the model, and a push leaves the computer. The
// bridge waits 135 s for those, so the phone gives a change the same room instead of its plain 65 s.
internal const val changesWait = 140_000

internal fun changesRead(path:String, method:String):Boolean =
    method != "GET" && path.startsWith("ryoni/threads/") && path.endsWith("/changes")

// The desktop answers `{"repository":false}` for a folder with no project or no Git: no list at all.
internal fun JSONObject.changes():Changes? {
    if (!optBoolean("repository")) return null
    return Changes(optString("branch"),optInt("added"),optInt("removed"),optInt("unpushed"),optInt("more"),
        optInt("turn"),optBoolean("redo"),rows("files") { row ->
            ChangeFile(row.getString("id").ticket(),row.getString("path"),row.optString("from"),
                row.optString("status"),row.optInt("added"),row.optInt("removed"),row.optBoolean("binary"),
                row.optBoolean("truncated"),row.optBoolean("secret"))
        },optJSONArray("turnFiles")?.let { names -> List(minOf(names.length(),60)) { names.getString(it) } },
        optInt("turnKept"))
}

// A file that looks like a key answers with its name and no patch.
internal fun JSONObject.changePatch():ChangePatch =
    ChangePatch(optString("patch"),optBoolean("binary"),optBoolean("truncated"),optBoolean("secret"))

// What an answer says in one quiet line. A drafted message is not news, so it brings no words with it.
internal fun JSONObject.changeNote(action:String):String = when (action) {
    "commit" -> optString("commit").substringBefore(' ').takeIf(String::isNotBlank)
        ?.let { trf("Committed %s",it) }.orEmpty()
    "push" -> optString("pushed").takeIf(String::isNotBlank)?.let { trf("Pushed to %s",it) }.orEmpty()
    else -> ""
}

private val changeActions=setOf("message","commit","push","undo","redo")
private val wholeTurn=setOf("push","undo","redo")

// An action goes out now with its own request id, so a lost answer is not the same commit twice. Files
// are named by the ids the list gave, and nothing of this is kept for later.
internal fun changeBody(action:String, files:List<String>, message:String, request:String):JSONObject {
    require(action in changeActions)
    require(request.matches(validId)) { "Every change asks with its own id." }
    require(action in wholeTurn || files.isNotEmpty()) { "Choose at least one file." }
    require(action!="commit" || message.length in 1..4000) { "Write a commit message of up to 4,000 characters." }
    return JSONObject().apply {
        put("action",action)
        if (files.isNotEmpty()) put("files",JSONArray().apply { files.forEach { put(it.ticket()) } })
        if (message.isNotEmpty()) put("message",message)
        put("request",request.ticket())
    }
}

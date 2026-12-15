package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.*
import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.labels():List<String> {
    val labels=optJSONArray("options") ?: return emptyList()
    return List(labels.length()) { labels.getString(it) }
}

internal fun JSONObject.reviews(thread:String = "") = rows("reviews") { item ->
    require(item.optString("thread")==thread)
    Review(item.getString("id").ticket(),thread,item.getString("origin"),item.getString("kind"),
        item.getString("title"),item.optString("detail"),item.labels(),item.rows("questions") {
            Question(it.getString("id").ticket(),it.getString("question"),it.labels(),it.optBoolean("multi"))
        })
}

internal fun Review.payload(reply:Reply) = JSONObject().apply {
    if (thread.isNotEmpty()) put("thread",thread.ticket())
    require(kind!="desktop")
    when (reply) {
        is Reply.Confirm -> { require(kind=="confirm"); put("allow",reply.allow) }
        is Reply.Text -> {
            require((kind=="select" && reply.value in options) || (kind=="input" && reply.value.validAnswer()))
            put("value",reply.value)
        }
        is Reply.Answers -> {
            require(kind=="ask" && questions.isNotEmpty())
            put("answers",JSONArray().apply {
                for (q in questions) {
                    val a=reply.values.getValue(q.id)
                    require(q.accepts(a))
                    put(JSONObject().put("id",q.id.ticket()).put("selectedOptions",JSONArray(a.picks))
                        .apply { if (a.text.isNotBlank()) put("customInput",a.text) })
                }
            })
        }
        Reply.Cancel -> { require(thread.isNotEmpty()); put("cancelled",true) }
    }
}

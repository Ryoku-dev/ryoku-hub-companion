package dev.ryoku.hub

import dev.ryoku.hub.ui.Exchange
import org.json.JSONArray
import org.json.JSONObject

internal object Transfers {
    const val limit = 24
    private val download = Regex("content://media/external(?:_primary)?/downloads/[0-9]+")

    fun encode(files: List<Exchange>): String = JSONArray().apply {
        files.take(limit).forEach { put(JSONObject().put("name",it.name).put("uri",it.uri)) }
    }.toString()

    fun decode(value: String?): List<Exchange> {
        val data = value?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until minOf(data.length(),limit)).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val uri = if (item.has("uri")) item.optString("uri") else null
            if (uri != null && !download.matches(uri)) return@mapNotNull null
            Exchange(name,uri)
        }
    }
}

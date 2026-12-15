package dev.ryoku.hub

import dev.ryoku.hub.ui.Exchange
import dev.ryoku.hub.link.validId
import dev.ryoku.hub.ui.isApkName
import org.json.JSONArray
import org.json.JSONObject

internal object Transfers {
    const val limit = 24
    private val download = Regex("content://media/external(?:_primary)?/downloads/[0-9]+")

    fun installable(file: Exchange) = file.name.isApkName() && validId.matches(file.downloadId.orEmpty()) &&
        download.matches(file.uri.orEmpty())

    fun encode(files: List<Exchange>): String = JSONArray().apply {
        files.take(limit).forEach { put(JSONObject().put("name",it.name).put("uri",it.uri).put("download",it.downloadId)) }
    }.toString()

    fun decode(value: String?): List<Exchange> {
        val data = value?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until minOf(data.length(),limit)).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val uri = if (item.has("uri")) item.optString("uri") else null
            if (uri != null && !download.matches(uri)) return@mapNotNull null
            val id = item.optString("download").takeIf { uri != null && validId.matches(it) }
            Exchange(name,uri,id)
        }
    }
}

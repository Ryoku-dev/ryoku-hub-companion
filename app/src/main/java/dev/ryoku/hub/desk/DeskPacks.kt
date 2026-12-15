package dev.ryoku.hub.desk

import dev.ryoku.hub.ui.*
import org.json.JSONArray
import org.json.JSONObject

private const val format = "ryoku.desk/1"
private val fields = setOf("format","name","shortcuts","style","accent","dark")
private val desktop = Regex("app:[^/\\\\\\p{C}]{1,240}\\.desktop")
private val phone = Regex("phone:[a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+")
private val command = Regex("cmd:[0-9a-f]{32}")

internal fun DeskPack.encode(local: Boolean = false): String = JSONObject().apply {
    put("format", format)
    put("name", name)
    put("style", style?.name)
    put("accent", accent)
    put("dark", dark)
    put("shortcuts", JSONArray(pins.filter { local || it.startsWith("tool:") || it.startsWith("app:") }))
}.toString(2)

internal fun decodePack(text: String, local: Boolean = false): DeskPack {
    val json = JSONObject(text)
    require(json.keys().asSequence().all { it in fields } && json.getString("format") == format)
    val name = json.getString("name").trim()
    require(name.length in 1..48 && !name.any { it.isISOControl() })
    val style = if (json.has("style")) Design.valueOf(json.getString("style")) else null
    val accent = if (json.has("accent")) json.getString("accent").also { require(it.matches(Regex("#[0-9a-fA-F]{6}"))) } else null
    val dark = if (json.has("dark")) json.get("dark") as Boolean else null
    val shortcuts = json.getJSONArray("shortcuts")
    require(shortcuts.length() <= 32)
    val pins = List(shortcuts.length()) { i ->
        val key = shortcuts.getString(i)
        require(deskTools.any { it.key == key } || desktop.matches(key) && !key.startsWith("app:-") ||
            local && (phone.matches(key) || command.matches(key)))
        key
    }
    require(pins.distinct().size == pins.size)
    return DeskPack(name, pins, style, accent, dark)
}

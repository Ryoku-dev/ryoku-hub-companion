package dev.ryoku.hub.kit

import dev.ryoku.hub.link.Bridge
import dev.ryoku.hub.link.MAX_FILE
import dev.ryoku.hub.link.safeName
import dev.ryoku.hub.ui.*
import org.json.JSONObject

private val handle = Regex("[0-9a-f]{32}")

internal fun JSONObject.downloads(): List<Download> {
    val entries = getJSONArray("downloads")
    return List(entries.length()) { i ->
        val item = entries.getJSONObject(i)
        val id = item.getString("id").also { require(handle.matches(it)) }
        val state = item.getString("state")
        val file = if (state != "done") null else item.optJSONObject("file")?.let { offer ->
            val key = offer.optString("id")
            val name = offer.optString("name")
            val size = offer.optLong("size",-1)
            if (key != id && handle.matches(key) && size in 0..MAX_FILE && name == safeName(name))
                Incoming(key,name,size)
            else null
        }
        Download(id,item.getString("name"),state,item.optLong("size").coerceAtLeast(0),
            item.optLong("done").coerceAtLeast(0), item.optLong("speed").coerceAtLeast(0),file)
    }
}

private fun JSONObject.bot() = Bot(getString("id").also { require(handle.matches(it)) },
    getString("name"),optString("portrait"),getString("state"),optString("status"),
    getString("thread").also { require(handle.matches(it)) },optString("blocked"),optString("permission"),
    optBoolean("paused"),optBoolean("active"),optBoolean("manager"),optBoolean("hasChat"),optInt("queued"))

internal fun JSONObject.bots(): List<Bot> {
    val entries = getJSONArray("bots")
    return List(entries.length()) { entries.getJSONObject(it).bot() }
}

internal fun JSONObject.conversation(): Pair<Bot,List<BotLine>> {
    val lines = getJSONArray("messages")
    return getJSONObject("bot").bot() to List(lines.length()) { i ->
        val row = lines.getJSONObject(i)
        BotLine(row.optBoolean("mine"),row.getString("text"))
    }
}

internal fun KitState.queue(next: List<Download>): KitState {
    val speed = next.sumOf { it.speed }
    val history = if (speed == 0L && next.none { it.state == "active" }) emptyList()
        else (rates + speed).takeLast(40)
    return copy(jobs = next, rates = history)
}

internal suspend fun Bridge.readKit(tab: KitTab, id: String?): KitState.() -> KitState {
    if (tab == KitTab.Downloads) {
        val downloads = json("kit/downloads").downloads()
        return { queue(downloads) }
    }
    if (id == null) {
        val fleet = json("kit/bots").bots()
        return { copy(bots = fleet) }
    }
    require(handle.matches(id))
    val (current, lines) = json("kit/bots/$id").conversation()
    require(current.id == id)
    return { copy(bot = current, messages = lines) }
}

internal suspend fun Bridge.submitKit(event: KitEvent, state: KitState) {
    when (event) {
        KitEvent.Queue -> json("kit/downloads", JSONObject().put("url",state.url.trim()))
        is KitEvent.Pause -> {
            val job = event.job
            require(handle.matches(job.id))
            json("kit/downloads/${job.id}",JSONObject().put("action",if (job.state == "paused") "resume" else "pause"))
        }
        KitEvent.Send -> {
            val bot = requireNotNull(state.bot)
            require(handle.matches(bot.id) && handle.matches(bot.thread) && bot.blocked.isBlank())
            json("kit/bots/${bot.id}",JSONObject().put("thread",bot.thread).put("text",state.draft.trim()))
        }
        else -> error("Unsupported Kit action")
    }
}

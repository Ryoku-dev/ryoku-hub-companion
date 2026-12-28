package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.runtime.*
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.*
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.text.NumberFormat

private fun JSONObject.cost()=String.format(Locale.US,"$%.2f",optDouble("cost",0.0))

internal fun JSONObject.summary():UsageSummary {
    val usage=getJSONObject("usage")
    val totals=usage.getJSONObject("totals")
    val date=DateTimeFormatter.ofPattern("MMM d")
    val decimal=NumberFormat.getNumberInstance().apply {maximumFractionDigits=2}
    fun stamp(at:Long)=if (at<=0) "" else Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
    fun work(name:String)=rows(name) {
        // The same word the task board has for the stage the computer names.
        val state=WorkItem("","","",it.optString("state"),failed=it.optBoolean("failed")).status
        WorkSummary(it.optString("title"),listOf(it.optString("bot"),state)
            .filter { part->part.isNotEmpty() }.joinToString(" · "),stamp(it.optLong("at")),it.optBoolean("failed"),
            bot=it.optString("bot"))
    }
    return UsageSummary(usage.optInt("days"),usage.optInt("conversations"),totals.optLong("tokens"),totals.optLong("input"),
        totals.optLong("output"),totals.optLong("cacheRead"),totals.optLong("cacheWrite"),totals.optLong("calls"),
        totals.cost(),usage.optBoolean("limited"),usage.rows("daily") {
            val raw=it.optString("date")
            UsageDay(runCatching {LocalDate.parse(raw).format(date)}.getOrDefault(raw),it.optLong("tokens"),it.cost(),it.optDouble("cost",0.0))
        },usage.rows("providers") {
            val row=it.getJSONObject("totals")
            UsageSource(it.optString("provider"),row.optLong("tokens"),row.cost())
        }.sortedByDescending {it.tokens},rows("limits") {
            val at=it.optLong("resetsAt")
            val reset=if (at<=0) "" else trf("Resets %s",stamp(at))
            fun number(key:String)=it.optDouble(key).takeIf {value->value.isFinite()}
            val used=number("used")
            val limit=number("limit")
            val remaining=number("remaining")
            val unit=it.optString("unit")
            val percent=number("usedPercent") ?: if(used!=null && limit!=null && limit>0) used*100/limit else null
            val quantity=when {
                unit=="percent" && percent!=null -> ""
                remaining!=null -> trf("%s left",(decimal.format(remaining)+" "+unit).trimEnd())
                used!=null && limit!=null -> decimal.format(used)+" / "+decimal.format(limit)+" "+unit
                used!=null -> trf("%s %s used",decimal.format(used),unit)
                limit!=null -> trf("%s %s limit",decimal.format(limit),unit)
                else -> ""
            }
            UsageLimit(it.optString("provider")+" · "+it.optString("label"),
                percent?.toFloat()?.coerceIn(0f,100f),reset,quantity)
        },optJSONObject("prowl")?.let {
            ProwlTotals(it.optInt("indexed"),it.optLong("queries"),it.optLong("saved"),it.optLong("answers"),
                it.optBoolean("incomplete"))
        },work("recent"),work("upcoming"))
}

// The usage page says that a task failed, the task list also why. A reason belongs to one bot: two
// bots with a task of the same title must not get each other's. The task list holds every computer,
// the usage page one: a reason must come from the computer whose usage is shown.
internal fun UsageSummary.explained(tasks:List<WorkItem>,peer:String="") = copy(recent=recent.map { row ->
    if (!row.failed) row else row.copy(reason=tasks.filter { it.failed && it.title==row.title && it.bot==row.bot &&
        (peer.isEmpty() || it.peer==peer) }
        .maxByOrNull { it.updated }?.detail.orEmpty())
})

@Composable
internal fun DashboardPane(desk:RyoniDesk,peer:Peer,refresh:Int,index:WorkIndex,reviews:Int,live:Boolean,
                           select:(WorkTab)->Unit) {
    var retry by remember {mutableIntStateOf(0)}
    var usage by remember {mutableStateOf<UsageCopy?>(null)}
    LaunchedEffect(peer.id,refresh,retry) {
        usage=desk.usage(peer.id)
        usage=desk.loadUsage(peer.id) ?: usage
    }
    val numbers=usage
    // The numbers stay on the screen when the computer is quiet, with the hour they were written.
    val saved=when {
        numbers==null -> if (live) "" else trf("Usage shows here when %s answers.",peer.name)
        numbers.savedAt>0L -> trf("Saved %s",savedClock(numbers.savedAt))
        else -> ""
    }
    UsageDashboard(numbers?.usage?.explained(index.tasks,peer.id),null,{retry++},index.threads.count {it.state=="working"},reviews,
        index.tasks.count {it.state !in listOf("done","canceled","cancelled","complete")},select,saved)
}

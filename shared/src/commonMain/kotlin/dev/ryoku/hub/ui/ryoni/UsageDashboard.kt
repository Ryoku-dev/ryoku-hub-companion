package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong

data class UsageDay(val date:String,val tokens:Long,val cost:String,val amount:Double)
data class UsageSource(val name:String,val tokens:Long,val cost:String)
data class UsageLimit(val title:String,val used:Float?,val reset:String,val balance:String)
data class ProwlTotals(val indexed:Int,val queries:Long,val saved:Long,val answers:Long,val incomplete:Boolean)
// bot names who owes the row, so a reason never lands on another bot's line.
data class WorkSummary(val title:String,val detail:String,val date:String,val failed:Boolean=false,val reason:String="",val bot:String="")
data class UsageSummary(val days:Int,val chats:Int,val total:Long,val input:Long,val output:Long,val cacheRead:Long,val cacheWrite:Long,
                        val calls:Long,val cost:String,val limited:Boolean,val daily:List<UsageDay>,
                        val providers:List<UsageSource>,val limits:List<UsageLimit>,val prowl:ProwlTotals?,
                        val recent:List<WorkSummary>,val upcoming:List<WorkSummary>)

internal fun Long.compactCount():String {
    val unit=when {
        this>=1_000_000_000 -> 1_000_000_000L to "B"
        this>=1_000_000 -> 1_000_000L to "M"
        this>=1_000 -> 1_000L to "K"
        else -> return toString()
    }
    return ((toDouble()/unit.first*10).roundToLong()/10.0).toString().removeSuffix(".0")+unit.second
}

@Composable
fun UsageDashboard(data:UsageSummary?,error:String?,retry:()->Unit,working:Int,reviews:Int,tasks:Int,
                   open:(WorkTab)->Unit,saved:String="") {
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Column {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(tr("Dashboard"),Modifier.weight(1f),style=type.titleLarge)
                    if (data!=null) Text(trf("Last %d days",data.days),style=type.labelLarge,color=colors.onSurfaceVariant)
                }
                if (data!=null && saved.isNotBlank()) Text(saved,style=type.labelMedium,color=colors.onSurfaceVariant)
            }
        }
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                for ((tab,label,count) in listOf(Triple(WorkTab.Threads,tr("Working threads"),working),Triple(WorkTab.Review,tr("Review"),reviews),
                    Triple(WorkTab.Tasks,tr("Open tasks"),tasks))) {
                    Surface(onClick={open(tab)},modifier=Modifier.weight(1f),shape=form.panel,
                        color=if(tab==WorkTab.Review && count>0) colors.tertiaryContainer else colors.surfaceContainer) {
                        Column(Modifier.padding(12.dp)) {
                            Text(count.toString(),style=type.titleLarge)
                            Text(label,style=type.labelMedium)
                        }
                    }
                }
            }
        }
        if (error!=null) item { WorkFailure(error,retry) }
        if (data==null) {
            if (error==null) item {
                if (saved.isNotBlank()) Text(saved,style=type.labelMedium,color=colors.onSurfaceVariant)
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            return@LazyColumn
        }
        item {
            Surface(shape=form.panel,color=colors.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(tr("Token usage"),style=type.labelLarge,color=colors.primary)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(data.total.compactCount(),Modifier.weight(1f),style=type.headlineLarge)
                        Column(horizontalAlignment=Alignment.End) {
                            Text(data.cost,style=type.titleMedium)
                            Text(tr("Estimated cost"),style=type.labelSmall,color=colors.onSurfaceVariant)
                        }
                    }
                    if (data.daily.isNotEmpty()) UsageChart(data.daily)
                    HorizontalDivider()
                    for ((title,value) in listOf(tr("Input") to data.input,tr("Output") to data.output,tr("Cache reads") to data.cacheRead,
                        tr("Cache writes") to data.cacheWrite,
                        tr("Calls") to data.calls,tr("Conversations") to data.chats.toLong())) {
                        Row {
                            Text(title,Modifier.weight(1f),style=type.bodyMedium,color=colors.onSurfaceVariant)
                            Text(value.compactCount(),style=type.titleSmall)
                        }
                    }
                    if (data.limited) Text(tr("Some sessions have no usage data."),style=type.bodySmall)
                }
            }
        }
        data.prowl?.let { stats ->
            item {
                Panel {
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text("Prowl",style=type.titleMedium)
                        Text(trf("%s tokens saved",stats.saved.compactCount()),style=type.titleLarge,color=colors.primary)
                        Text(trf("%d indexed projects  ·  %s queries",stats.indexed,stats.queries.compactCount()),style=type.bodyMedium)
                        Text(trf("%s answer tokens",stats.answers.compactCount())+if(stats.incomplete) tr("  ·  Partial data") else "",
                            style=type.bodySmall,color=colors.onSurfaceVariant)
                    }
                }
            }
        }
        if (data.limits.isNotEmpty()) item { Section(tr("Plan usage")) }
        items(data.limits) { limit ->
            Column(Modifier.padding(horizontal=6.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Row {
                    Text(limit.title,Modifier.weight(1f),style=type.titleSmall)
                    if (limit.used!=null) Text(trf("%d%% left",(100f-limit.used).roundToLong()),style=type.labelMedium)
                }
                if (limit.used!=null) LinearProgressIndicator(progress={1f-limit.used/100f},modifier=Modifier.fillMaxWidth())
                if (limit.balance.isNotBlank()) Text(limit.balance,style=type.bodyMedium)
                if (limit.reset!="") Text(limit.reset,style=type.bodySmall,color=colors.onSurfaceVariant)
            }
        }
        for ((title,rows) in listOf(tr("Recent tasks") to data.recent,tr("Upcoming automations") to data.upcoming)) {
            if (rows.isEmpty()) continue
            item { Section(title) }
            items(rows) { row ->
                Row(Modifier.fillMaxWidth().clickable {open(WorkTab.Tasks)}.heightIn(min=48.dp).padding(horizontal=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(row.title,style=type.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(row.detail,style=type.bodySmall,color=colors.onSurfaceVariant)
                        if (row.reason.isNotBlank()) Text(row.reason,style=type.bodySmall,color=colors.primary,
                            maxLines=3,overflow=TextOverflow.Ellipsis)
                    }
                    Text(row.date,style=type.labelMedium)
                    Icon(icons.ChevronRight,null,Modifier.size(18.dp))
                }
            }
        }
        if (data.providers.isNotEmpty()) item { Section(tr("Providers")) }
        items(data.providers) { row ->
            Column(Modifier.padding(horizontal=6.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(row.name,Modifier.weight(1f),style=type.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(row.tokens.compactCount(),style=type.labelLarge,color=colors.primary)
                    Text(row.cost,style=type.labelLarge)
                }
                LinearProgressIndicator(progress={row.tokens.toFloat()/data.total.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun UsageChart(days:List<UsageDay>) {
    var cost by remember {mutableStateOf(false)}
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        FilterChip(!cost,{cost=false},label={Text(tr("Tokens"))},shape=form.action)
        FilterChip(cost,{cost=true},label={Text(tr("Cost"))},shape=form.action)
    }
    val values=remember(days,cost){days.map { if(cost) it.amount else it.tokens.toDouble() }}
    val peak=values.maxOrNull()?.takeIf {it>0} ?: 1.0
    val ink=colors.primary
    val design=form
    var selected by remember(days) { mutableIntStateOf(days.lastIndex) }
    val active=days[selected]
    val rise=remember { Animatable(0f) }
    LaunchedEffect(days,cost) { rise.snapTo(0f);rise.animateTo(1f,tween(design.duration,easing=design.curve)) }
    val description=remember(days,cost) {days.joinToString { it.date+" "+if(cost) it.cost else it.tokens.toString() }}
    Canvas(Modifier.fillMaxWidth().height(108.dp).pointerInput(days) {
        detectTapGestures { selected=(it.x*days.size/size.width).toInt().coerceIn(days.indices) }
    }.semantics { contentDescription=description }) {
        val step=size.width/days.size
        for ((i,value) in values.withIndex()) {
            val h=(size.height*(value/peak).toFloat()*rise.value).coerceAtLeast(2.dp.toPx())
            drawRoundRect(ink.copy(alpha=if(i==selected) 1f else .34f),Offset(step*(i+.1f),size.height-h),
                Size(step*.8f,h),CornerRadius(step*.16f))
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        IconButton({selected--},enabled=selected>0) { Icon(icons.ChevronLeft,tr("Previous day")) }
        Text(active.date+"  ·  "+active.tokens.compactCount()+"  ·  "+active.cost,Modifier.weight(1f),
            style=type.labelLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
        IconButton({selected++},enabled=selected<days.lastIndex) { Icon(icons.ChevronRight,tr("Next day")) }
    }
}

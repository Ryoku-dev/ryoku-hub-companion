package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

data class Project(val id:String, val name:String, val local:Boolean)
data class ThreadItem(val id:String,val title:String,val project:String,val state:String,val model:String,
                      val permission:String,val age:String)
data class WorkItem(val title:String,val detail:String,val bot:String,val state:String,
                    val id:String="",val flow:Boolean=false,val age:String="")
data class WorkIndex(val projects:List<Project>,val threads:List<ThreadItem>,val tasks:List<WorkItem>)
data class Turn(val id:String,val mine:Boolean,val text:String,val time:String,val tools:List<WorkStep> = emptyList())
data class Transcript(val turns:List<Turn>, val busy:Boolean, val status:String, val stream:String, val more:Boolean,
                      val queued:List<String>, val hasDraft:Boolean, val progress:ProgressInfo=ProgressInfo(),
                      val queue:List<QueuedMessage> = emptyList())
enum class WorkTab { Dashboard, Threads, Bots, Tasks, Review, Issues }

@Composable
internal fun RyoniMark(color: Color, modifier: Modifier) {
    val path = remember {
        PathParser().parsePathString("M23 103V43l19-19h44l19 19v13L86 75H64l28 28H69L41 75v28H23Zm18-45h38l9-9-9-9H49l-8 8v10Z")
            .toPath().apply { fillType = PathFillType.EvenOdd }
    }
    Canvas(modifier) {
        val factor = size.minDimension/100f
        with(drawContext.canvas) {
            save()
            scale(factor,factor)
            translate(-14f,-14f)
            drawPath(path,color)
            restore()
        }
    }
}

@Composable
fun Workspace(
    name:String, tab:WorkTab, choose:(WorkTab)->Unit, switch:(Page)->Unit,
    reviewCount:Int, available:Boolean, loading:Boolean, error:String?, refresh:()->Unit,
    page:@Composable (WorkTab)->Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp,vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { WorkspaceSwitch(Page.Ryoni,switch) }
            if (available && tab!=WorkTab.Issues) Glyph(icons.Refresh,"Refresh Ryoni on $name",refresh)
        }
        if (!available) {
            if (error==null) RyoniIntro("Opening Ryoni on $name") {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else RyoniIntro("Ryoni on $name",error) {
                Action("Try again",icons.Refresh,onClick=refresh)
            }
            return@Column
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        if (error != null) WorkFailure(error,refresh)
        val design = form
        AnimatedContent(tab,Modifier.weight(1f),transitionSpec = {
            val sign = if (targetState > initialState) 1 else -1
            (fadeIn(tween(design.duration)) + slideInHorizontally(tween(design.duration,easing = design.curve)) {
                sign * it/9
            }) togetherWith fadeOut(tween(design.press))
        }) { current -> page(current) }
        val haptic=LocalHapticFeedback.current
        val destinations=listOf(
            Destination(WorkTab.Dashboard,"Home",icons.Insights),
            Destination(WorkTab.Threads,"Threads",icons.Forum),
            Destination(WorkTab.Bots,"Bots",icons.SmartToy),
            Destination(WorkTab.Tasks,"Tasks",icons.Checklist),
            Destination(WorkTab.Review,"Review",icons.PendingActions,reviewCount),
            Destination(WorkTab.Issues,"GitHub",icons.Code)
        )
        Surface(color=colors.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
                for (item in destinations) {
                    val active=item.id==tab
                    val fill by animateColorAsState(if (active) colors.secondaryContainer else Color.Transparent,
                        tween(form.press,easing=form.curve))
                    val tint=if (active) colors.onSecondaryContainer else colors.onSurfaceVariant
                    Column(Modifier.weight(1f).heightIn(min=48.dp).clip(form.action)
                        .selectable(active,role=Role.Tab) {
                            if (!active) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            choose(item.id)
                        },horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        Box(Modifier.width(46.dp).height(28.dp).background(fill,form.action),contentAlignment=Alignment.Center) {
                            BadgedBox(badge={ if (item.badge>0) Badge { Text(item.badge.toString()) } }) {
                                Icon(item.icon,null,Modifier.size(20.dp),tint=tint)
                            }
                        }
                        Text(item.label,style=type.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis,
                            color=if (active) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun WorkFailure(text:String, retry:()->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 6.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f),color = colors.error,style = type.bodyMedium)
        TextButton(onClick = retry,shape = form.action) { Text("Refresh") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadSwitcher(index:WorkIndex,active:ThreadItem,drafts:Set<String>,open:(ThreadItem)->Unit,
                   new:(String)->Unit,dismiss:()->Unit) {
    var query by remember { mutableStateOf("") }
    val projects=remember(index.projects) { index.projects.associate {it.id to it.name} }
    val rows=remember(index.threads,query,active.project) {
        index.threads.filter { it.title.contains(query.trim(),true) || projects[it.project].orEmpty().contains(query.trim(),true) }
            .sortedBy { if (it.project==active.project) 0 else 1 }
    }
    ModalBottomSheet(dismiss,shape = form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Switch thread",Modifier.weight(1f),style=type.titleLarge)
                TextButton({dismiss();new(active.project)}) {Icon(icons.Add,null);Text("New here")}
            }
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(vertical=8.dp),singleLine=true,
                shape=form.panel,leadingIcon={Icon(icons.Search,null)},placeholder={Text("Find a thread or project")})
            LazyColumn(Modifier.heightIn(max=460.dp)) {
                if (rows.isEmpty()) item {Text("No threads found",Modifier.padding(16.dp))}
                items(rows,key={it.id}) { row ->
                    Row(Modifier.fillMaxWidth().clip(form.panel)
                        .background(if (row.id==active.id) colors.secondaryContainer else Color.Transparent)
                        .clickable {open(row)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Icon(if (row.id in drafts) icons.Edit else if (row.state=="attention") icons.PendingActions else icons.Forum,
                            null,Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.title,maxLines=1,overflow=TextOverflow.Ellipsis,style=type.titleSmall)
                            Text(projects[row.project].orEmpty(),style=type.bodySmall)
                        }
                        Text(row.age,style=type.labelMedium)
                    }
                }
            }
        }
    }
}

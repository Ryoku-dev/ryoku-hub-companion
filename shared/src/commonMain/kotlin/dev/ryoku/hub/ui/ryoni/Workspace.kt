package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

data class Project(val id:String, val name:String, val local:Boolean)
data class ThreadItem(val id:String,val title:String,val project:String,val state:String,val model:String,
                      val permission:String,val age:String)
data class WorkItem(val title:String,val detail:String,val bot:String,val state:String)
data class WorkIndex(val projects:List<Project>,val threads:List<ThreadItem>,val tasks:List<WorkItem>)
data class Turn(val id:String,val mine:Boolean,val text:String,val time:String,val tools:List<WorkStep> = emptyList())
data class Transcript(val turns:List<Turn>, val busy:Boolean, val status:String, val stream:String, val more:Boolean,
                      val queued:List<String>, val hasDraft:Boolean, val progress:ProgressInfo=ProgressInfo(),
                      val queue:List<QueuedMessage> = emptyList())
enum class WorkTab { Threads, Bots, Tasks, Review, Issues }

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
internal fun WorkspaceSwitch(ryoni:Boolean, change:()->Unit) {
    Row(Modifier.clip(form.action).background(if (ryoni) colors.surfaceContainerHigh else Ink.copy(.62f))
        .padding(3.dp),verticalAlignment = Alignment.CenterVertically) {
        for (work in listOf(false,true)) {
            val picked = ryoni == work
            val bg by animateColorAsState(if (picked) colors.primary else Color.Transparent,tween(form.press))
            val ink = if (picked) colors.onPrimary else if (ryoni) colors.onSurface else Ivory
            Row(Modifier.clip(form.action).background(bg)
                .selectable(picked,role = Role.Tab,onClick = { if (!picked) change() })
                .heightIn(min = 42.dp).padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (work) RyoniMark(ink,Modifier.size(18.dp)) else Icon(icons.Devices,null,Modifier.size(18.dp),tint = ink)
                Text(if (work) "Ryoni" else "Hub",color = ink,style = type.labelLarge,maxLines = 1)
            }
        }
    }
}

@Composable
fun Workspace(
    name:String, tab:WorkTab, choose:(WorkTab)->Unit, exit:()->Unit,
    reviewCount:Int, loading:Boolean, error:String?, refresh:()->Unit,
    page:@Composable (WorkTab)->Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WorkspaceSwitch(true,exit)
            Text(name,Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant,style = type.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            if (tab!=WorkTab.Issues) Glyph(icons.Refresh,"Refresh Ryoni",refresh)
        }
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (error != null) WorkFailure(error,refresh)
        val design = form
        AnimatedContent(tab,Modifier.weight(1f),transitionSpec = {
            val sign = if (targetState > initialState) 1 else -1
            (fadeIn(tween(design.duration)) + slideInHorizontally(tween(design.duration,easing = design.curve)) {
                sign * it/9
            }) togetherWith fadeOut(tween(design.press))
        }) { current -> page(current) }
        Row(Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(vertical = 6.dp)) {
            WorkTab.entries.forEach { destination ->
                val selected = destination == tab
                val fill by animateColorAsState(if (selected) colors.secondaryContainer else Color.Transparent,tween(form.press))
                val icon = when (destination) {
                    WorkTab.Threads -> icons.Forum
                    WorkTab.Bots -> icons.SmartToy
                    WorkTab.Tasks -> icons.Checklist
                    WorkTab.Review -> icons.PendingActions
                    WorkTab.Issues -> icons.Adjust
                }
                Column(Modifier.weight(1f).selectable(selected,role = Role.Tab,onClick = { choose(destination) })
                    .padding(vertical = 3.dp),horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.width(56.dp).height(32.dp).background(fill,form.action),contentAlignment = Alignment.Center) {
                        BadgedBox(badge = {
                            if (destination==WorkTab.Review && reviewCount>0) Badge(Modifier.offset(x = 5.dp,y = (-3).dp)) { Text(reviewCount.toString()) }
                        }) {
                            Icon(icon,null,tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
                        }
                    }
                    Text(destination.name,style = type.labelSmall, maxLines = 1,overflow = TextOverflow.Ellipsis,
                        color = if (selected) colors.onSurface else colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun WorkFailure(text:String, retry:()->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 6.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f),color = colors.error,style = type.bodyMedium)
        TextButton(onClick = retry) { Text("Refresh") }
    }
}

@Composable
internal fun RyoniAccess(s:HubState,a:Actions) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        WorkspaceSwitch(true,a::back)
        Spacer(Modifier.height(12.dp))
        RyoniMark(colors.primary,Modifier.size(68.dp))
        Text("Your Ryoni workspace",style = type.headlineMedium)
        if (s.desktop==null) ConnectionHint(s,a)
        else {
            Text("Open a project thread, follow your tasks or talk to a bot with the access you set on your desktop.",
                color = colors.onSurfaceVariant,style = type.bodyLarge)
            Panel { Item(icons.Lock,"Allow this phone on "+s.desktop.name,
                "Super + K → Phone → Access → Tools → Ryoni workspace") }
            Action("Check access",icons.Refresh,onClick = a::refresh)
        }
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

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.*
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

data class Project(val id:String, val name:String, val local:Boolean, val peer:String="")
data class ThreadItem(val id:String,val title:String,val project:String,val state:String,val model:String,
                      val permission:String,val age:String,val updated:Long=0,val peer:String="",
                      // Its last run ended in an error and nothing ran since.
                      val failed:Boolean=false,val stopped:Boolean=false)
data class WorkItem(val title:String,val detail:String,val bot:String,val state:String,
                    val id:String="",val flow:Boolean=false,val age:String="",val peer:String="",
                    val updated:Long=0,
                    // Held because its run broke, not because somebody paused it.
                    val failed:Boolean=false)
data class WorkIndex(val projects:List<Project>,val threads:List<ThreadItem>,val tasks:List<WorkItem>)
// Finished work nobody has looked at, counted beside the requests. A task that asks is not one of these:
// the computer already sends its question as a request, and counting both said two for one.
val WorkItem.forYou get() = state=="review"
fun List<WorkItem>.forYou() = count { it.forYou }
// A page the computer has never answered for. The tabs are all there and the list holds the one thing
// the phone can say on its own: that no project is open here.
fun emptyWorkIndex() = WorkIndex(listOf(Project("local",tr("No project"),true)),emptyList(),emptyList())
// A thread in the desktop's trash, waiting to come back.
data class TrashedThread(val id:String,val title:String,val project:String,val deleted:Long,val peer:String="")
// Ids are only unique within one computer, so whatever a list of several keeps by id it keeps by both.
fun ownKey(peer:String,id:String) = if (peer.isEmpty()) id else "$peer/$id"
val Project.key get() = ownKey(peer,id)
val ThreadItem.key get() = ownKey(peer,id)
val ThreadItem.projectKey get() = ownKey(peer,project)
data class Turn(val id:String,val mine:Boolean,val text:String,val time:String,val tools:List<WorkStep> = emptyList(),
                val stopped:Boolean=false)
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
    reviewCount:Int, note:String, loading:Boolean, error:String?, refresh:()->Unit,
    computers:()->Unit, sent:String="", openSent:()->Unit={}, page:@Composable (WorkTab)->Unit
) {
    Column(Modifier.fillMaxSize()) {
        WorkspaceHeader(Page.Ryoni,switch) {
            // With nothing to say under the switch, the way to the computers sits beside Refresh.
            if (note.isBlank()) Glyph(icons.Computer,tr("Computers"),computers)
            if (tab!=WorkTab.Issues) Glyph(icons.Refresh,trf("Refresh Ryoni on %s",name),refresh)
        }
        // One quiet row, no card: the words say what the link said, and a tap says what to do about it.
        if (note.isNotBlank()) Row(Modifier.fillMaxWidth()
            .clickable(role = Role.Button,onClickLabel = tr("Computers"),onClick = computers)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
            Text(note,Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = type.bodySmall,color = colors.onSurfaceVariant,maxLines = 2,overflow = TextOverflow.Ellipsis)
            Icon(icons.ChevronRight,null,Modifier.size(18.dp),tint = colors.onSurfaceVariant)
        }
        // Said once, after the fact: what waited has gone, and the way to it.
        if (sent.isNotBlank()) Row(Modifier.fillMaxWidth().clickable(role = Role.Button,onClick = openSent)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icons.DoneAll,null,Modifier.size(18.dp),tint = colors.onSurfaceVariant)
            Text(sent,Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = type.bodyMedium,color = colors.onSurface,maxLines = 2,overflow = TextOverflow.Ellipsis)
            Icon(icons.ChevronRight,null,Modifier.size(18.dp),tint = colors.onSurfaceVariant)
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
        BottomNavigation(tab,listOf(
            Destination(WorkTab.Dashboard,tr("Home"),icons.Insights),
            Destination(WorkTab.Threads,tr("Threads"),icons.Forum),
            Destination(WorkTab.Bots,tr("Bots"),icons.SmartToy),
            Destination(WorkTab.Tasks,tr("Tasks"),icons.Checklist),
            Destination(WorkTab.Review,tr("Review"),icons.PendingActions,reviewCount),
            Destination(WorkTab.Issues,"GitHub",icons.Code)
        ),open = choose)
    }
}

@Composable
fun WorkFailure(text:String, retry:()->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 6.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f),color = colors.error,style = type.bodyMedium)
        TextButton(onClick = retry,shape = form.action) { Text(tr("Refresh")) }
    }
}

// A page only the computer can fill. One calm sentence and the way back: nothing failed, it is just away.
@Composable
fun DeskWaiting(text:String, retry:()->Unit) {
    RyoniIntro(text) { Action(tr("Try again"),icons.Refresh,onClick=retry) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadSwitcher(index:WorkIndex,active:ThreadItem,drafts:Set<String>,open:(ThreadItem)->Unit,
                   new:(String)->Unit,computers:Map<String,String> = emptyMap(),done:Set<String> = emptySet(),
                   dismiss:()->Unit) {
    var query by remember { mutableStateOf("") }
    val projects=remember(index.projects) { index.projects.associate { it.key to it.name } }
    val rows=remember(index.threads,query,active.project) {
        index.threads.filter {
            it.title.contains(query.trim(),true) || projects[it.projectKey].orEmpty().contains(query.trim(),true)
        }
            .sortedBy { if (it.projectKey==active.projectKey) 0 else 1 }
    }
    ModalBottomSheet(dismiss,shape = form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(tr("Switch thread"),Modifier.weight(1f),style=type.titleLarge)
                TextButton({dismiss();new(active.projectKey)}) {Icon(icons.Add,null);Text(tr("New here"))}
            }
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(vertical=8.dp),singleLine=true,
                shape=form.panel,leadingIcon={Icon(icons.Search,null)},placeholder={Text(tr("Find a thread or project"))})
            LazyColumn(Modifier.heightIn(max=460.dp)) {
                if (rows.isEmpty()) item {Text(tr("No threads found"),Modifier.padding(16.dp))}
                items(rows,key={it.key}) { row ->
                    Row(Modifier.fillMaxWidth().clip(form.panel)
                        .background(if (row.key==active.key) colors.secondaryContainer else Color.Transparent)
                        .clickable {open(row)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Icon(if (row.key in drafts) icons.Edit else if (row.state=="attention") icons.PendingActions else icons.Forum,
                            null,Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.title,maxLines=1,overflow=TextOverflow.Ellipsis,style=type.titleSmall)
                            Text(listOf(row.standing(row.key in done),computers[row.peer].orEmpty(),projects[row.projectKey].orEmpty())
                                .filter { it.isNotBlank() }.joinToString(" · "),style=type.bodySmall)
                        }
                        Text(row.age,style=type.labelMedium)
                    }
                }
            }
        }
    }
}

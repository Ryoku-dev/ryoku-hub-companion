package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class ComputerMove { Retry, Tailscale, Pair }
enum class KeptKind { Message, Task, Draft }
// Words still on the phone for a computer that no longer lets it in. id is the job, or a draft's thread.
// waits is one that goes out by itself once the computer takes it.
data class KeptWords(val id:String,val kind:KeptKind,val text:String,val files:Int=0,val doubt:Boolean=false,
                     val waits:Boolean=false)
data class ComputerCard(val id:String,val name:String,val sentence:String,val seen:String="",val advice:String="",
                        val moves:List<ComputerMove> = emptyList(),val summary:String="",
                        val kept:List<KeptWords> = emptyList(),val warning:String="")
// What an empty thread list says, and the one thing to do about it. write is for a computer that is only
// quiet: a thread can be written now and starts when it answers.
data class ThreadsBlank(val title:String,val detail:String,val move:ComputerMove,val write:Boolean=true)

val LocalSay = staticCompositionLocalOf<(String)->Unit> { {} }

// A control that is off still answers a tap with the reason. The layer over it hides the control from
// a screen reader, so it carries the control's name and reads the reason as its state.
@Composable
internal fun WhyOff(why:String,label:String,content:@Composable ()->Unit) {
    val say=LocalSay.current
    Box {
        content()
        if (why.isNotBlank()) Box(Modifier.matchParentSize()
            .clickable(interactionSource=null,indication=null,role=Role.Button) { say(why) }
            .semantics { contentDescription=label; stateDescription=why })
    }
}

// What the list shows now, in front of the project menu, and the way to the sheet that changes it.
@Composable
fun ComputerChip(name:String,open:()->Unit) {
    TextButton(open,Modifier.widthIn(max=280.dp),shape=form.action) {
        Icon(icons.Computer,tr("Computer"),Modifier.size(19.dp))
        Text(name,Modifier.padding(horizontal=6.dp).weight(1f,fill=false),maxLines=1,overflow=TextOverflow.Ellipsis)
        Icon(icons.ExpandMore,null,Modifier.size(18.dp))
    }
}

// Bots, Home and GitHub show one computer at a time, so with several they say which.
@Composable
fun OnComputer(name:String,page:@Composable ()->Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=4.dp).semantics(mergeDescendants=true) {},
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Icon(icons.Computer,null,Modifier.size(16.dp),tint=colors.onSurfaceVariant)
            Text(name,style=type.labelLarge,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f)) { page() }
    }
}

@Composable
internal fun ComputerMove.label() = when (this) {
    ComputerMove.Retry -> tr("Try again")
    ComputerMove.Tailscale -> tr("Connect over Tailscale")
    ComputerMove.Pair -> tr("Pair again")
}

internal val ComputerMove.icon @Composable get() = when (this) {
    ComputerMove.Retry -> icons.Refresh
    ComputerMove.Tailscale -> icons.Language
    ComputerMove.Pair -> icons.QrCodeScanner
}

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
// deleted is what was said once the copies went, empty before that.
fun ComputersSheet(cards:List<ComputerCard>,problem:String,deleted:String,move:(String,ComputerMove)->Unit,
                   copy:(KeptWords)->Unit,remove:(String,KeptWords)->Unit,pair:()->Unit,clear:()->Unit,
                   chosen:String="",choose:(String)->Unit={},dismiss:()->Unit) {
    ModalBottomSheet(dismiss,shape=form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=18.dp).padding(bottom=18.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(tr("Computers"),Modifier.semantics { heading() },style=type.titleLarge)
            if (problem.isNotBlank()) Text(problem,color=colors.error,style=type.bodyMedium)
            // What the page lists: one of them, or all. An empty id is all.
            if (cards.size>1) Column(Modifier.selectableGroup()) {
                for ((id,label) in listOf("" to tr("All computers"))+cards.map { it.id to it.name }) {
                    Row(Modifier.fillMaxWidth().clip(form.panel)
                        .selectable(id==chosen,role=Role.RadioButton) { choose(id) }.heightIn(min=48.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        RadioButton(id==chosen,onClick=null)
                        Text(label,style=type.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
            for (card in cards) Panel {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Icon(icons.Computer,null,Modifier.size(20.dp),tint=colors.onSurfaceVariant)
                        Text(card.name,Modifier.weight(1f).semantics { heading() },style=type.titleMedium,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                        if (card.seen.isNotBlank()) Text(card.seen,style=type.labelMedium,color=colors.onSurfaceVariant)
                    }
                    Text(card.sentence,style=type.bodyLarge)
                    if (card.advice.isNotBlank()) Text(card.advice,style=type.bodyMedium,color=colors.onSurfaceVariant)
                    if (card.moves.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        for (step in card.moves) OutlinedButton({move(card.id,step)},Modifier.heightIn(min=48.dp),shape=form.action) {
                            Icon(step.icon,null,Modifier.size(18.dp))
                            Text(step.label(),Modifier.padding(start=8.dp))
                        }
                    }
                    if (card.kept.isNotEmpty()) {
                        HorizontalDivider(color=colors.outlineVariant)
                        Text(card.summary,style=type.labelLarge)
                        for (words in card.kept) Row(verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(words.text.ifBlank { if (words.files==1) tr("1 file") else trf("%d files",words.files) },
                                    style=type.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                                val kind=when (words.kind) {
                                    KeptKind.Message -> tr("Message")
                                    KeptKind.Task -> tr("Task")
                                    KeptKind.Draft -> tr("Draft")
                                }
                                Text(if (words.doubt) kind+"  ·  "+trf("%s may have this already",card.name) else kind,
                                    style=type.labelMedium,color=colors.onSurfaceVariant)
                            }
                            if (words.text.isNotBlank()) IconButton({copy(words)}) { Icon(icons.ContentCopy,tr("Copy"),Modifier.size(19.dp)) }
                            IconButton({remove(card.id,words)}) { Icon(icons.Delete,tr("Remove"),Modifier.size(19.dp)) }
                        }
                        if (card.warning.isNotBlank()) Text(card.warning,style=type.bodySmall,color=colors.onSurfaceVariant)
                    }
                }
            }
            Action(tr("Pair another computer"),icons.QrCodeScanner,filled=false,onClick=pair)
            Text(tr("This phone keeps a sealed copy. The conversations themselves stay on your computer."),
                style=type.bodySmall,color=colors.onSurfaceVariant)
            if (deleted.isNotEmpty()) Text(deleted,Modifier.heightIn(min=48.dp).wrapContentHeight()
                .semantics { liveRegion=LiveRegionMode.Polite },style=type.labelLarge)
            else TextButton(clear,Modifier.heightIn(min=48.dp),shape=form.action) { Text(tr("Delete the copies on this phone")) }
        }
    }
}

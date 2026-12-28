package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class ChangeFile(val id:String,val path:String,val from:String,val status:String,val added:Int,
                      val removed:Int,val binary:Boolean,val truncated:Boolean,val secret:Boolean)

data class Changes(val branch:String,val added:Int,val removed:Int,val unpushed:Int,val more:Int,
                   val turn:Int,val redo:Boolean,val files:List<ChangeFile>,
                   // What undo or redo would touch, null from a computer that does not name it, and how
                   // many files of the turn stay because they were changed again.
                   val turnFiles:List<String>? = null,val turnKept:Int=0)

// One file's patch as the computer sent it. A file that looks like a key answers without one.
data class ChangePatch(val text:String,val binary:Boolean,val truncated:Boolean,val secret:Boolean)

// The quiet line above the composer and the same words in the thread's menu.
data class ChangesEntry(val text:String,val reason:String,val enabled:Boolean,val open:()->Unit)

// What the page shows at one moment, so the screen takes one value instead of a dozen.
data class ChangesView(
    val changes:Changes? = null,
    val loading:Boolean = false,
    val error:String? = null,
    val reason:String = "",
    val act:Boolean = false,
    val busy:String = "",
    val written:String = "",
    val note:String = "",
    val refusal:String = "",
    val file:ChangeFile? = null,
    val patch:ChangePatch? = null,
    val wrap:Boolean = false,
    // The commit message as typed. It stays while the thread is open and goes once it is committed.
    val message:String = "",
)

enum class PatchKind { Add,Del,Ctx,Hunk }

data class PatchLine(val kind:PatchKind,val text:String,val old:Int,val new:Int) {
    val mark get()=when (kind) { PatchKind.Add->"+"; PatchKind.Del->"-"; else->" " }
    val at get()=if (kind==PatchKind.Del) old else new
    val copy get()=mark+text
}

// The row above the composer and the entry in the thread's menu stand or fall together, and only a
// desktop that knows the route can raise them. Away or locked out keeps the last numbers, off, with
// the reason: the phone still remembers what it was told.
fun changesEntry(changes:Changes?, known:Boolean, reason:String, open:()->Unit):ChangesEntry? {
    // Commits that wait for a push keep the row too: it is the only way back to the Push button. So does
    // an undo that left nothing, because Redo sits behind it.
    if (changes==null || !known || changes.files.size+changes.more+changes.unpushed==0 && !changes.redo) return null
    return ChangesEntry(changesText(changes), reason, reason.isBlank(), open)
}

// The row's numbers as the phone keeps them for a thread, so a thread opened again while its computer is
// away still says what it was last told. Counts only: no name of a file or branch is kept.
fun changesNumbers(c:Changes?):String? = c?.let {
    val count=it.files.size+it.more
    if (count+it.unpushed==0) null else "$count,${it.added},${it.removed},${it.unpushed}"
}

fun keptChanges(text:String?):Changes? {
    val (count,added,removed,unpushed)=text?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size==4 }
        ?: return null
    return Changes("",added,removed,unpushed,count,0,false,emptyList())
}

// Numbers kept from an earlier visit come without their files and their branch: the page calls none of
// them left out, and offers no push to a branch it cannot name.
fun leftOut(c:Changes):Boolean = c.more>0 && c.files.isNotEmpty()

fun pushable(c:Changes):Boolean = c.unpushed>0 && c.branch.isNotEmpty()

// Files the computer left off its list changed too, so they are counted.
fun changesText(c:Changes):String = if (c.files.size+c.more==0 && c.unpushed==0 && c.redo) tr("Last turn undone")
    else if (c.files.size+c.more==0)
        (if (c.unpushed==1) tr("1 commit not pushed") else trf("%d commits not pushed",c.unpushed))
    else if (c.files.size+c.more==1) trf("1 file changed  +%d −%d",c.added,c.removed)
    else trf("%d files changed  +%d −%d",c.files.size+c.more,c.added,c.removed)

fun changesTotal(c:Changes):String = (if (c.files.size+c.more==1) trf("1 file    +%d    −%d",c.added,c.removed)
    else trf("%d files    +%d    −%d",c.files.size+c.more,c.added,c.removed)) +
    if (c.unpushed>0) "  ·  "+trf("%d not pushed",c.unpushed) else ""

fun pushQuestion(c:Changes):String = "origin/${c.branch}".let { to ->
    if (c.unpushed==1) trf("Push 1 commit to %s?",to) else trf("Push %d commits to %s?",c.unpushed,to)
}

fun turnQuestion(files:Int,redo:Boolean):String = when {
    redo -> if (files==1) tr("1 file comes back.") else trf("%d files come back.",files)
    else -> if (files==1) tr("1 file goes back.") else trf("%d files go back.",files)
}

fun turnNotes(c:Changes,redo:Boolean):List<String> = listOfNotNull(
    if (c.turnKept==1) tr("1 file was changed again since and stays as it is.")
    else if (c.turnKept>1) trf("%d files were changed again since and stay as they are.",c.turnKept) else null,
    if (c.turnFiles!=null) null
    else if (redo) tr("Changes made in this project since the undo are replaced.")
    else tr("Everything changed in this project since the turn goes back."))

// The question opens and the list is read again. Undone or moved on at the computer meanwhile, the
// question follows the computer: the names it lists are what the other button would change.
internal fun asksRedo(ask:String,changes:Changes?):Boolean = changes?.redo ?: (ask=="redo")

// With every file of the turn changed again there is nothing to put back, and the question says why.
fun turnKnown(c:Changes):Boolean = c.turn>0 || c.turnKept>0

fun undoLabel(files:Int):String =
    if (files==0) tr("Undo") else if (files==1) tr("Undo last turn (1 file)") else trf("Undo last turn (%d files)",files)

fun linesPicked(count:Int):String = if (count==1) tr("1 line") else trf("%d lines",count)

// The folder under a file's name. A file at the top of the project has none.
fun folderOf(path:String):String = path.substringBeforeLast('/',"")

// A letter for the eye and a word for the screen reader. A status the phone has not met reads as a change.
fun changeMark(status:String):Pair<String,String> = when (status) {
    "added" -> "A" to tr("added")
    "deleted" -> "D" to tr("deleted")
    "renamed" -> "R" to tr("renamed")
    "untracked" -> "N" to tr("new")
    else -> "M" to tr("changed")
}

// The sheet keeps only the files the person tapped. A file is in the commit until it is tapped, a file
// that looks like a key is out until it is, so one that shows up under the open sheet is never swept in.
fun inCommit(file:ChangeFile,turned:Set<String>):Boolean = (file.id in turned)==file.secret

fun commitIds(files:List<ChangeFile>,turned:Set<String>):List<String> =
    files.filter { inCommit(it,turned) }.map { it.id }

// Reading needs the file right; changing Git needs the approvals right and a computer that answers. A
// locked computer reports no file right and still answers a phone allowed Ryoni while locked, so the
// computer is left to refuse there.
fun changesRights(desktop:Desktop?, live:Boolean):Pair<Boolean,Boolean> {
    val read=desktop!=null && desktop.ryoni && (desktop.files || desktop.locked)
    return read to (read && live && desktop?.reviews==true)
}

// Whether the row stays. Away or locked out the computer says nothing about this phone's rights, so
// the last word stands and the numbers with it.
fun changesKept(before:Boolean, desktop:Desktop?):Boolean =
    if (desktop==null || desktop.locked && !desktop.ryoni) before else changesRights(desktop,false).first

data class PatchInfo(val lines:List<PatchLine>,val from:String,val to:String)

private val hunk=Regex("""^@@+ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@""")

// One file's patch. What comes before the first hunk head is a header: the two names, the modes, the
// line that says a binary file differs. "\ No newline at end of file" goes, because it speaks about
// the line above it and is no line of the file.
fun parsePatchInfo(patch:String):PatchInfo {
    val rows=mutableListOf<PatchLine>()
    var old=0
    var new=0
    var from=""
    var to=""
    val text=patch.replace("\r\n","\n").replace("\r","\n")
    // A patch ends with a newline, which would otherwise read as one more empty context line.
    for (line in if (text.endsWith("\n")) text.dropLast(1).lines() else text.lines()) {
        val head=hunk.find(line)
        when {
            head!=null -> {
                old=head.groupValues[1].toInt()
                new=head.groupValues[3].toInt()
                rows.add(PatchLine(PatchKind.Hunk,line,0,0))
            }
            rows.isEmpty() -> {
                if (line.startsWith("--- ")) from=line.drop(4).removePrefix("a/").takeIf { it!="/dev/null" }.orEmpty()
                else if (line.startsWith("+++ ")) to=line.drop(4).removePrefix("b/").takeIf { it!="/dev/null" }.orEmpty()
            }
            line.startsWith("+") -> { rows.add(PatchLine(PatchKind.Add,line.drop(1),0,new)); new++ }
            line.startsWith("-") -> { rows.add(PatchLine(PatchKind.Del,line.drop(1),old,0)); old++ }
            line.startsWith("\\") -> Unit
            else -> { rows.add(PatchLine(PatchKind.Ctx,line.drop(1),old,new)); old++; new++ }
        }
    }
    return PatchInfo(rows,from,to)
}

fun parsePatch(patch:String):List<PatchLine> = parsePatchInfo(patch).lines

// A quote for the thread's draft: where the lines come from, then up to 20 lines with their signs.
fun patchQuote(path:String,lines:List<PatchLine>,limit:Int=20):String {
    val kept=lines.filter { it.kind!=PatchKind.Hunk }.take(limit)
    if (kept.isEmpty()) return ""
    return "$path:${kept.first().at}\n"+kept.joinToString("\n") { it.copy }
}

// Patch lines all end at the same column, so the block goes sideways as one thing and not line by line.
fun patchWidth(lines:List<PatchLine>):Int = lines.filter { it.kind!=PatchKind.Hunk }.maxOfOrNull { it.copy.length } ?: 0

fun patchRow(line:PatchLine,width:Int):String = line.copy+" ".repeat((width-line.copy.length).coerceAtLeast(0))

// The lines between the two taps, without the hunk heads, which are separators and not file words.
fun patchRange(lines:List<PatchLine>,from:Int,to:Int):List<PatchLine> {
    if (lines.isEmpty() || from<0 || to<0) return emptyList()
    val low=minOf(from,to).coerceAtMost(lines.lastIndex)
    val high=maxOf(from,to).coerceAtMost(lines.lastIndex)
    return lines.subList(low,high+1).filter { it.kind!=PatchKind.Hunk }
}

@Composable
fun ChangesStrip(entry:ChangesEntry) {
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp).padding(bottom=3.dp)
        .clip(form.panel).background(colors.surfaceContainer)
        .clickable(enabled=entry.enabled,role=Role.Button,onClick=entry.open)
        .heightIn(min=if (form.style==Design.Material) 52.dp else 48.dp)
        .padding(horizontal=12.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Icon(icons.Difference,null,Modifier.size(18.dp),
            tint=if (entry.enabled) colors.primary else colors.onSurfaceVariant)
        // Why it is off is the thread's own quiet line above; said here too it stood there twice.
        Text(entry.text,Modifier.weight(1f),style=type.labelLarge,color=colors.onSurfaceVariant,
            maxLines=1,overflow=TextOverflow.Ellipsis)
        if (entry.enabled) Icon(icons.ChevronRight,tr("Open the changes"),Modifier.size(18.dp),
            tint=colors.onSurfaceVariant)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ChangesPage(view:ChangesView,draft:String,open:(ChangeFile?)->Unit,read:()->Unit,send:(String)->Unit,
                write:(List<String>)->Unit,wrapChange:(Boolean)->Unit,commit:(List<String>,String,Boolean)->Unit,
                push:()->Unit,undo:(Boolean)->Unit,cancel:()->Unit,back:()->Unit,refresh:()->Unit,
                typed:(String)->Unit) {
    var sheet by remember { mutableStateOf(false) }
    val message=view.message
    var turned by remember { mutableStateOf(emptySet<String>()) }
    var offer by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf("") }
    val rows=view.changes?.files.orEmpty()
    // A drafted message steps in only where it is welcome: words typed here are asked about first.
    LaunchedEffect(view.written) {
        if (view.written.isEmpty()) return@LaunchedEffect
        read()
        if (message.isBlank()) typed(view.written) else offer=view.written
    }
    // A lambda, not a function reference: a reference stays the one of the first draw, with no file open.
    val step={ if (view.file!=null) open(null) else back() }
    BackHandler(onBack=step)
    Column(Modifier.fillMaxSize()) {
        ChangesHead(view,step,refresh,open)
        if (view.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        // Away or locked, the reason below already says why the computer did not answer.
        if (view.error!=null && view.reason.isBlank()) WorkFailure(view.error,refresh)
        if (view.reason.isNotBlank()) Text(view.reason,Modifier.fillMaxWidth().padding(horizontal=18.dp)
            .semantics { liveRegion=LiveRegionMode.Polite },style=type.bodySmall,color=colors.onSurfaceVariant)
        if (view.refusal.isNotBlank()) SelectionContainer {
            Text(view.refusal,Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp)
                .clip(form.panel).background(colors.surfaceContainer).padding(12.dp),
                style=type.bodySmall.copy(fontFamily=FontFamily.Monospace),color=colors.error)
        }
        val file=view.file
        when {
            file!=null -> PatchPage(view,file,draft,send,wrapChange)
            view.changes==null && !view.loading ->
                Text(tr("No changes to show."),Modifier.padding(18.dp),style=type.bodyMedium,
                    color=colors.onSurfaceVariant)
            else -> Column(Modifier.weight(1f)) {
                LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(horizontal=18.dp,vertical=6.dp)) {
                    items(rows,key={it.id}) { row -> ChangeRow(row) { open(row) } }
                    if (view.changes!=null && rows.isEmpty() && view.changes.more==0) item {
                        Text(tr("Nothing to commit."),style=type.bodyMedium,color=colors.onSurfaceVariant)
                    }
                    if (view.changes!=null && leftOut(view.changes)) item {
                        Text(tr("Some files were left out."),Modifier.padding(top=8.dp),style=type.bodySmall,
                            color=colors.onSurfaceVariant)
                    }
                }
                // The undo question names files, so the list is asked again as it opens.
                ChangesActions(view,rows,{ turned=emptySet();sheet=true },{ if (it!="push") refresh();ask=it })
            }
        }
        if (view.note.isNotBlank()) Text(view.note,Modifier.fillMaxWidth().padding(horizontal=18.dp)
            .padding(bottom=8.dp),style=type.bodySmall,color=colors.onSurfaceVariant)
        ChangesAsk(view.changes,view.loading,ask,{ ask="" },push,undo)
    }
    if (sheet && view.changes!=null) CommitSheet(rows,message,turned,view,
        typed,{ turned=if (it in turned) turned-it else turned+it },cancel,{ sheet=false },write,
        { commit(commitIds(rows,turned),message,false);sheet=false },
        { commit(commitIds(rows,turned),message,true);sheet=false })
    if (offer.isNotBlank()) AlertDialog({ offer="" },title={ Text(tr("Use the written message?")) },
        text={ Text(offer,style=type.bodyMedium) },
        dismissButton={ TextButton({ offer="" }) { Text(tr("Keep my words")) } },
        confirmButton={ TextButton({ typed(offer);offer="" }) { Text(tr("Use it")) } })
}

@Composable
private fun ChangesHead(view:ChangesView,back:()->Unit,refresh:()->Unit,open:(ChangeFile?)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=5.dp,vertical=1.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        IconButton(back) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack,
                if (view.file!=null) tr("Back to files") else tr("Back to thread"))
        }
        Column(Modifier.weight(1f)) {
            Text(view.file?.path?.substringAfterLast('/') ?: view.changes?.branch?.ifBlank { tr("Changes") }
                ?: tr("Changes"),style=type.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            val shown=view.changes
            val one=view.file
            Text(when { shown==null -> ""; one==null -> changesTotal(shown); one.secret -> ""
                else -> "+${one.added}    −${one.removed}" },style=type.labelMedium,maxLines=1,
                overflow=TextOverflow.Ellipsis,color=colors.onSurfaceVariant)
        }
        val file=view.file
        if (file==null) IconButton(refresh) { Icon(icons.Refresh,tr("Ask the computer again")) }
        else {
            val files=view.changes?.files.orEmpty()
            val at=files.indexOfFirst { it.id==file.id }
            IconButton({ open(files[at-1]) },enabled=at>0) { Icon(icons.ChevronLeft,tr("Previous file")) }
            IconButton({ open(files[at+1]) },enabled=at>=0 && at<files.lastIndex) {
                Icon(icons.ChevronRight,tr("Next file"))
            }
        }
    }
}

@Composable
private fun ChangeRow(file:ChangeFile,open:()->Unit) {
    val (letter,word)=changeMark(file.status)
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=open).heightIn(min=52.dp)
        .padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(11.dp)) {
        Text(letter,Modifier.size(28.dp).clip(form.action).background(colors.surfaceContainerHigh,form.action)
            .clearAndSetSemantics { contentDescription=word },textAlign=TextAlign.Center,
            style=type.labelLarge,color=colors.onSurfaceVariant)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(file.path.substringAfterLast('/'),style=type.bodyLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
            val folder=folderOf(file.path)
            if (folder.isNotEmpty()) Text(folder,style=type.bodySmall,maxLines=1,
                overflow=TextOverflow.Ellipsis,color=colors.onSurfaceVariant)
            if (file.secret) Text(tr("Not shown on the phone: this looks like a password or a key file"),
                style=type.bodySmall,color=colors.onSurfaceVariant)
        }
        if (file.secret) return@Row
        Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text("+${file.added}",style=type.labelMedium,color=added)
            Text("−${file.removed}",style=type.labelMedium,color=colors.error)
        }
        Icon(icons.ChevronRight,null,Modifier.size(18.dp),tint=colors.onSurfaceVariant)
    }
}

// One row under the list: Commit first, Push only while commits wait, then the last turn's undo or redo.
@Composable
private fun ChangesActions(view:ChangesView,files:List<ChangeFile>,sheet:()->Unit,ask:(String)->Unit) {
    var menu by remember { mutableStateOf(false) }
    val changes=view.changes
    val ready=view.act && view.busy.isEmpty()
    Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=10.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        // Away or locked, the reason at the top says it; this hint is only for the missing right.
        if (!view.act && view.reason.isBlank()) AccessHint()
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(sheet,enabled=ready && files.isNotEmpty(),shape=form.action,
                modifier=Modifier.heightIn(min=48.dp)) { Text(tr("Commit")) }
            if (changes!=null && pushable(changes)) OutlinedButton({ ask("push") },enabled=ready,
                shape=form.action,modifier=Modifier.heightIn(min=48.dp)) { Text(tr("Push")) }
            if (changes!=null && turnKnown(changes)) Box {
                TextButton({ menu=true },enabled=ready,shape=form.action) {
                    Text(tr("History"))
                    Icon(icons.ExpandMore,tr("Undo or redo the last turn"))
                }
                DropdownMenu(menu,{ menu=false },shape=form.panel) {
                    if (changes.redo) DropdownMenuItem({ Text(tr("Redo")) },{ menu=false;ask("redo") },
                        leadingIcon={ Icon(Icons.AutoMirrored.Outlined.Redo,null) })
                    else DropdownMenuItem({ Text(undoLabel(changes.turn)) },{
                        menu=false;ask("undo")
                    },leadingIcon={ Icon(Icons.AutoMirrored.Outlined.Undo,null) })
                }
            }
            if (view.busy.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                CircularProgressIndicator(Modifier.size(15.dp),strokeWidth=2.dp)
                Text(changeWords(view.busy),style=type.labelMedium,color=colors.onSurfaceVariant)
            }
        }
    }
}

private fun changeWords(busy:String)=when (busy) {
    "commit" -> tr("Committing")
    "both" -> tr("Committing and pushing")
    "message" -> tr("Writing the message")
    "push" -> tr("Pushing")
    else -> tr("Putting it back")
}

// Push, undo and redo are each asked once, in the phone's own words about what leaves or comes back.
@Composable
private fun ChangesAsk(changes:Changes?,loading:Boolean,ask:String,dismiss:()->Unit,push:()->Unit,
                       undo:(Boolean)->Unit) {
    val files=changes?.turn ?: 0
    when (ask) {
        "push" -> AlertDialog(dismiss,title={ Text(tr("Push these commits?")) },
            text={ Text(changes?.let(::pushQuestion).orEmpty()) },
            dismissButton={ TextButton(dismiss) { Text(tr("Cancel")) } },
            confirmButton={ TextButton({ dismiss();push() }) { Text(tr("Push")) } })
        "undo","redo" -> {
          val redo=asksRedo(ask,changes)
          AlertDialog(dismiss,
            title={ Text(if (redo) tr("Redo the last turn?") else tr("Undo the last turn?")) },
            text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (files>0) Text(turnQuestion(files,redo))
                    if (changes!=null) {
                        for (note in turnNotes(changes,redo)) Text(note)
                        val names=changes.turnFiles.orEmpty()
                        if (names.isNotEmpty()) Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            for (path in names) Text(path,style=type.bodySmall,color=colors.onSurface)
                            if (files>names.size) Text(trf("and %d more",files-names.size),style=type.bodySmall)
                        }
                    }
                }
            },
            dismissButton={ TextButton(dismiss) { Text(tr("Cancel")) } },
            confirmButton={ TextButton({ dismiss();undo(redo) },enabled=!loading && files>0) {
                Text(if (redo) tr("Redo") else tr("Undo"))
            } })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommitSheet(files:List<ChangeFile>,message:String,turned:Set<String>,view:ChangesView,
                        change:(String)->Unit,leave:(String)->Unit,cancel:()->Unit,dismiss:()->Unit,
                        write:(List<String>)->Unit,commit:()->Unit,both:()->Unit) {
    val ready=view.act && view.busy.isEmpty() && message.isNotBlank() && commitIds(files,turned).isNotEmpty()
    ModalBottomSheet(dismiss,shape=form.shape(form.dialog),
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=18.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(tr("Commit"),style=type.titleLarge)
            if (view.reason.isNotBlank()) Text(view.reason,style=type.bodySmall,color=colors.onSurfaceVariant)
            OutlinedTextField(message,{ if (it.length<=4000) change(it) },Modifier.fillMaxWidth(),
                label={ Text(tr("Commit message")) },shape=form.panel,maxLines=8,enabled=view.busy.isEmpty())
            if (view.busy=="message") Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                CircularProgressIndicator(Modifier.size(15.dp),strokeWidth=2.dp)
                Text(tr("Writing the message"),Modifier.weight(1f),style=type.labelMedium,
                    color=colors.onSurfaceVariant)
                TextButton(cancel,shape=form.action) { Text(tr("Cancel")) }
            } else TextButton({ write(commitIds(files,turned)) },
                enabled=view.act && view.busy.isEmpty() && commitIds(files,turned).isNotEmpty(),
                shape=form.action) { Text(tr("Write it for me")) }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(tr("Commit these files"),Modifier.weight(1f),style=type.titleMedium)
                Text(trf("%d of %d",commitIds(files,turned).size,files.size),style=type.labelMedium,
                    color=colors.onSurfaceVariant)
            }
            LazyColumn(Modifier.heightIn(max=280.dp)) {
                items(files,key={it.id}) { file ->
                    val (letter,word)=changeMark(file.status)
                    Row(Modifier.fillMaxWidth().clickable(role=Role.Checkbox) { leave(file.id) }
                        .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Checkbox(inCommit(file,turned),null,enabled=view.busy.isEmpty())
                        Column(Modifier.weight(1f)) {
                            Text(file.path.substringAfterLast('/'),style=type.bodyMedium,maxLines=1,
                                overflow=TextOverflow.Ellipsis)
                            Text(folderOf(file.path).ifEmpty { word },style=type.bodySmall,
                                color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        Text(letter,Modifier.semantics { contentDescription=word },style=type.labelMedium,
                            color=colors.onSurfaceVariant)
                    }
                }
            }
            if (view.note.isNotBlank()) Text(view.note,style=type.bodySmall,color=colors.onSurfaceVariant)
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Button(both,enabled=ready,shape=form.action,modifier=Modifier.heightIn(min=48.dp)) {
                    Text(tr("Commit and push"))
                }
                OutlinedButton(commit,enabled=ready,shape=form.action,modifier=Modifier.heightIn(min=48.dp)) {
                    Text(tr("Commit"))
                }
            }
        }
    }
}

// One file's diff: the same monospace a code block in a chat wears, added and removed told apart by
// sign and colour, hunk heads as separators, and the whole block going sideways together. A tap picks
// the lines, and "Ask about this" hands them to the thread as a quote.
@Composable
private fun PatchPage(view:ChangesView,file:ChangeFile,draft:String,send:(String)->Unit,
                      wrapChange:(Boolean)->Unit) {
    val code=type.bodyMedium.copy(fontFamily=FontFamily.Monospace)
    val patch=view.patch
    val info=remember(patch) { parsePatchInfo(patch?.text.orEmpty()) }
    val lines=info.lines
    var first by remember(file.id) { mutableStateOf(-1) }
    var last by remember(file.id) { mutableStateOf(-1) }
    val sideways=rememberScrollState()
    val width=if (view.wrap) 0 else patchWidth(lines)
    val picked=patchRange(lines,first,last)
    val green=added
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal=18.dp).padding(bottom=6.dp)) {
            val was=info.from.ifBlank { file.from }
            Text(if (was.isNotBlank() && was!=file.path) trf("Was %s, now %s",was,file.path) else file.path,
                style=type.bodySmall,color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            if (file.truncated || patch?.truncated==true)
                Text(tr("The computer sent only the start of this patch."),style=type.bodySmall,
                    color=colors.onSurfaceVariant)
        }
        when {
            patch==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            patch.secret -> PatchNote(tr("Not shown on the phone: this looks like a password or a key file"))
            patch.binary -> PatchNote(tr("This file holds bytes, not words, so there is nothing to read."))
            lines.isEmpty() -> PatchNote(tr("The file is empty on both sides."))
            else -> {
                Row(Modifier.fillMaxWidth().padding(horizontal=18.dp).heightIn(min=48.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(tr("Wrap lines"),Modifier.weight(1f),style=type.bodyMedium)
                    Switch(view.wrap,{ wrapChange(it) })
                }
                HorizontalDivider(color=colors.outlineVariant)
                SelectionContainer {
                    LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(lines,key={index,_ -> index}) { index,line ->
                            if (line.kind==PatchKind.Hunk) Column(Modifier.fillMaxWidth()
                                .background(colors.surfaceContainerHigh)) {
                                HorizontalDivider(color=colors.outlineVariant)
                                Text(line.text,Modifier.padding(horizontal=18.dp,vertical=5.dp),
                                    style=type.labelMedium,color=colors.onSurfaceVariant,maxLines=1,
                                    overflow=TextOverflow.Ellipsis)
                            } else {
                                val chosen=first>=0 && index in minOf(first,last)..maxOf(first,last)
                                Text(patchRow(line,width),
                                    Modifier.then(if (view.wrap) Modifier.fillMaxWidth()
                                        else Modifier.horizontalScroll(sideways))
                                        .background(if (chosen) colors.secondaryContainer else when (line.kind) {
                                            PatchKind.Add -> green.copy(.10f)
                                            PatchKind.Del -> colors.error.copy(.10f)
                                            else -> Color.Transparent
                                        })
                                        .clickable(role=Role.Checkbox) {
                                            if (first<0) { first=index;last=index } else last=index
                                        }.semantics { selected=chosen }.padding(horizontal=18.dp,vertical=12.dp),
                                    style=code,softWrap=view.wrap,color=when (line.kind) {
                                        PatchKind.Add -> green
                                        PatchKind.Del -> colors.error
                                        else -> colors.onSurfaceVariant
                                    })
                            }
                        }
                    }
                }
                if (first>=0) Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(linesPicked(picked.size),Modifier.weight(1f),style=type.labelLarge,
                        color=colors.onSurfaceVariant)
                    TextButton({ first=-1;last=-1 },enabled=view.busy.isEmpty()) { Text(tr("Clear")) }
                    Button({ send(draft.quoteInDraft(patchQuote(file.path,picked))) },
                        enabled=view.busy.isEmpty() && picked.isNotEmpty(),shape=form.action,
                        modifier=Modifier.heightIn(min=48.dp)) { Text(tr("Ask about this")) }
                }
            }
        }
    }
}

@Composable
private fun PatchNote(text:String) {
    Text(text,Modifier.padding(18.dp),style=type.bodyMedium,color=colors.onSurfaceVariant)
}

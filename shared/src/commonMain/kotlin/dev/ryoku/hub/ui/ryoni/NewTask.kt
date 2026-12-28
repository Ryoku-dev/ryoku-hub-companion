package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// What a new thread starts with. An empty model or effort is the desktop's own choice.
data class NewChoice(val project:String="",val model:String="",val modelName:String="",val effort:String="",
                     val access:Access=Access.Default)

// What the computer gives a new thread when nothing is chosen. An empty part is one it did not tell.
data class ThreadDefault(val model:String="",val effort:String="",val access:String="")

// A part left to the computer reads as what the computer will use, or by the one name when it did not say.
internal fun ThreadDefault.modelWord() = model.ifEmpty { tr("Desktop default") }
internal fun ThreadDefault.accessWord(chosen:Access) =
    accessTitle(Access.entries.firstOrNull { chosen==Access.Default && it.id==access } ?: chosen)
// The line under "Desktop default" in the sheets.
internal fun ThreadDefault.modelLine() = listOf(model,if (effort.isEmpty()) "" else effortTitle(effort))
    .filter { model.isNotEmpty() && it.isNotEmpty() }.joinToString(" · ")
internal fun ThreadDefault.accessLine() = Access.entries.firstOrNull { it!=Access.Default && it.id==access }
    ?.let { accessTitle(it)+". "+accessNote(it) } ?: accessNote(Access.Default)

// What the page shows and sends for a remembered choice. Something that is gone, or that this computer
// cannot take, falls back without a word; the remembered choice itself is left for when it can.
fun NewChoice.fitted(projects:List<Project>,engines:List<EngineChoice>?,version:Int,approvals:Boolean):NewChoice {
    // A list that has not come, or holds nothing, says nothing about the chosen model.
    val picked=engines?.firstOrNull { it.id==model }
    val gone=model.isNotEmpty() && picked==null && !engines.isNullOrEmpty()
    val kept=if (gone) "" else model
    return NewChoice(
        project=projects.firstOrNull { it.id==project }?.id ?: "local",
        model=kept,
        modelName=if (kept.isEmpty()) "" else picked?.name ?: modelName,
        effort=if (version<2 || kept.isEmpty() || picked!=null && effort !in picked.efforts) "" else effort,
        access=if (version<2 || !approvals) Access.Default else access)
}

fun effortTitle(level:String):String =
    if (level=="xhigh") tr("Extra high") else level.replaceFirstChar { it.uppercase() }

@Composable
fun NewTaskPage(
    text:String, edit:(String)->Unit, media:PromptMedia, projects:List<Project>, engines:List<EngineChoice>?,
    choice:NewChoice, choose:(NewChoice)->Unit, version:Int, approvals:Boolean, note:String, error:String?,
    starting:Boolean, busy:Boolean, start:()->Unit, back:()->Unit,
    // With more than one paired computer: which one the thread is for, as id, name and what is wrong with it.
    computer:String="", computers:List<Triple<String,String,String>> = emptyList(), pick:(String)->Unit={},
    defaults:ThreadDefault=ThreadDefault(),
    attachments:@Composable ()->Unit
) {
    val shown=choice.fitted(projects,engines,version,approvals)
    val focus=remember { FocusRequester() }
    var menu by remember { mutableStateOf("") }
    val later=rememberAfterKeyboard()
    fun show(sheet:String) = later { menu=sheet }
    val locked=starting || busy
    val ready=(text.isNotBlank() || media.count>0) && !locked
    val model=engines?.firstOrNull { it.id==shown.model }
    var field by remember { mutableStateOf(TextFieldValue(text,TextRange(text.length))) }
    val current=if (field.text==text) field else TextFieldValue(text,TextRange(text.length))
    SideEffect { if (field!=current) field=current }
    fun send() { if (ready) start() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,tr("Back")) }
            Text(tr("New thread"),Modifier.weight(1f).padding(start=4.dp).semantics { heading() },style=type.titleLarge,
                maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        if (starting) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        if (note.isNotBlank()) Text(note,Modifier.padding(horizontal=20.dp,vertical=2.dp),style=type.bodySmall,
            color=colors.onSurfaceVariant)
        if (error!=null) Text(error,Modifier.padding(horizontal=20.dp,vertical=4.dp)
            .semantics { liveRegion=LiveRegionMode.Polite },style=type.bodyMedium,color=colors.primary)
        val large=type.bodyLarge.copy(fontSize=19.sp,lineHeight=28.sp)
        BasicTextField(current,{ next ->
            if (next.text.length<=24000) { field=next;edit(next.text) }
        },Modifier.weight(1f).fillMaxWidth().padding(horizontal=20.dp,vertical=10.dp).focusRequester(focus)
            .onPreviewKeyEvent {
                if (it.isCtrlPressed && it.key==Key.Enter) {
                    if (it.type==KeyEventType.KeyUp) send()
                    true
                } else false
            }.semantics { contentDescription=tr("Message Ryoni") },
            readOnly=locked,cursorBrush=SolidColor(colors.primary),textStyle=large.copy(color=colors.onSurface),
            decorationBox={ inner ->
                Box(Modifier.fillMaxSize()) {
                    if (text.isEmpty()) Text(tr("What should Ryoni do?"),style=large,color=colors.onSurfaceVariant)
                    inner()
                }
            })
        LaunchedEffect(Unit) { focus.requestFocus() }
        if (media.count>0) Box(Modifier.padding(horizontal=16.dp)) { attachments() }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val project=projects.firstOrNull { it.id==shown.project }
            if (computers.size>1) Choice(icons.Computer,tr("Computer"),
                computers.firstOrNull { it.first==computer }?.second.orEmpty(),false,!locked) { show("computer") }
            Choice(if (project?.local!=false) icons.Forum else icons.Folder,tr("Project"),project?.name ?: tr("No project"),
                shown.project!="local",!locked) { show("project") }
            Choice(icons.Tune,tr("Model"),if (shown.model.isEmpty()) defaults.modelWord()
                else listOf(model?.engine.orEmpty(),shown.modelName).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                shown.model.isNotEmpty(),!locked) { show("model") }
            if (version>=2 && !model?.efforts.isNullOrEmpty()) Choice(icons.Speed,tr("Effort"),
                if (shown.effort.isEmpty()) tr("Model default") else effortTitle(shown.effort),
                shown.effort.isNotEmpty(),!locked) { show("effort") }
            if (version>=2) Choice(icons.Shield,tr("Access"),defaults.accessWord(shown.access),
                shown.access!=Access.Default,!locked) { show("access") }
        }
        Row(Modifier.fillMaxWidth().padding(start=8.dp,end=16.dp,top=2.dp,bottom=8.dp),
            verticalAlignment=Alignment.CenterVertically) {
            IconButton({show("add")},enabled=!locked) { Icon(icons.Add,tr("Add context")) }
            media.dictate?.let { dictate -> IconButton(dictate,enabled=!locked) { Icon(icons.MicNone,tr("Dictate")) } }
            Spacer(Modifier.weight(1f))
            Button(::send,enabled=ready,shape=form.action,modifier=Modifier.heightIn(min=48.dp)) {
                Text(if (starting) tr("Starting…") else tr("Start\u0004action"))
            }
        }
    }
    fun close() { menu="" }
    when (menu) {
        "add" -> AddContext(media,::close)
        "computer" -> ChoiceSheet(tr("Computer"),::close) {
            for ((id,label,trouble) in computers) ChoiceRow(label,trouble,id==computer) { close();pick(id) }
        }
        "project" -> ProjectPicker(tr("Project"),projects,shown.project,::close) { choose(choice.copy(project=it)) }
        "model" -> ModelSheet(engines,defaults,shown.model,::close) { id,name ->
            choose(choice.copy(model=id,modelName=name,effort=if (id==shown.model) shown.effort else ""))
        }
        "effort" -> ChoiceSheet(tr("Effort"),::close) {
            for (level in listOf("")+model?.efforts.orEmpty())
                ChoiceRow(if (level.isEmpty()) tr("Model default") else effortTitle(level),"",level==shown.effort) {
                    close();choose(choice.copy(effort=level))
                }
        }
        "access" -> ChoiceSheet(tr("Access"),::close) {
            if (!approvals) AccessHint()
            for (access in Access.entries)
                ChoiceRow(accessTitle(access),if (access==Access.Default) defaults.accessLine() else accessNote(access),
                    access==shown.access,approvals || access==Access.Default) {
                    close();choose(choice.copy(access=access))
                }
        }
    }
}

// One small choice under the words. A default reads quiet; only a changed one takes the full ink.
@Composable
private fun Choice(icon:ImageVector,label:String,value:String,changed:Boolean,enabled:Boolean,open:()->Unit) {
    val ink=if (changed) colors.onSurface else colors.onSurfaceVariant
    AssistChip(open,enabled=enabled,shape=form.action,
        label={ Text(value,Modifier.widthIn(max=190.dp),maxLines=1,overflow=TextOverflow.Ellipsis) },
        leadingIcon={ Icon(icon,label,Modifier.size(18.dp)) },
        colors=AssistChipDefaults.assistChipColors(labelColor=ink,leadingIconContentColor=ink))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(title:String,dismiss:()->Unit,rows:@Composable ColumnScope.()->Unit) {
    ModalBottomSheet(dismiss,shape=form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=18.dp)
            .padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(title,style=type.titleLarge)
            rows()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(engines:List<EngineChoice>?,defaults:ThreadDefault,selected:String,dismiss:()->Unit,
                       choose:(String,String)->Unit) {
    var query by remember { mutableStateOf("") }
    val rows=remember(engines,query) {
        engines.orEmpty().filter { (it.engine+" "+it.name).contains(query.trim(),true) }.sortedByDescending { it.preferred }
    }
    ModalBottomSheet(dismiss,shape=form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=14.dp),
            verticalArrangement=Arrangement.spacedBy(9.dp)) {
            Text(tr("Model"),style=type.titleLarge)
            if (engines.orEmpty().size>5) OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),shape=form.panel,
                leadingIcon={Icon(icons.Search,null)},singleLine=true,placeholder={Text(tr("Find a model or engine"))})
            if (engines==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=390.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if (query.isBlank()) item {
                    ChoiceRow(tr("Desktop default"),defaults.modelLine().ifEmpty {
                        engines?.firstOrNull { it.preferred }?.engine ?: tr("Use Ryoni settings") },
                        selected.isEmpty()) { dismiss();choose("","") }
                }
                if (query.isNotBlank() && rows.isEmpty()) item { Text(tr("No matches"),Modifier.padding(16.dp)) }
                items(rows) { option ->
                    ChoiceRow(option.name,if (option.engine==option.name) "" else option.engine,selected==option.id) {
                        dismiss();choose(option.id,option.name)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(label:String,detail:String,selected:Boolean,enabled:Boolean=true,choose:()->Unit) {
    Surface(onClick=choose,enabled=enabled,shape=form.panel,
        color=if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
        modifier=Modifier.semantics { this.selected=selected }) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=14.dp,vertical=11.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label,style=type.titleSmall,color=if (enabled) colors.onSurface else colors.onSurfaceVariant)
                if (detail.isNotEmpty()) Text(detail,style=type.bodySmall,color=colors.onSurfaceVariant)
            }
            if (selected) Icon(icons.Check,tr("Selected"),tint=colors.primary)
        }
    }
}

// Asked before words from somewhere else take the place of the ones already typed for a new thread.
@Composable
fun ReplaceDraft(dismiss:()->Unit,replace:()->Unit) =
    Confirm(tr("Replace your draft?"),tr("Your new thread already holds other words."),tr("Replace"),dismiss,accept=replace)

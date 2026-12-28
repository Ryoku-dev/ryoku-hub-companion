package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Composer(entry:ThreadItem,chat:Transcript?,editor:ThreadEditor,focus:FocusRequester,
                      attachments:@Composable ()->Unit) {
    val info=chat?.progress ?: ProgressInfo()
    val busy=chat?.busy==true
    val waiting=editor.pending
    // A desktop from version 2 keeps an order the phone gave it, so a picture can wait on the phone
    // while a turn runs, and a draft open there no longer holds a send here.
    val holds=editor.version>=2
    val media=editor.media
    val text=editor.draft
    val content=text.isNotBlank() || media.count>0
    var steering by remember(busy) { mutableStateOf(false) }
    val verb=sendVerb(busy,steering,media.count)
    val ready=content && !waiting && editor.allows(verb) &&
        (holds || (chat?.hasDraft==false && (!busy || media.count==0)))
    var menu by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(false) }
    val haptics=LocalHapticFeedback.current
    val model=info.model.ifBlank {entry.model}.ifBlank {tr("Model")}
    val ink by animateColorAsState(if (selected) colors.primary.copy(.56f) else colors.outlineVariant.copy(.55f),tween(form.press))
    val suggestions=remember(info.commands,text) { info.suggestions(text) }
    val shape=form.shape(form.dialog)
    fun send() {
        if (!ready) return
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        editor.action(ThreadAction(verb,text))
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (chat!=null && chat.queue.isNotEmpty()) QueuePanel(chat.queue,editor)
        if (!holds && chat?.hasDraft==true) Text(tr("Finish the draft open on your computer to send here."),color = colors.primary,style = type.bodySmall)
        if (!holds && media.count>0 && busy) Text(tr("Images and files can be sent once this turn finishes."),style = type.bodySmall)
        if (suggestions.isNotEmpty()) Surface(shape = form.panel,color = colors.surfaceContainerHigh) {
            LazyColumn(Modifier.heightIn(max = 156.dp)) {
                items(suggestions) { cmd ->
                    Row(Modifier.fillMaxWidth().clickable { editor.edit("/"+cmd.name+" "); focus.requestFocus() }
                        .padding(12.dp),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("/"+cmd.name,style = type.labelLarge,color = colors.primary)
                        Text(cmd.description,maxLines = 1,overflow = TextOverflow.Ellipsis,style = type.bodySmall)
                    }
                }
            }
        }
        Surface(shape=shape,color=colors.surfaceContainer,border=BorderStroke(1.dp,ink),
            shadowElevation=if (form.style==Design.Adwaita) 2.dp else 0.dp) {
            Column(Modifier.fillMaxWidth().padding(3.dp)) {
                if (media.count>0) attachments()
                var field by remember { mutableStateOf(TextFieldValue(text,TextRange(text.length))) }
                val current=if (field.text==text) field else TextFieldValue(text,TextRange(text.length))
                SideEffect { if (field!=current) field=current }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom) {
                    IconButton({menu="add"},enabled=!waiting) { Icon(icons.Add,tr("Add context")) }
                    BasicTextField(current,{ next ->
                        if (next.text.length<=24000) { field=next;editor.edit(next.text) }
                    },Modifier.weight(1f).focusRequester(focus)
                        .onFocusChanged { selected=it.hasFocus }.onPreviewKeyEvent {
                            if (it.isCtrlPressed && it.key==Key.Enter) {
                                if (it.type==KeyEventType.KeyUp) send()
                                true
                            } else false
                        }.semantics { contentDescription=tr("Message Ryoni") },
                        readOnly=editor.pending,maxLines=5,
                        cursorBrush = SolidColor(colors.primary),textStyle = type.bodyLarge.copy(color=colors.onSurface),
                        decorationBox = { inner ->
                            Box(Modifier.heightIn(min=48.dp).padding(vertical=10.dp),contentAlignment=Alignment.CenterStart) {
                                if (text.isEmpty()) Text(when {
                                    !busy -> tr("Message Ryoni")
                                    steering -> tr("Steer reply")
                                    else -> tr("Follow up")
                                },style=type.bodyLarge,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                                inner()
                            }
                        })
                    if (!busy) {
                        val choose=trf("Choose model or effort, %s %s",model,info.effort)
                        WhyOff(editor.whyNot("model"),choose) {
                            IconButton({menu="models";editor.loadModels()},enabled=editor.allows("model")) {
                                Icon(icons.Tune,choose,Modifier.size(21.dp),
                                    tint=colors.onSurfaceVariant.copy(if (editor.allows("model")) 1f else .38f))
                            }
                        }
                    } else {
                        if (content && media.count==0) TextButton({steering=!steering},shape=form.action,contentPadding=PaddingValues(horizontal=4.dp)) {
                            Text(if (steering) tr("Steer") else tr("Queue"),maxLines=1)
                            Icon(icons.SwapVert,tr("Switch between steering and queuing"),Modifier.size(15.dp))
                        }
                        WhyOff(editor.whyNot("stop"),tr("Stop response")) {
                            IconButton({editor.action(ThreadAction("stop"))},enabled=!waiting && editor.allows("stop")) {
                                Icon(icons.StopCircle,tr("Stop response"),
                                    tint=colors.error.copy(if (editor.allows("stop")) 1f else .38f))
                            }
                        }
                    }
                    if (!busy && media.dictate!=null && !content) {
                        FilledIconButton(media.dictate,enabled=!waiting,shape=form.action,
                            colors=IconButtonDefaults.filledIconButtonColors(containerColor=colors.primaryContainer,
                                contentColor=colors.onPrimaryContainer)) {
                            Icon(icons.MicNone,tr("Dictate"),Modifier.size(22.dp))
                        }
                    } else if (!busy || content) FilledIconButton(::send,enabled=ready,shape=form.action) {
                        Crossfade(sendLook(verb,editor.live),animationSpec=tween(form.press)) { mode ->
                            // While the computer is quiet the phone takes the words and sends them later.
                            val word=when(mode) {
                                "queue" -> tr("Queue follow-up")
                                "steer" -> tr("Steer this turn")
                                "later" -> trf("Send when %s answers",editor.name)
                                else -> tr("Send")
                            }
                            when(mode) {
                                "queue","later" -> Icon(icons.Schedule,word)
                                "steer" -> Icon(icons.Directions,word)
                                else -> Icon(icons.ArrowUpward,word)
                            }
                        }
                    }
                }
            }
        }
    }
    if (menu=="add") AddContext(media,{menu=""}) { close ->
        if (info.commands.isNotEmpty() && text.isEmpty()) Item(icons.Terminal,tr("Commands"),tr("Browse slash commands"),{
            close();editor.edit("/");focus.requestFocus()
        })
    }
    if (menu=="models") ModelChooser(model,info,editor,{menu=""})
}

// What can go along with the words: the same sheet for a thread and for a new one.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddContext(media:PromptMedia,close:()->Unit,more:@Composable (()->Unit)->Unit={}) {
    ModalBottomSheet(close,shape=form.shape(form.dialog)) {
        Column(Modifier.padding(horizontal=12.dp).padding(bottom=14.dp)) {
            Text(tr("Add context"),Modifier.padding(horizontal=16.dp),style=type.titleLarge)
            if (media.count<2) {
                Item(icons.Photo,tr("Photo"),tr("Choose an image from your phone"),{close();media.photo()})
                Item(icons.AttachFile,tr("File"),tr("Attach text or code"),{close();media.file()})
            } else Item(icons.AttachFile,tr("Two files attached"),tr("Remove one to add another."))
            more(close)
        }
    }
}

@Composable
private fun QueuePanel(queue:List<QueuedMessage>,editor:ThreadEditor) {
    var expanded by remember { mutableStateOf(false) }
    Surface(shape = form.panel,color = colors.surfaceContainer) {
        Column {
            Row(Modifier.fillMaxWidth().clickable { expanded=!expanded }.padding(horizontal = 12.dp,vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icons.Schedule,null,Modifier.size(16.dp),tint=colors.primary)
                Text(trf("%d queued",queue.size),style = type.labelMedium,color=colors.primary)
                Text(queue.first().text,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=type.bodySmall)
                Icon(if (expanded) icons.ExpandLess else icons.ExpandMore,tr("Show queue"),Modifier.size(18.dp))
            }
            if (expanded) LazyColumn(Modifier.heightIn(max = 160.dp)) {
                items(queue) { line ->
                    Row(Modifier.padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(line.text,Modifier.weight(1f),style=type.bodyMedium)
                        if (line.kind in listOf("followUp","steering")) {
                            WhyOff(editor.whyNot("queueEdit"),tr("Move back to composer")) {
                                IconButton({editor.action(ThreadAction("editQueue",line.text,line.kind))},
                                    enabled = !editor.pending && editor.draft.isEmpty() && editor.allows("queueEdit")) { Icon(icons.Edit,tr("Move back to composer")) }
                            }
                            WhyOff(editor.whyNot("queueEdit"),tr("Remove from queue")) {
                                IconButton({editor.action(ThreadAction("remove",line.text,line.kind))},
                                    enabled = !editor.pending && editor.allows("queueEdit")) { Icon(icons.Close,tr("Remove from queue")) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelChooser(model:String,info:ProgressInfo,editor:ThreadEditor,dismiss:()->Unit) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(dismiss,shape=form.shape(form.dialog),sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(tr("Model & effort"),style=type.titleLarge)
                val effort=if (info.effort=="xhigh") tr("Extra high") else info.effort.replaceFirstChar { it.uppercase() }
                Text(listOf(model,effort).filter { it.isNotBlank() }.joinToString(" · "),
                    style=type.bodyMedium,color=colors.onSurfaceVariant)
            }
            if (info.levels.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                info.levels.forEach { level ->
                    FilterChip(level==info.effort,{dismiss();editor.action(ThreadAction("effort",level))},
                        enabled=editor.allows("effort"),
                        label={Text(if (level=="xhigh") tr("Extra high") else level.replaceFirstChar { it.uppercase() })},shape=form.action)
                }
            }
            val rows=editor.models
            when {
                rows==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                rows.isEmpty() -> Text(tr("No other models available for this conversation."),style=type.bodyMedium)
                else -> {
                    if (rows.size>6) OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),
                        placeholder={Text(tr("Find a model or provider"))},singleLine=true,shape=form.panel)
                    val matches=rows.filter { (it.provider+" "+it.name).contains(query.trim(),true) }
                    LazyColumn(Modifier.heightIn(max=420.dp)) {
                        if (matches.isEmpty()) item { Text(tr("No models match your search."),style=type.bodyMedium) }
                        items(matches,key={it.id}) { row ->
                            Row(Modifier.fillMaxWidth().clickable(enabled=!editor.pending && editor.allows("model")) {
                                dismiss();editor.action(ThreadAction("model",row.id))
                            }.padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.name,style=type.titleMedium)
                                    Text(row.provider,style=type.bodySmall,color=colors.onSurfaceVariant)
                                }
                                if (row.current || row.name==model && rows.none {it.current}) Icon(icons.Check,tr("Selected"),tint=colors.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

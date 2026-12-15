package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun ThreadPage(entry:ThreadItem,project:String,chat:Transcript?,text:String,edit:(String)->Unit,send:()->Unit,
               pending:Boolean,stop:()->Unit,back:()->Unit,older:()->Unit,retry:()->Unit,error:String?,
               requests:@Composable ()->Unit = {}) {
    val list = rememberLazyListState()
    val busy = chat?.busy==true
    val ready = chat!=null && !pending && !chat.hasDraft && text.isNotBlank()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp,vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
            Glyph(Icons.AutoMirrored.Outlined.ArrowBack,"Threads",back)
            Column(Modifier.weight(1f)) {
                Text(project,style = type.labelMedium,color = colors.primary,maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text(entry.title,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
            }
            if (busy) IconButton(stop,enabled = !pending) { Icon(icons.StopCircle,"Stop response",tint = colors.error) }
            else Glyph(icons.Refresh,"Refresh chat",retry)
        }
        HorizontalDivider(color = colors.outlineVariant)
        if (error!=null) WorkFailure(error,retry)
        if (pending || (chat==null && error==null)) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (chat!=null && chat.turns.isEmpty() && !busy) {
                Column(Modifier.align(Alignment.Center).padding(28.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                    RyoniMark(colors.primary,Modifier.size(60.dp))
                    Text("What are we working on?",Modifier.padding(top = 16.dp),style = type.titleLarge)
                }
            }
            LazyColumn(Modifier.fillMaxSize(),state = list,reverseLayout = true,contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (chat!=null) {
                    item("requests") { requests() }
                    if (chat.stream.isNotBlank()) item("stream") { Answer(chat.stream,"") }
                    items(chat.turns.asReversed(),key = {it.id}) { line ->
                        if (line.mine) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End) {
                            Column(Modifier.fillMaxWidth(.88f),horizontalAlignment = Alignment.End) {
                                SelectionContainer {
                                    Text(line.text,Modifier.background(colors.primaryContainer,form.panel).padding(14.dp),
                                        style = type.bodyLarge,color = colors.onPrimaryContainer)
                                }
                                Text(line.time,Modifier.padding(top = 4.dp),color = colors.onSurfaceVariant,style = type.labelSmall)
                            }
                        } else Answer(line.text,line.time)
                    }
                    if (chat.more) item("earlier") {
                        TextButton(older,enabled = !pending,modifier = Modifier.fillMaxWidth()) { Text("Earlier messages") }
                    }
                }
            }
        }
        LaunchedEffect(chat?.turns?.lastOrNull()?.id,busy) { if (list.firstVisibleItemIndex==0) list.scrollToItem(0) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (chat!=null) {
                if (chat.queued.isNotEmpty()) Text("Queued · "+chat.queued.last(),style = type.labelLarge,
                    color = colors.onSurfaceVariant,maxLines = 2,overflow = TextOverflow.Ellipsis)
                if (chat.hasDraft) Text("A draft is open on your computer.",style = type.bodyMedium,color = colors.primary)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(15.dp),strokeWidth = 2.dp)
                Text(if (busy) chat?.status?.ifBlank { "Working…" }.orEmpty() else entry.model,
                    Modifier.weight(1f),style = type.labelMedium,color = colors.onSurfaceVariant,maxLines = 1,overflow = TextOverflow.Ellipsis)
                if (entry.permission.isNotEmpty()) Text(if (entry.permission=="full") "Full access" else "Ask",
                    style = type.labelMedium,color = colors.primary)
            }
            Surface(shape = form.panel,color = colors.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().padding(end = 6.dp),verticalAlignment = Alignment.Bottom) {
                    TextField(text,edit,Modifier.weight(1f),enabled = !pending,maxLines = 6,
                        placeholder = { Text(if (busy) "Queue a follow-up" else "Message Ryoni") },
                        colors = TextFieldDefaults.colors(focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
                    FilledIconButton(send,enabled = ready,shape = form.action,modifier = Modifier.padding(bottom = 4.dp)) {
                        Icon(if (busy) icons.Schedule else Icons.AutoMirrored.Outlined.Send,if (busy) "Queue message" else "Send message")
                    }
                }
            }
        }
    }
}

@Composable
private fun Answer(text:String,time:String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RyoniMark(colors.primary,Modifier.size(19.dp))
            Text("Ryoni",style = type.titleSmall)
            Text(time,style = type.labelSmall,color = colors.onSurfaceVariant)
        }
        SelectionContainer { RyoniText(text) }
    }
}

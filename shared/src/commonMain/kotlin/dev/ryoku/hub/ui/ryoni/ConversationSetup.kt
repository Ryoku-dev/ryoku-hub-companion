package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp

data class EngineChoice(val id:String,val engine:String,val name:String,val preferred:Boolean,val efforts:List<String> = emptyList(),val effort:String="")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageBot(bot:Bot,reviews:Boolean,pending:Boolean,error:String?,dismiss:()->Unit,
              submit:(String,String,String)->Unit) {
    var message by remember { mutableStateOf("") }
    var access by remember(bot.permission) { mutableStateOf(bot.permission) }
    var confirm by remember { mutableStateOf(false) }
    val modes=listOf("read-only" to tr("Read only"),"ask" to tr("Ask first"),"full" to tr("Full access"),"default" to tr("Bot default"))
    ModalBottomSheet({ if (!pending) dismiss() },shape=form.shape(form.dialog),
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(horizontal=18.dp).padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Portrait(bot.portrait,Modifier.size(42.dp))
                Column {
                    Text(bot.name,style=type.titleLarge)
                    Text(bot.status,style=type.labelLarge,color=colors.primary)
                }
            }
            if (pending) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error!=null) Text(error,color=colors.error)
            if (bot.active || !bot.manager) {
                OutlinedTextField(message,{if (it.length<=4000) message=it},Modifier.fillMaxWidth(),
                    placeholder={Text(if (bot.active) tr("Next message or task") else tr("Assign a task"))},maxLines=5,shape=form.panel)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (!bot.manager) Button({submit("task",message.trim(),"")},shape=form.action,
                        enabled=!pending && message.isNotBlank()) {Text(tr("Assign task"))}
                    if (bot.active) FilledTonalButton({submit("queue",message.trim(),"")},shape=form.action,
                        enabled=!pending && message.isNotBlank()) {Text(tr("Queue reply"))}
                }
            }
            if (!bot.manager) Action(if(bot.paused) tr("Resume tasks") else tr("Pause tasks"),
                if(bot.paused) icons.PlayArrow else icons.Pause,filled=false,enabled=!pending) {
                submit(if(bot.paused) "resume" else "pause","","")
            }
            if (bot.active) Action(tr("Stop this reply"),icons.StopCircle,filled=false,enabled=!pending) {submit("cancel","","")}
            Section(tr("Conversation access"))
            when {
                !reviews -> AccessHint()
                !bot.hasChat -> Text(tr("Send a message first to start this conversation."))
                bot.active -> Text(tr("You can change access when this reply finishes."))
                else -> {
                    for ((key,label) in modes) {
                        Row(Modifier.fillMaxWidth().clickable(enabled=!pending) { access=key }.heightIn(min=46.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            RadioButton(access==key,onClick=null)
                            Text(label)
                        }
                    }
                    Action(tr("Apply access"),icons.Check,enabled=!pending && access!=bot.permission) {confirm=true}
                }
            }
        }
    }
    if (confirm) AlertDialog({confirm=false},title={Text(trf("Change access for %s?",bot.name))},shape=form.shape(form.dialog),
        text={Text(when(access) {
            "full" -> tr("This chat will be able to run commands and edit files without asking you first.")
            "default" -> tr("This chat will inherit the bot’s desktop access, which may include full access.")
            else -> trf("Use %s for this conversation on both devices.",modes.first { it.first==access }.second)
        })},
        dismissButton={TextButton({confirm=false}) {Text(tr("Cancel"))}},
        confirmButton={Button({confirm=false;submit("access","",access)},enabled=!pending && !bot.active) {Text(tr("Change access"))}})
}

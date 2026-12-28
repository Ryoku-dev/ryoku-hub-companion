package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The computer's bin. rows is null until it has answered; away is the sentence for a computer that
// does not, because the bin is not kept on the phone.
@Composable
fun DeletedThreads(rows:List<TrashedThread>?,away:String,error:String?,busy:Boolean,stamp:(Long)->String,
                   restore:(TrashedThread)->Unit,retry:()->Unit,back:()->Unit,
                   computers:Map<String,String> = emptyMap()) {
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,tr("Back to workspace")) }
            Text(tr("Deleted threads"),Modifier.weight(1f).semantics { heading() },
                style=type.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        if (error!=null) WorkFailure(error,retry)
        if (busy || (rows==null && away.isBlank() && error==null)) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            away.isNotBlank() && rows.isNullOrEmpty() -> DeskWaiting(away,retry)
            rows==null -> {}
            rows.isEmpty() -> RyoniIntro(tr("No deleted threads"))
            else -> LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(top=6.dp,bottom=20.dp),
                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                // Another computer is away while these answered: said once, above what there is.
                if (away.isNotBlank()) item { Text(away,style=type.bodyMedium,color=colors.onSurfaceVariant) }
                items(rows,key={ ownKey(it.peer,it.id) }) { row ->
                    Row(Modifier.fillMaxWidth().clip(form.panel).background(colors.surfaceContainer)
                        .heightIn(min=64.dp).padding(start=16.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            Text(row.title,style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                            val note=listOf(computers[row.peer].orEmpty(),row.project,stamp(row.deleted)).filter { it.isNotBlank() }.joinToString(" · ")
                            if (note.isNotEmpty()) Text(note,style=type.bodyMedium,color=colors.onSurfaceVariant,
                                maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        TextButton({ restore(row) },enabled=!busy,shape=form.action) { Text(tr("Restore")) }
                    }
                }
            }
        }
    }
}

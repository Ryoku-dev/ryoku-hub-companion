package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class ProjectFile(val id:String,val path:String) {
    val markdown get()=path.substringAfterLast('.',"").lowercase() in listOf("md","mdown","markdown")
}

internal data class FileNode(val path:String,val file:ProjectFile?=null,val count:Int=1)

internal fun projectNodes(files:List<ProjectFile>,folder:String,query:String):List<FileNode> {
    val term=query.trim()
    if (term.isNotEmpty()) return files.filter { it.path.contains(term,true) }.map { FileNode(it.path,it) }
    val prefix=if (folder.isBlank()) "" else "$folder/"
    val children=mutableMapOf<String,FileNode>()
    for (file in files) {
        if (!file.path.startsWith(prefix)) continue
        val name=file.path.removePrefix(prefix)
        if ('/' in name) {
            val key=prefix+name.substringBefore('/')
            children[key]=FileNode(key,count=(children[key]?.count ?: 0)+1)
        } else children[file.path]=FileNode(file.path,file)
    }
    return children.values.sortedWith(compareBy<FileNode> {it.file!=null}.thenBy {it.path.lowercase()})
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ProjectBrowser(project:String,files:List<ProjectFile>?,more:Boolean,selected:ProjectFile?,text:String?,
                   error:String?,open:(ProjectFile?)->Unit,reload:()->Unit,mention:(String)->Unit,close:()->Unit) {
    var folder by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var raw by remember(selected) { mutableStateOf(false) }
    val tree=remember(folder,query,files) { projectNodes(files.orEmpty(),folder,query) }
    val position=rememberLazyListState()
    LaunchedEffect(folder,query) {position.scrollToItem(0)}
    // A lambda, not a function reference: a reference stays the one of the first draw, with no file open.
    val back={
        when {
            selected!=null -> open(null)
            query.isNotEmpty() -> query=""
            folder.isNotEmpty() -> folder=folder.substringBeforeLast('/',"")
            else -> close()
        }
    }
    BackHandler(onBack=back)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Glyph(Icons.AutoMirrored.Outlined.ArrowBack,tr("Back"),back)
            Column(Modifier.weight(1f)) {
                Text(selected?.path?.substringAfterLast('/') ?: tr("Files"),style=type.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(project+if (selected!=null) " / "+selected.path else "",style=type.bodySmall,
                    color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            if (selected!=null) Glyph(icons.AlternateEmail,tr("Mention in thread")) { mention(selected.path) }
            else Glyph(icons.Refresh,tr("Refresh files"),reload)
            Glyph(icons.Close,tr("Return to chat"),close)
        }
        if (error!=null) WorkFailure(error,reload)
        else if (selected==null) {
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=16.dp),singleLine=true,
                shape=form.panel,leadingIcon={Icon(icons.Search,null)},placeholder={Text(trf("Find files in %s",project))},
                trailingIcon={if (query!="") IconButton({query=""}) {Icon(icons.Close,tr("Clear"))}})
            if (query.isBlank()) {
                val scroll=rememberScrollState()
                LaunchedEffect(folder) {scroll.scrollTo(scroll.maxValue)}
                Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal=10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    TextButton({folder=""}) {Text(project)}
                    val parts=folder.split('/').filter {it.isNotEmpty()}
                    parts.forEachIndexed { index,name ->
                        Icon(icons.ChevronRight,null,Modifier.size(16.dp))
                        TextButton({folder=parts.take(index+1).joinToString("/")}) {Text(name)}
                    }
                }
            }
            if (files==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LazyColumn(Modifier.fillMaxSize(),state=position,contentPadding=PaddingValues(bottom=22.dp)) {
                if (tree.isEmpty()) item { Text(if (query.isBlank()) tr("No visible files") else tr("No files match your search"),
                    Modifier.padding(18.dp),color=colors.onSurfaceVariant) }
                items(tree,key={it.path}) { node ->
                    Row(Modifier.fillMaxWidth().clickable {if (node.file==null) folder=node.path else open(node.file)}
                        .heightIn(min=50.dp).padding(horizontal=18.dp,vertical=8.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        val icon=when {
                            node.file==null -> icons.Folder
                            node.file.markdown -> icons.Description
                            else -> icons.Code
                        }
                        Icon(icon,null,Modifier.size(21.dp),tint=if(node.file==null) colors.primary else colors.onSurfaceVariant)
                        Column(Modifier.weight(1f)) {
                            Text(node.path.substringAfterLast('/'),style=type.bodyLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                            if (query.isNotBlank() && '/' in node.path) Text(node.path.substringBeforeLast('/'),style=type.bodySmall,
                                color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        if (node.file==null) {
                            Text(node.count.toString(),style=type.labelMedium,color=colors.onSurfaceVariant)
                            Icon(icons.ChevronRight,null,Modifier.size(18.dp))
                        }
                    }
                }
                if (more) item {Text(tr("Some files were omitted for size."),Modifier.padding(16.dp),style=type.bodySmall)}
            }
        } else if (text==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            if (selected.markdown) Row(Modifier.fillMaxWidth().padding(horizontal=14.dp)) {
                Sections(listOf(tr("Preview"),tr("Source")),if (raw) 1 else 0) {raw=it==1}
            }
            if (text.isEmpty()) Text(tr("Empty file"),Modifier.padding(20.dp),color=colors.onSurfaceVariant)
            else if (selected.markdown && !raw) {
                val blocks=remember(text) {messageBlocks(text)}
                SelectionContainer {
                    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        items(blocks) { part -> MarkdownPart(part) }
                    }
                }
            } else FileSource(text)
        }
    }
}

@Composable
internal fun FileSource(text:String,modifier:Modifier=Modifier.fillMaxSize()) {
    val lines=remember(text) {text.lines().chunked(48).map {it.joinToString("\n")}}
    val horizontal=rememberScrollState()
    SelectionContainer {
        LazyColumn(modifier,contentPadding=PaddingValues(14.dp)) {
            items(lines) { chunk ->
                Text(chunk,Modifier.horizontalScroll(horizontal),softWrap=false,fontFamily=FontFamily.Monospace,
                    style=type.bodyMedium.copy(lineHeight=22.sp))
            }
        }
    }
}

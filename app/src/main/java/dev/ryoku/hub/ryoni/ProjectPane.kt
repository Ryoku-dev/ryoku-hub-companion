package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import androidx.compose.runtime.*
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.CancellationException

@Composable
internal fun ProjectPane(link:LinkClient,peer:Peer,project:Project,mention:(String)->Unit,close:()->Unit) {
    val path="ryoni/projects/"+project.id.ticket()+"/files"
    var files by remember { mutableStateOf<List<ProjectFile>?>(null) }
    var more by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ProjectFile?>(null) }
    var text by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(peer.id,project.id,selected,retry) {
        val file=selected
        if (file==null && files!=null) return@LaunchedEffect
        try {
            if (file==null) {
                val data=link.onDesktop(peer) {
                    val index=json(path)
                    index.rows("files") { ProjectFile(it.getString("id").ticket(),it.getString("path")) } to index.optBoolean("more")
                }
                files=data.first
                more=data.second
            } else text=link.onDesktop(peer) {
                val body=json(path+"/"+file.id.ticket())
                require(body.getString("path")==file.path)
                body.getString("text")
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) {
            if (e is LinkException && e.code in listOf(401,403)) files=null
            error=(e as? LinkException)?.message ?: tr("Couldn’t load this file.")
        }
    }
    ProjectBrowser(project.name,files,more,selected,text,error,open={
        error=null
        text=null
        selected=it
    },reload={
        error=null
        text=null
        if (selected==null) files=null
        retry++
    },mention=mention,close=close)
}

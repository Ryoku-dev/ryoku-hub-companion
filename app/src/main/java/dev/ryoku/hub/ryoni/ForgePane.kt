package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ui.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import dev.ryoku.hub.Pc
import dev.ryoku.hub.trf

@Composable
internal fun ForgePane(link: LinkClient, peer: Peer, project: String, discuss:(String)->Unit, back: () -> Unit) = key(peer.id,project) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    var filter by remember { mutableStateOf(ForgeFilter()) }
    var list by remember { mutableStateOf(ForgeList()) }
    var detail by remember { mutableStateOf<ForgeDetail?>(null) }
    var request by remember { mutableIntStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load(page: Int) {
        error = null
        request = page
    }
    fun close() {
        if (detail == null) back() else {
            detail = null
            load(0)
        }
    }

    BackHandler { close() }
    val selected = detail
    val search = filter
    val page = request
    fun matches() = search == filter && page == request && selected?.item?.number == detail?.item?.number && selected?.tab==detail?.tab
    LaunchedEffect(owner,search,selected?.item?.number,selected?.tab,page,error) {
        if (page == 0 || error != null) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (selected == null && page == 1 && search.query.isNotBlank()) delay(350)
            try {
                val current = list
                if (selected == null) {
                    val result = link.onDesktop(peer) {
                        current.withPage(forge(search.path(project,page,null)),page,search.pulls)
                    }
                    if (!matches()) return@repeatOnLifecycle
                    list = result
                } else {
                    val result = link.onDesktop(peer) {
                        val data = forge(search.path(project,page,selected.item.number,current.repository,selected.tab))
                        selected.withPage(data,page,current.repository,search.pulls)
                    }
                    if (!matches()) return@repeatOnLifecycle
                    detail = result
                    error = result.commentsError
                }
                if (error == null) request = 0
            } catch (e: CancellationException) { throw e }
            catch (e: LinkException) {
                if (!matches()) return@repeatOnLifecycle
                if (e.code == 401 || e.code == 403) {
                    detail = null
                    list = ForgeList()
                    request = 1
                }
                error = when (e.code) {
                    403 -> trf("Unlock your computer and turn on %s.",Pc.ryoni)
                    404 -> tr("Check this repository and your GitHub access in Ryoni.")
                    else -> e.message ?: tr("Couldn't load this repository.")
                }
            } catch(e:Exception) {
                if (matches()) error=tr("This project changed. Refresh the repository list.")
            }
        }
    }
    ForgeBrowser(filter,list,detail,request != 0 && error == null,error,
        change = {
            filter = it
            list = ForgeList()
            load(1)
        },
        open = {
            detail = ForgeDetail(it)
            load(1)
        },
        browser = { url ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context,tr("No browser available."),Toast.LENGTH_SHORT).show()
            } catch (_: SecurityException) {
                Toast.makeText(context,tr("Browser access denied."),Toast.LENGTH_SHORT).show()
            }
        },
        switchTab = { tab ->
            detail=detail?.let { ForgeDetail(it.item,it.body,tab=tab) }
            load(1)
        },
        discuss = discuss, back = ::close, refresh = { load(1) }, retry = { load(request) },
        more = { load((detail?.page ?: list.page) + 1) })
}

@Composable
internal fun Repositories(link:LinkClient,peer:Peer,data:WorkIndex,project:String,refresh:Int,
                          discuss:(String,String)->Unit,back:()->Unit) {
    var index by remember {mutableStateOf<List<Project>?>(null)}
    var selected by remember {mutableStateOf(project)}
    var error by remember {mutableStateOf<String?>(null)}
    var retry by remember {mutableIntStateOf(0)}
    LaunchedEffect(peer.id,retry,refresh) {
        error=null
        try {
            val repos=link.onDesktop(peer){json("ryoni/repos").workspace().projects}
            val recent=data.threads.map {it.project}.distinct()
            val sorted=repos.sortedBy {recent.indexOf(it.id).takeIf {pos->pos>=0} ?: Int.MAX_VALUE}
            if (sorted.none {it.id==selected}) selected=sorted.firstOrNull()?.id.orEmpty()
            index=sorted
        } catch (e:CancellationException) {throw e}
        catch (e:Exception) {
            if ((e as? LinkException)?.code==404) {
                index=data.projects.filterNot {it.local}
                selected=index?.firstOrNull {it.id==project}?.id ?: index?.firstOrNull()?.id.orEmpty()
            } else {
                index=null
                error=(e as? LinkException)?.message ?: tr("Couldn’t find GitHub projects.")
            }
        }
    }
    val repos=index
    when {
        error!=null -> WorkFailure(error.orEmpty()) {retry++}
        repos==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        repos.isEmpty() -> NoRepository()
        else -> Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {ProjectMenu(repos,selected,{ selected=it })}
                TextButton({retry++}) {Text(tr("Rescan"))}
            }
            Box(Modifier.weight(1f)) {
                val id=selected
                ForgePane(link,peer,id,discuss={draft->discuss(id,draft)},back=back)
            }
        }
    }
}

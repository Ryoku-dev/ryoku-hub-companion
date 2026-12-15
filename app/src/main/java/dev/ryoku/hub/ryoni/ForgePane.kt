package dev.ryoku.hub.ryoni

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
import dev.ryoku.hub.ui.ForgeBrowser
import dev.ryoku.hub.ui.ForgeDetail
import dev.ryoku.hub.ui.ForgeFilter
import dev.ryoku.hub.ui.ForgeList
import kotlinx.coroutines.delay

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
    fun matches() = search == filter && page == request && selected?.item?.number == detail?.item?.number
    LaunchedEffect(owner,search,selected?.item?.number,page,error) {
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
                        val data = forge(search.path(project,page,selected.item.number))
                        selected.withPage(data,page,current.repository,search.pulls)
                    }
                    if (!matches()) return@repeatOnLifecycle
                    detail = result
                    error = result.commentsError
                }
                if (error == null) request = 0
            } catch (e: LinkException) {
                if (!matches()) return@repeatOnLifecycle
                if (e.code == 401 || e.code == 403) {
                    detail = null
                    list = ForgeList()
                    request = 1
                }
                error = when (e.code) {
                    403 -> "Unlock the desktop and allow Ryoni access in Super + K → Phone."
                    404 -> "Check this repository and your GitHub access in Ryoni."
                    else -> e.message ?: "Couldn't load this repository."
                }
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
                Toast.makeText(context,"No browser available.",Toast.LENGTH_SHORT).show()
            } catch (_: SecurityException) {
                Toast.makeText(context,"Browser access denied.",Toast.LENGTH_SHORT).show()
            }
        },
        discuss = discuss, back = ::close, refresh = { load(1) }, retry = { load(request) },
        more = { load((detail?.page ?: list.page) + 1) })
}

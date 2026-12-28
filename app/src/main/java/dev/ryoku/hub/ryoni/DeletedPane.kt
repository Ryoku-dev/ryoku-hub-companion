package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// The bins of the computers on the page, as one list. Each is asked on its own, so one that is away
// holds nothing back; a row goes back to the computer it came from.
@Composable
internal fun DeletedPane(link:LinkClient,peers:List<Peer>,live:Set<String>,names:Map<String,String>,refresh:Int,
                         reload:()->Unit,restored:(TrashedThread)->Unit,close:()->Unit) {
    val scope=rememberCoroutineScope()
    val held=remember { mutableStateMapOf<String,List<TrashedThread>>() }
    val failed=remember { mutableStateMapOf<String,String>() }
    var busy by remember { mutableStateOf(false) }
    fun said(e:Exception) = (e as? LinkException)?.message ?: tr("Couldn’t reach Ryoni. Check your connection.")
    BackHandler(onBack=close)
    for (peer in peers) key(peer.id) {
        val on=peer.id in live
        LaunchedEffect(on,refresh) {
            if (!on) return@LaunchedEffect
            try {
                held[peer.id]=link.onDesktop(peer) { json("ryoni/trash").trash() }.map { it.copy(peer=peer.id) }
                failed.remove(peer.id)
            } catch (e:CancellationException) { throw e }
            catch (e:Exception) { failed[peer.id]=said(e) }
        }
    }
    val answered=peers.filter { it.id in live }.mapNotNull { held[it.id] }
    val away=peers.filter { it.id !in live }
        .joinToString("\n") { trf("Deleted threads open when %s answers.",names[it.id] ?: it.name) }
    DeletedThreads(if (answered.isEmpty()) null else answered.flatten().sortedByDescending { it.deleted },away,
        peers.firstNotNullOfOrNull { failed[it.id] },busy,::savedClock,
        restore={ row ->
            val peer=peers.firstOrNull { it.id==row.peer }
            if (!busy && peer!=null && row.peer in live) {
                busy=true
                scope.launch {
                    try {
                        link.onDesktop(peer) { json("ryoni/trash/"+row.id.ticket(),restoreBody()) }
                        held[row.peer]=held[row.peer].orEmpty()-row
                        failed.remove(row.peer)
                        restored(row)
                    } catch (e:CancellationException) { throw e }
                    catch (e:Exception) { failed[row.peer]=said(e) }
                    finally { busy=false }
                }
            }
        },retry=reload,back=close,computers=names)
}

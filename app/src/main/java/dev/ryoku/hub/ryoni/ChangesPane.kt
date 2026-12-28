package dev.ryoku.hub.ryoni

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.link.json
import dev.ryoku.hub.tr
import dev.ryoku.hub.ui.ChangeFile
import dev.ryoku.hub.ui.ChangePatch
import dev.ryoku.hub.ui.Changes
import dev.ryoku.hub.ui.ChangesEntry
import dev.ryoku.hub.ui.ChangesPage
import dev.ryoku.hub.ui.ChangesView
import dev.ryoku.hub.ui.Desktop
import dev.ryoku.hub.ui.changesEntry
import dev.ryoku.hub.ui.changesKept
import dev.ryoku.hub.ui.changesNumbers
import dev.ryoku.hub.ui.changesRights
import dev.ryoku.hub.ui.keptChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// What a refused change leaves on the screen, and where its words go: "git" is Git's own sentence in a
// block that can be read and copied, "doubt" is a change that may still have run, "hint" is a right the
// phone does not have, "say" is the plain failure line.
internal fun changeFault(e:LinkException):Pair<String,String> {
    val words=e.message.orEmpty().ifBlank { tr("The computer couldn’t finish that request.") }
    return when {
        e.reason=="uncertain" || (e.code==0 && e.reached) ->
            "doubt" to tr("Git may have finished this. Refresh to see.")
        e.reason=="approvals" -> "hint" to tr("Turn on Ryoni approvals for this phone first.")
        e.code in refused -> "git" to words
        else -> "say" to words
    }
}

private val refused=setOf(400,404,409)
private val needsFiles=setOf("message","commit")

// One thread's changes on the phone: what it was last told, which patch is open, what an action answered
// with. The row above the composer and the page read this one memory, so their numbers cannot disagree,
// and a computer that does not answer leaves them where they were.
internal class ChangesMemory(private val call:DesktopCall, private val thread:String,
                             wrap:Boolean, private val keep:(Boolean)->Unit) {
    var shown by mutableStateOf(false)
    var known by mutableStateOf(true)
    var view by mutableStateOf(ChangesView(wrap=wrap))
    // Hears what the computer last said, so the numbers can be kept for the next visit.
    var told:(Changes?)->Unit = {}
    // The action on its way, so a drafted message can be stopped.
    var order:Job? = null

    // The row and the menu entry stand or fall together. Away or locked out the reason rides along and
    // the tap goes off with it: nobody is sent to a page the computer cannot fill.
    fun entry(reason:String):ChangesEntry? = changesEntry(view.changes, known, reason) { shown=true }
    fun close() { shown=false; view=view.copy(file=null,patch=null) }

    // The way the person reads a patch is the phone's own, so it stays put for the next file.
    fun wrap(on:Boolean) {
        view=view.copy(wrap=on)
        keep(on)
    }

    fun type(message:String) { view=view.copy(message=message) }

    // A drafted message is handed to the field once, then forgotten.
    fun taken() { view=view.copy(written="") }

    // "Write it for me" can be stopped. Nothing left the phone that it might finish later.
    fun stop() { view=view.copy(busy="",written="") }

    suspend fun load() {
        if (!known) return
        view=view.copy(loading=true)
        val data=try { call(changesPath(thread),null).changes() }
        catch (e:CancellationException) { view=view.copy(loading=false); throw e }
        catch (e:Exception) { return missed(e) }
        view=view.copy(changes=data,loading=false,error=null)
        told(data)
    }

    suspend fun open(file:ChangeFile?) {
        if (file==null) { view=view.copy(file=null,patch=null); return }
        // A file that looks like a key has no patch to ask for.
        view=view.copy(file=file,patch=if (file.secret) keyless else null)
        if (file.secret) return
        // An answer for a file the person has since left says nothing about the one on the screen.
        try {
            val patch=call(changesPath(thread,file.id),null).changePatch()
            if (view.file?.id==file.id) view=view.copy(patch=patch)
        }
        catch (e:CancellationException) { throw e }
        catch (e:Exception) { if (view.file?.id==file.id) view=view.copy(file=null,patch=null,error=words(e)) }
    }

    suspend fun write(files:List<String>) = act("message",files,"")

    suspend fun commit(files:List<String>, message:String, push:Boolean):Boolean =
        act("commit",files,message) && (!push || act("push",emptyList(),""))

    suspend fun push() = act("push",emptyList(),"")

    suspend fun turn(redo:Boolean) = act(if (redo) "redo" else "undo",emptyList(),"")

    // One live action, asked with its own request id. What went through is followed by reading the list
    // again; a refusal leaves the screen as it was, with Git's words under it.
    private suspend fun act(action:String, files:List<String>, message:String):Boolean {
        if (!known || action=="commit" && message.isBlank() || action in needsFiles && files.isEmpty()) return false
        view=view.copy(busy=action,refusal="",note="")
        val order=runCatching { changeBody(action,files,message,newJobId()) }
        if (order.isFailure) {
            view=view.copy(busy="",error=tr("Hub could not put that order together."))
            return false
        }
        val data=try { call(changesPath(thread),order.getOrThrow()) }
        catch (e:CancellationException) { view=view.copy(busy=""); throw e }
        catch (e:Exception) { return refused(action,e) }
        if (action=="message") view=view.copy(busy="",written=data.optString("message"))
        else {
            view=view.copy(file=null,patch=null,note=data.changeNote(action),refusal="",
                message=if (action=="commit") "" else view.message)
            reread()
        }
        return true
    }

    // A desktop without this route answers 404, and a pulled right 403: either way the row and the menu
    // entry go away rather than show a line of failure. A locked screen is a 403 too, and like anything
    // else it keeps the last numbers.
    private fun missed(e:Exception) {
        val trouble=e as? LinkException
        val away=trouble?.code==404 || trouble?.code==403 && trouble.reason!="locked"
        if (away) { known=false; told(null) }
        view=view.copy(loading=false,error=if (away) null else words(e))
    }

    private suspend fun refused(action:String, e:Exception):Boolean {
        val trouble=e as? LinkException ?: run { view=view.copy(busy="",error=words(e)); return false }
        // Writing a message runs no Git, so a lost answer is just a lost answer.
        val (kind,text)=changeFault(trouble).let { if (action=="message" && it.first=="doubt") "say" to words(e) else it }
        view=when (kind) {
            "git" -> view.copy(busy="",refusal=text,note="")
            "hint" -> view.copy(busy="",note=text,refusal="")
            "doubt" -> view.copy(note=text,refusal="",file=null,patch=null)
            else -> view.copy(busy="",note=text,refusal="",file=null,patch=null)
        }
        // An undo that was refused was asked from an old list: the turn is already undone, or its files moved on.
        if (kind=="doubt" || action=="undo" || action=="redo") reread()
        return false
    }

    // The buttons stay off until the list says what there is to do now: a second tap in between would
    // ask for the same push again.
    private suspend fun reread() {
        try { load() } finally { view=view.copy(busy="") }
    }

    private fun words(e:Exception)=(e as? LinkException)?.message ?: tr("Couldn’t reach Ryoni. Check your connection.")
}

private val keyless=ChangePatch("",false,false,true)

// The list is asked when the thread opens and when a turn ends. Nothing here runs on a timer.
@Composable
internal fun rememberChanges(link:LinkClient, peer:Peer, thread:String, version:Int, desktop:Desktop?,
                             live:Boolean, busy:Boolean, turns:Int):ChangesMemory? {
    val context=LocalContext.current
    val prefs=context.getSharedPreferences(store,0)
    val numbers="changes:${peer.id}:$thread"
    // Numbers kept from last time mean the right was there then, so they show until the computer says
    // otherwise. A refused route still hides the row, because the memory then stops knowing the numbers.
    val allowed=remember(link,peer.id,thread) { booleanArrayOf(prefs.contains(numbers)) }
    allowed[0]=changesKept(allowed[0],desktop)
    val ready=version>=2 && allowed[0]
    val memory=remember(link,peer.id,thread,ready) {
        if (!ready) return@remember null
        ChangesMemory({ path, body -> link.onDesktop(peer){ json(path,body) } },thread,
            prefs.getBoolean(wrapKey,false)) { prefs.edit().putBoolean(wrapKey,it).apply() }.also { made ->
            made.view=made.view.copy(changes=keptChanges(prefs.getString(numbers,null)))
            made.told={ now ->
                val text=changesNumbers(now)
                prefs.edit().apply { if (text==null) remove(numbers) else putString(numbers,text) }.apply()
            }
        }
    }
    // A thread opened mid-turn has no numbers yet, so it is asked then too.
    LaunchedEffect(memory,busy,turns,live) { if (!busy || memory?.view?.changes?.files.isNullOrEmpty()) memory?.load() }
    return memory
}

// scope is the thread's own, not this page's: a commit goes on when the person leaves the page.
@Composable
internal fun ChangesScreen(memory:ChangesMemory, page:DeskState, desktop:Desktop?, name:String, draft:String,
                           edit:(String)->Unit, scope:CoroutineScope) {
    val live=page.link==DeskLink.Live
    LaunchedEffect(memory.shown) { if (memory.shown) memory.load() }
    ChangesPage(memory.view.copy(act=changesRights(desktop,live).second,reason=deskNote(page.link,name,"")),
        draft,
        open={ file -> scope.launch { memory.open(file) } },
        read={ memory.taken() },
        send={ text -> edit(text);memory.close() },
        write={ ids -> memory.order=scope.launch { memory.write(ids) } },
        wrapChange={ memory.wrap(it) },
        commit={ ids,message,push -> memory.order=scope.launch { memory.commit(ids,message,push) } },
        push={ memory.order=scope.launch { memory.push() } },
        undo={ redo -> memory.order=scope.launch { memory.turn(redo) } },
        cancel={ memory.order?.cancel();memory.order=null;memory.stop() },
        back={ memory.close() },
        refresh={ scope.launch { memory.load() } },
        typed={ memory.type(it) })
}

private const val store="ryoni"
private const val wrapKey="changes-wrap"

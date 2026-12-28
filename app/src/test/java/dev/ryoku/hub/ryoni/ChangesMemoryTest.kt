package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.ui.ChangeFile
import dev.ryoku.hub.ui.changesNumbers
import dev.ryoku.hub.ui.keptChanges
import dev.ryoku.hub.ui.commitIds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

private val key="49cd00fcd4fc7aff2efa3eb904565070"
private val list=JSONObject("""{"repository":true,"branch":"main","added":12,"removed":3,"unpushed":2,
    "more":0,"turn":4,"redo":false,"files":[{"id":"$key","path":"src/App.kt","from":"","status":"modified",
    "added":12,"removed":3,"binary":false,"truncated":false}]}""")
private val keys=JSONObject("""{"repository":true,"branch":"main","added":1,"removed":0,"unpushed":0,
    "more":0,"turn":0,"redo":false,"files":[{"id":"$key","path":".env","from":"","status":"added",
    "added":1,"removed":0,"binary":false,"truncated":false,"secret":true}]}""")

class ChangesMemoryTest {
    // A fake desktop: what it was asked for, and the trouble it answers with.
    private class Desk(var data:JSONObject=list, var read:LinkException? = null, var write:LinkException? = null) {
        val calls=mutableListOf<Pair<String,String>>()
        val call:DesktopCall={ path, body ->
            val file=path.split('/').size==5
            calls.add(path to body?.optString("action").orEmpty())
            if (body==null && !file) read?.let { throw it }
            if (body!=null) write?.let { throw it }
            when {
                body!=null -> when (body.getString("action")) {
                    "message" -> JSONObject("""{"message":"Track the phone view"}""")
                    "commit" -> JSONObject("""{"commit":"abc1234 Track the phone view"}""")
                    "push" -> JSONObject("""{"pushed":"origin/main"}""")
                    else -> JSONObject()
                }
                file -> JSONObject("""{"path":"src/App.kt","patch":"@@ -1 +1 @@\n-old\n+new"}""")
                else -> data
            }
        }
        val memory=ChangesMemory(call,key,false,{ })
    }

    @Test fun theListOpensTheRowAndAwayTurnsItOff() {
        val desk=Desk()
        runBlocking { desk.memory.load() }
        assertTrue(desk.memory.entry("")!!.enabled)
        val off=desk.memory.entry("desktop is away.")!!
        assertFalse("away keeps the last numbers, off, with the reason",off.enabled)
        assertEquals("desktop is away.",off.reason)
        desk.memory.view=desk.memory.view.copy(changes=desk.memory.view.changes?.copy(files=emptyList(),unpushed=0))
        assertNull(desk.memory.entry(""))
    }

    @Test fun theNumbersOfLastTimeShowWhileTheComputerDoesNotAnswer() {
        var told:String?=null
        val there=ChangesMemory({ _,_ -> list },key,false){ }
        there.told={ told=changesNumbers(it) }
        runBlocking { there.load() }
        val gone=ChangesMemory({ _,_ -> throw LinkException("away",0,"",false) },key,false){ }
        gone.view=gone.view.copy(changes=keptChanges(told))
        runBlocking { gone.load() }
        assertEquals("1 file changed  +12 −3",gone.entry("desktop is away.")!!.text)
    }

    // A desktop that answers 404 has no such route: the row and the menu entry go, and are not asked again.
    @Test fun aDesktopWithoutTheRouteStopsBeingAsked() {
        val desk=Desk(read=LinkException("no such thing",404,"",true))
        runBlocking { desk.memory.load() }
        assertFalse(desk.memory.known)
        assertNull(desk.memory.entry(""))
        assertEquals(1,desk.calls.size)
        runBlocking { desk.memory.load() }
        assertEquals("a lost route is not asked twice",1,desk.calls.size)
    }

    @Test fun commitIsAskedOnceAndTheListIsReadAgain() {
        val desk=Desk()
        runBlocking {
            desk.memory.load()
            assertTrue(desk.memory.commit(listOf(key),"Track the phone view",true))
        }
        assertEquals(listOf("ryoni/threads/$key/changes" to "",
            "ryoni/threads/$key/changes" to "commit",
            "ryoni/threads/$key/changes" to "",
            "ryoni/threads/$key/changes" to "push",
            "ryoni/threads/$key/changes" to ""),desk.calls)
        assertEquals("",desk.memory.view.busy)
        assertEquals("Pushed to origin/main",desk.memory.view.note)
    }

    // A commit with no message is the desktop's 400, so the phone does not send it at all.
    @Test fun nothingIsSentWithoutACommitMessage() {
        val desk=Desk()
        runBlocking {
            desk.memory.load()
            assertFalse(desk.memory.commit(listOf(key),"",false))
        }
        assertEquals(1,desk.calls.size)
    }

    @Test fun aDoubtfulAnswerSaysSoAndReadsTheListAgain() {
        val desk=Desk(write=LinkException("no answer",0,"uncertain",true))
        runBlocking { desk.memory.load() }
        desk.write=null
        runBlocking { assertTrue(desk.memory.commit(listOf(key),"Track the phone view",false)) }
        assertEquals(listOf("ryoni/threads/$key/changes" to "",
            "ryoni/threads/$key/changes" to "commit",
            "ryoni/threads/$key/changes" to ""),desk.calls)
    }

    @Test fun aTimeoutAfterTheDesktopHadItIsTheSameDoubt() {
        val desk=Desk(write=LinkException("The computer took too long to respond.",0,"",true))
        runBlocking {
            desk.memory.load()
            assertFalse(desk.memory.push())
        }
        assertEquals("Git may have finished this. Refresh to see.",desk.memory.view.note)
        assertEquals("a doubt reads the list again",desk.calls.map { it.second },listOf("","push",""))
    }

    @Test fun aRefusalKeepsGitWordsAndTheFileOpen() {
        val desk=Desk(write=LinkException(".git/hooks/pre-commit failed",409,"",true))
        runBlocking {
            desk.memory.load()
            desk.memory.open(desk.memory.view.changes!!.files.first())
            assertFalse(desk.memory.commit(listOf(key),"Track the phone view",false))
        }
        assertEquals(".git/hooks/pre-commit failed",desk.memory.view.refusal)
        assertEquals("",desk.memory.view.note)
        assertEquals("src/App.kt",desk.memory.view.file?.path)
    }

    @Test fun aKeyKeepsItsRowAndIsNeverAskedFor() {
        val desk=Desk(data=keys)
        runBlocking {
            desk.memory.load()
            desk.memory.open(desk.memory.view.changes!!.files.first())
        }
        assertTrue(desk.memory.view.patch!!.secret)
        assertEquals("",desk.memory.view.patch?.text)
        assertEquals("the phone does not ask for a key's patch",1,desk.calls.size)
        val files=desk.memory.view.changes!!.files
        assertTrue(commitIds(files,emptySet()).isEmpty())
    }

    @Test fun undoNamesNoFilesBecauseTheTurnTakesTheWholeTurn() {
        val desk=Desk()
        runBlocking { desk.memory.turn(false) }
        assertEquals("ryoni/threads/$key/changes" to "undo",desk.calls.first())
        assertFalse("the turn takes the whole turn, not files",desk.calls.first().first.endsWith(key))
    }

    @Test fun stoppingADraftClearsTheWaitWithoutASecondAnswer() {
        val desk=Desk()
        runBlocking { desk.memory.write(listOf(key)) }
        assertEquals("message",desk.calls.last().second)
        desk.memory.taken()
        assertEquals("",desk.memory.view.written)
        desk.memory.stop()
        assertEquals("",desk.memory.view.busy)
    }

    @Test fun wrapIsKeptForTheNextPatch() {
        var saved=false
        val memory=ChangesMemory({ _,_ -> JSONObject() },key,false){ saved=it }
        memory.wrap(true)
        assertTrue(saved)
        assertTrue(memory.view.wrap)
    }

    // Two files opened one after the other: the first answer may come last.
    @Test fun aLatePatchNeverStandsUnderAnotherName() {
        val gate=CompletableDeferred<Unit>()
        val memory=ChangesMemory({ path,_ ->
            if (path.endsWith("a".repeat(32))) { gate.await(); JSONObject("""{"patch":"@@ -1 +1 @@\n+first"}""") }
            else JSONObject("""{"patch":"@@ -1 +1 @@\n+second"}""")
        },key,false){ }
        fun file(id:String)=ChangeFile(id,id.take(1),"","modified",1,0,false,false,false)
        runBlocking {
            val slow=launch { memory.open(file("a".repeat(32))) }
            yield()
            memory.open(file("b".repeat(32)))
            gate.complete(Unit)
            slow.join()
        }
        assertEquals("@@ -1 +1 @@\n+second",memory.view.patch?.text)
    }

    // Undone on the computer meanwhile: the refusal stays on the page and the list is read again.
    @Test fun aRefusedUndoReadsTheListAgain() {
        val desk=Desk(write=LinkException("This turn is already undone.",409,"",true))
        runBlocking {
            desk.memory.load()
            desk.data=JSONObject(list.toString()).put("redo",true)
            desk.memory.turn(false)
        }
        assertTrue(desk.memory.view.changes!!.redo)
        assertEquals("This turn is already undone.",desk.memory.view.note.ifEmpty { desk.memory.view.refusal })
        assertEquals("",desk.memory.view.busy)
    }

    // The message goes with its commit, and a refused one keeps it.
    @Test fun aCommittedMessageDoesNotComeBack() {
        val desk=Desk(write=LinkException("hook failed",409,"",true))
        runBlocking {
            desk.memory.load()
            desk.memory.type("Track the phone view")
            desk.memory.commit(listOf(key),"Track the phone view",false)
            assertEquals("Track the phone view",desk.memory.view.message)
            desk.write=null
            desk.memory.commit(listOf(key),"Track the phone view",false)
        }
        assertEquals("",desk.memory.view.message)
    }

    // "Ask about this" leaves the page from inside a diff; the next visit starts at the list, not at
    // a patch read before the turn that followed.
    @Test fun leavingThePageForgetsThePatch() {
        val desk=Desk()
        runBlocking {
            desk.memory.load()
            desk.memory.open(desk.memory.view.changes!!.files.first())
        }
        desk.memory.close()
        assertNull(desk.memory.view.file)
        assertNull(desk.memory.view.patch)
    }

    // A locked screen answers 403 too. The route is there, so the last numbers stay.
    @Test fun lockedKeepsTheLastNumbers() {
        val desk=Desk()
        runBlocking { desk.memory.load() }
        desk.read=LinkException("Unlock your desktop first",403,"locked",true)
        runBlocking { desk.memory.load() }
        assertTrue(desk.memory.known)
        assertNotNull(desk.memory.entry("desktop is locked."))
        desk.read=null
        runBlocking { desk.memory.load() }
        assertEquals("the computer is asked again once it is unlocked",3,desk.calls.size)
    }

    // Leaving the page mid-commit must not leave it saying it is still committing for good.
    @Test fun aCancelledActionStopsSayingItIsAtWork() {
        val gate=CompletableDeferred<Unit>()
        val memory=ChangesMemory({ _,body -> if (body!=null) gate.await(); JSONObject() },key,false){ }
        runBlocking {
            val order=launch { memory.commit(listOf(key),"Track the phone view",false) }
            yield()
            assertEquals("commit",memory.view.busy)
            order.cancel()
        }
        assertEquals("",memory.view.busy)
    }

    // Writing a message runs no Git, so a lost answer must not talk about Git.
    @Test fun aLostDraftDoesNotSpeakOfGit() {
        val desk=Desk(write=LinkException("The computer took too long to respond.",0,"",true))
        runBlocking {
            desk.memory.load()
            assertFalse(desk.memory.write(listOf(key)))
        }
        assertEquals("The computer took too long to respond.",desk.memory.view.note)
    }


    // Until the list is read again the page is still at work. A button that came back on for that moment
    // could ask for the push a second time.
    @Test fun thePageStaysAtWorkUntilTheListIsReadAgain() {
        val seen=mutableListOf<String>()
        var write:LinkException?=null
        lateinit var memory:ChangesMemory
        memory=ChangesMemory({ _,body ->
            if (body==null) { seen.add(memory.view.busy);list }
            else { write?.let { throw it };JSONObject("""{"commit":"abc1234 Track"}""") }
        },key,false){ }
        runBlocking {
            memory.load()
            seen.clear()
            memory.commit(listOf(key),"Track",false)
            write=LinkException("The computer took too long to respond.",0,"",true)
            memory.push()
        }
        assertEquals(listOf("commit","push"),seen)
        assertEquals("",memory.view.busy)
    }
}

package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.LinkException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChangesApiTest {
    private val key="49cd00fcd4fc7aff2efa3eb904565070"

    @Test fun listCarriesTheBranchTheTotalsAndEveryFile() {
        val data=JSONObject("""{"repository":true,"branch":"main","added":12,"removed":3,"unpushed":2,"more":1,
          "turn":4,"redo":false,"files":[{"id":"$key","path":"src/App.kt","from":"","status":"modified",
            "added":9,"removed":3,"binary":false,"truncated":false},
            {"id":"${"e".repeat(32)}","path":".env","status":"untracked","secret":true}]}""").changes()!!
        assertEquals("main",data.branch)
        assertEquals(12,data.added)
        assertEquals(2,data.unpushed)
        assertEquals(4,data.turn)
        assertFalse(data.redo)
        assertEquals(2,data.files.size)
        assertEquals("src/App.kt",data.files.first().path)
        assertEquals(1,data.more)
        assertTrue(data.files.last().secret)
        assertEquals("untracked",data.files.last().status)
    }

    // The names of what undo would touch, and how many it leaves alone. An older computer sends neither,
    // which is not the same as an empty list.
    @Test fun theTurnNamesItsFilesWhenTheComputerDoes() {
        val data=JSONObject("""{"repository":true,"turn":2,"turnFiles":["a.kt","docs/b.md"],"turnKept":3}""").changes()!!
        assertEquals(listOf("a.kt","docs/b.md"),data.turnFiles)
        assertEquals(3,data.turnKept)
        val older=JSONObject("""{"repository":true,"turn":2}""").changes()!!
        assertNull(older.turnFiles)
        assertEquals(0,older.turnKept)
        val many=(1..90).joinToString(",") { "\"f$it\"" }
        assertEquals(60,JSONObject("""{"repository":true,"turn":90,"turnFiles":[$many]}""").changes()!!.turnFiles!!.size)
    }

    @Test fun noRepositoryIsNoListRatherThanAnEmptyOne() {
        assertNull(JSONObject("""{"repository":false}""").changes())
    }

    @Test fun aKeyKeepsItsRowAndLosesItsPatch() {
        val data=JSONObject("""{"path":".env","secret":true,"truncated":false,"binary":false}""").changePatch()
        assertTrue(data.secret)
        assertEquals("",data.text)
    }

    @Test fun aChangeAsksWithItsOwnIdAndNamesTheFilesItTakes() {
        val body=changeBody("commit",listOf(key),"Track the phone view","ab".repeat(16))
        assertEquals("commit",body.getString("action"))
        assertEquals("Track the phone view",body.getString("message"))
        assertEquals(key,body.getJSONArray("files").getString(0))
        assertEquals("ab".repeat(16),body.getString("request"))
    }

    @Test fun anActionWithoutFilesOrWordsIsNeverSent() {
        assertThrows(IllegalArgumentException::class.java) {
            changeBody("commit",emptyList(),"message","ab".repeat(16))
        }
        assertThrows(IllegalArgumentException::class.java) {
            changeBody("commit",listOf(key),"","ab".repeat(16))
        }
        assertThrows(IllegalArgumentException::class.java) {
            changeBody("message",emptyList(),"","ab".repeat(16))
        }
        // Undo and redo take the whole turn, so they name nothing.
        assertEquals(2,changeBody("undo",emptyList(),"","ab".repeat(16)).length())
        assertThrows(IllegalArgumentException::class.java) {
            changeBody("reset",listOf(key),"","ab".repeat(16))
        }
    }

    @Test fun onlyAChangeActionWaitsTheLongerRead() {
        assertTrue(changesRead("ryoni/threads/$key/changes","POST"))
        assertFalse("a plain list read is not worth two minutes", changesRead("ryoni/threads/$key/changes","GET"))
        assertFalse(changesRead("ryoni/threads/$key/changes/$key","GET"))
        assertFalse(changesRead("ryoni/threads/$key","POST"))
        assertFalse(changesRead("ryoni","GET"))
        assertEquals(140_000,changesWait)
    }

    @Test fun anAnswerLeavesOneQuietLine() {
        assertEquals("Committed abc1234",JSONObject("""{"commit":"abc1234 Track the phone view"}""")
            .changeNote("commit"))
        assertEquals("Pushed to origin/main",JSONObject("""{"pushed":"origin/main"}""").changeNote("push"))
        assertEquals("",JSONObject("""{"message":"Track the phone view"}""").changeNote("message"))
    }

    @Test fun aChangeThatMayHaveRunSaysSoAndAsksAgain() {
        val (kind,words)=changeFault(LinkException("no answer",0,"uncertain",true))
        assertEquals("doubt",kind)
        assertEquals("Git may have finished this. Refresh to see.",words)
        // A read that timed out after the desktop had the request is the same doubt.
        assertEquals("doubt",changeFault(LinkException("took too long",0,"",true)).first)
    }

    @Test fun aRefusalKeepsGitOwnWordsForAReadableBlock() {
        val (kind,words)=changeFault(LinkException(""".git/hooks/pre-commit failed: no tabs""",409,"",true))
        assertEquals("git",kind)
        assertTrue(words.contains("pre-commit"))
        assertEquals("hint",changeFault(LinkException("Turn on Ryoni approvals for this phone first.",403,
            "approvals",true)).first)
        assertEquals("say",changeFault(LinkException("gone",503,"offline",true)).first)
    }

    @Test fun bothRoutesLiveUnderTheThread() {
        assertEquals("ryoni/threads/$key/changes",changesPath(key))
        assertEquals("ryoni/threads/$key/changes/$key",changesPath(key,key))
        assertThrows(IllegalArgumentException::class.java) { changesPath("../elsewhere") }
    }
}

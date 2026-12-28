package dev.ryoku.hub.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.*

class ChangesTest {
    // Green for added lines on the grounds of all four looks. The accent is orange and read as removed.
    @Test fun addedLinesAreGreenAndReadableInLightAndDark() {
        val grounds=mapOf(false to listOf(Color.White,Color(0xfff4f1ec),Color(0xffe8e6e4),Color(0xfff6f4f2)),
            true to listOf(Color.Black,Color(0xff12110f),Color(0xff201e1b),Color(0xff23211f)))
        for ((dark,list) in grounds) {
            val ink=addedInk(dark)
            assertTrue(ink.green>ink.red && ink.green>ink.blue)
            for (ground in list) {
                val (low,high)=listOf(ink.luminance(),ground.luminance()).sorted()
                assertTrue((high+.05f)/(low+.05f)>=4.5f,"dark=$dark on $ground")
            }
        }
    }

    private val patch="""diff --git a/src/App.kt b/src/App.kt
index 3b3c4d5..6e7f809 100644
--- a/src/App.kt
+++ b/src/App.kt
@@ -12,7 +12,8 @@ fun main() {
 val design=form
-old=value
+new=value
+more=value
\\ No newline at end of file
@@ -40,2 +41,0 @@
-let a = 1
-let b = 2
"""

    private fun file(id:String,path:String,secret:Boolean=false,status:String="modified")=
        ChangeFile(id,path,if (status=="renamed") "src/Old.kt" else "",status,3,1,false,false,secret)

    private val changes=Changes("main",12,3,2,0,4,false,
        listOf(file("a","src/App.kt"),file("b","src/Old.kt",status="renamed"),file("c",".env",secret=true)))

    @Test fun patchKeepsAddedRemovedAndContextWithTheirLineNumbers() {
        val rows=parsePatch(patch)
        assertEquals(listOf(PatchKind.Ctx,PatchKind.Del,PatchKind.Add,PatchKind.Add,
            PatchKind.Del,PatchKind.Del),rows.filter { it.kind!=PatchKind.Hunk }.map { it.kind })
        val context=rows.first { it.kind==PatchKind.Ctx }
        assertEquals("val design=form",context.text)
        assertEquals(12,context.old)
        assertEquals(12,context.new)
        val removed=rows.first { it.kind==PatchKind.Del }
        assertEquals("old=value",removed.text)
        assertEquals(13,removed.old)
        val added=rows.first { it.kind==PatchKind.Add }
        assertEquals("new=value",added.text)
        assertEquals(13,added.new)
    }

    @Test fun patchHeadsAndFileNamesComeBackApartFromTheLines() {
        val info=parsePatchInfo(patch)
        assertEquals("src/App.kt",info.from)
        assertEquals("src/App.kt",info.to)
        val heads=info.lines.filter { it.kind==PatchKind.Hunk }
        assertEquals(2,heads.size)
        assertTrue(heads.first().text.startsWith("@@ -12,7 +12,8 @@"))
    }

    // A note about the line above it is not a line of the file, and it moves no number.
    @Test fun noNewlineAtTheEndIsNotALine() {
        val rows=parsePatch("@@ -1 +1,2 @@\n+more=value\n\\ No newline at end of file\n+next=value\n")
        assertEquals(listOf(PatchKind.Add,PatchKind.Add),rows.filter { it.kind!=PatchKind.Hunk }.map { it.kind })
        assertEquals("next=value",rows.last().text)
        assertEquals(2,rows.last().new)
    }

    @Test fun anEmptyPatchIsNoLinesAtAll() {
        assertEquals(emptyList(),parsePatch(""))
        val info=parsePatchInfo("")
        assertEquals("",info.from)
        assertEquals("",info.to)
    }

    @Test fun everyLineEndsAtTheSameColumnSoTheBlockScrollsAsOne() {
        val rows=parsePatch("@@ -1,3 +1,3 @@\n+ab\n-long line here\n c\n")
        assertEquals(15,patchWidth(rows))
        assertEquals("-long line here",patchRow(rows.first { it.kind==PatchKind.Del },patchWidth(rows)))
        assertEquals("+ab            ",patchRow(rows.first { it.kind==PatchKind.Add },patchWidth(rows)))
    }

    @Test fun rowShowsOnlyWhenTheDesktopKnowsTheRouteAndGitHasSomething() {
        val open={ }
        assertNotNull(changesEntry(changes,true,"",open))
        assertNull(changesEntry(changes,false,"",open),"a desktop without the route shows neither row nor menu")
        assertNull(changesEntry(null,true,"",open),"a folder without Git shows nothing")
        assertNull(changesEntry(changes.copy(files=emptyList(),unpushed=0),true,"",open),"nothing changed, no row")
    }

    // Redo is only reachable through the row and the menu entry, so an undo that leaves nothing keeps both.
    @Test fun anUndoThatLeavesNothingKeepsTheWayToRedo() {
        val undone=changes.copy(files=emptyList(),added=0,removed=0,unpushed=0,redo=true)
        assertEquals("Last turn undone",changesEntry(undone,true,"",{ })?.text)
        assertEquals("1 commit not pushed",changesText(undone.copy(unpushed=1)))
    }

    // What the dialog says besides the names: files changed again stay, and a computer that names no
    // file puts the whole project back, other threads' work included.
    @Test fun theUndoQuestionSaysWhatStaysAndWhatAnOldComputerTakesBack() {
        val named=changes.copy(turnFiles=listOf("a.kt"))
        assertEquals(emptyList(),turnNotes(named,false))
        assertEquals(listOf("2 files were changed again since and stay as they are."),
            turnNotes(named.copy(turnKept=2),false))
        assertEquals(listOf("1 file was changed again since and stays as it is."),turnNotes(named.copy(turnKept=1),true))
        assertTrue(turnKnown(named.copy(turn=0,turnKept=2)),"nothing left to undo still says why")
        assertTrue(!turnKnown(named.copy(turn=0)))
        assertEquals(listOf("Everything changed in this project since the turn goes back."),turnNotes(changes,false))
        assertEquals(listOf("Changes made in this project since the undo are replaced."),turnNotes(changes,true))
    }

    // The list is read again as the question opens. Undone on the computer meanwhile, it asks about redo,
    // and not "Undo" over the files that would come back.
    @Test fun theQuestionFollowsWhatTheComputerSaysNow() {
        assertEquals(true,asksRedo("undo",changes.copy(redo=true)))
        assertEquals(false,asksRedo("redo",changes.copy(redo=false)))
        assertEquals(true,asksRedo("redo",null))
    }

    @Test fun quietDesktopKeepsTheLastNumbersOffWithTheReason() {
        val row=changesEntry(changes,true,"desktop is away.",{ })!!
        assertEquals("3 files changed  +%d −%d".format(12,3),row.text)
        assertFalse(row.enabled)
        assertEquals("desktop is away.",row.reason)
        assertTrue(changesEntry(changes,true,"",{ })!!.enabled)
    }

    @Test fun oneFileIsSaidAsOneFile() {
        assertEquals("1 file changed  +4 −1",changesText(
            Changes("main",4,1,0,0,0,false,listOf(file("a","src/App.kt")))))
    }

    @Test fun statusHasALetterForEyesAndAWordForScreenReaders() {
        assertEquals("A" to "added",changeMark("added"))
        assertEquals("M" to "changed",changeMark("modified"))
        assertEquals("D" to "deleted",changeMark("deleted"))
        assertEquals("R" to "renamed",changeMark("renamed"))
        assertEquals("N" to "new",changeMark("untracked"))
        assertEquals("M" to "changed",changeMark("something new to the phone"))
    }

    // The sheet keeps the files left out, so it must start with the keys and nothing else.
    @Test fun commitStartsWithEverythingButAKeyChosen() {
        val files=listOf(file("a","src/App.kt"),file("b",".env",secret=true),file("c","src/Key.kt"))
        assertEquals(listOf("a","c"),commitIds(files,emptySet()))
        assertEquals(listOf("a"),commitIds(files,setOf("c")))
        assertEquals(listOf("a","b","c"),commitIds(files,setOf("b"))) // a key goes in only when tapped
        assertEquals(emptyList<String>(),commitIds(files,setOf("a","c")))
    }

    // A turn can end under the open sheet and bring a key file with it. Nobody tapped it, so it stays
    // out like a key that was there when the sheet opened.
    @Test fun aKeyThatAppearsUnderTheSheetStaysOut() {
        val grown=listOf(file("a","src/App.kt"),file("b",".env",secret=true))
        assertEquals(listOf("a"),commitIds(grown,emptySet()))
    }

    @Test fun aFileAtTheTopHasNoFolderToName() {
        assertEquals("",folderOf("README.md"))
        assertEquals("src/styles",folderOf("src/styles/tokens.css"))
    }

    // Files the computer left off the list changed too.
    @Test fun theCountTakesInTheFilesLeftOut() {
        assertEquals("5 files changed  +12 −3",changesText(changes.copy(more=2)))
        assertTrue(changesTotal(changes.copy(more=2)).startsWith("5 files "))
    }

    @Test fun oneOfAnythingIsSaidAsOne() {
        val one=Changes("main",4,1,1,0,1,false,listOf(file("a","src/App.kt")))
        assertEquals("1 file    +4    −1  ·  1 not pushed",changesTotal(one))
        assertEquals("Push 1 commit to origin/main?",pushQuestion(one))
        assertEquals("Push 2 commits to origin/main?",pushQuestion(changes))
        assertEquals("1 file goes back.",turnQuestion(1,false))
        assertEquals("1 file comes back.",turnQuestion(1,true))
        assertEquals("3 files go back.",turnQuestion(3,false))
        assertEquals("Undo",undoLabel(0))
        assertEquals("Undo last turn (1 file)",undoLabel(1))
        assertEquals("Undo last turn (4 files)",undoLabel(4))
        assertEquals("1 line",linesPicked(1))
        assertEquals("3 lines",linesPicked(3))
    }

    @Test fun quoteNamesTheFileAndTheLineAndCarriesUpTo20Lines() {
        val rows=parsePatch("@@ -1,25 +10,25 @@\n"+(1..25).joinToString("\n") { "+line$it" })
        val quote=patchQuote("src/App.kt",rows)
        assertEquals("src/App.kt:10",quote.lineSequence().first())
        assertEquals(21,quote.lines().size)
        assertEquals("+line1",quote.lines()[1])
        assertEquals("",patchQuote("src/App.kt",emptyList()))
        assertEquals("",patchQuote("src/App.kt",parsePatch("@@ -1,1 +1,1 @@")))
    }

    @Test fun quoteDropsHunkHeadsAndKeepsSigns() {
        val rows=parsePatch("@@ -1 +1 @@\n-x\n y\n+z")
        assertEquals("a/b.kt:1\n-x\n y\n+z",patchQuote("a/b.kt",patchRange(rows,1,3)))
    }

    @Test fun pickedRangeIgnoresDirectionAndHeads() {
        val rows=parsePatch("@@ -1 +1 @@\n-a\n-b\n-c\n")
        assertEquals(3,patchRange(rows,3,1).size)
        assertEquals(1,patchRange(rows,1,1).size)
        assertEquals(emptyList(),patchRange(rows,-1,2))
        assertEquals(emptyList(),patchRange(emptyList(),0,2))
    }

    @Test fun changingGitNeedsTheApprovalsRightAndAnAwakeComputer() {
        assertTrue(changesRights(desk(files=true,ryoni=true,reviews=true),true)==true to true)
        assertFalse(changesRights(desk(files=true,ryoni=true,reviews=false),true).second,
            "a phone without approvals may not commit")
        assertFalse(changesRights(desk(files=true,ryoni=true,reviews=true),false).second,
            "a quiet computer cannot run a change")
        assertFalse(changesRights(desk(files=false,ryoni=true,reviews=true),true).first,
            "without the file right there is no list to read")
        assertFalse(changesRights(desk(files=true,ryoni=false,reviews=true),true).first)
        assertFalse(changesRights(null,true).first)
    }

    // A phone allowed to use Ryoni while the computer is locked is still answered there, though the
    // status reports no file right then. The row and an open page must not go with the screen lock.
    @Test fun aScreenLockTakesNoChangesAway() {
        val locked=desk(files=false,ryoni=true,reviews=true).copy(locked=true)
        assertEquals(true to true,changesRights(locked,true))
        // Locked out altogether, or away, the last word stands; a right taken away does not.
        assertTrue(changesKept(true,locked.copy(ryoni=false,reviews=false)))
        assertTrue(changesKept(true,null))
        assertFalse(changesKept(true,desk(files=false,ryoni=true,reviews=true)))
    }

    private fun desk(files:Boolean,ryoni:Boolean,reviews:Boolean)=Desktop("desktop",Design.Material,true,
        "#ff794b",files,clipboard=false,controls=false,volume=50,muted=false,battery=80,track="",artist="",
        playing=false,inbox=emptyList(),hasPlayer=true,canLaunchTunes=true,route="LAN",vitals=null,
        wallpaper=null,revision="1.2.3",ryoni=ryoni,reviews=reviews)

    @Test fun `the row's numbers outlive the thread page while the computer is away`() {
        val kept=keptChanges(changesNumbers(changes.copy(more=2)))
        val row=changesEntry(kept,true,"desktop is away.",{ })!!
        assertEquals("5 files changed  +12 −3",row.text)
        assertFalse(row.enabled)
        assertNull(changesNumbers(changes.copy(files=emptyList(),unpushed=0)),"nothing changed, nothing to keep")
        val waiting=changes.copy(files=emptyList(),added=0,removed=0,unpushed=2)
        assertEquals("2 commits not pushed",changesEntry(keptChanges(changesNumbers(waiting)),true,"",{ })!!.text,
            "a commit that waits for a push keeps the way back to Push")
        assertNull(keptChanges(null))
        assertNull(keptChanges("3,x,1"))
    }

    @Test fun `kept numbers call no file left out and offer no push`() {
        val kept=keptChanges("3,14,2,1")!!
        assertFalse(leftOut(kept),"the list has not come yet, nothing was left out of it")
        assertFalse(pushable(kept),"the branch is not kept, so there is nothing to ask about")
        assertTrue(leftOut(changes.copy(more=2)))
        assertTrue(pushable(changes.copy(unpushed=1)))
    }

    @Test fun `a new or deleted file was never called dev null`() {
        assertEquals("",parsePatchInfo("--- /dev/null\n+++ b/a.ts\n@@ -0,0 +1 @@\n+x\n").from)
        assertEquals("",parsePatchInfo("--- a/a.ts\n+++ /dev/null\n@@ -1 +0,0 @@\n-x\n").to)
    }
}

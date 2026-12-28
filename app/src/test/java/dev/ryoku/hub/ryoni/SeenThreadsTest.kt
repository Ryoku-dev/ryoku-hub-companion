package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.ThreadItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeenThreadsTest {
    private fun row(id:String,updated:Long,state:String="idle",failed:Boolean=false,stopped:Boolean=false) =
        ThreadItem(id,id,"local",state,"","","",updated,failed=failed,stopped=stopped)

    @Test fun aThreadIsDoneOnceItMovedOnWithoutBeingOpened() {
        // Listed for the first time: nothing says anybody missed it.
        val first=seenMarks(emptyMap(),listOf(row("a",10,"working"),row("b",10)),"")
        assertFalse(row("b",10).finishedSince(first["b"]))
        assertFalse(row("a",20,"working").finishedSince(first["a"]))
        val after=seenMarks(first,listOf(row("a",30)),"")
        assertTrue(row("a",30).finishedSince(after["a"]))
        // Opening it takes the word away, at the page's own time when that is newer than the list.
        val opened=seenMarks(after,listOf(row("a",30)),"a",openAt=40)
        assertFalse(row("a",40).finishedSince(opened["a"]))
    }

    @Test fun whatTookWordsFromHereAndNeverOpenedCountsAsNew() {
        val marks=seenMarks(mapOf("new" to 0L),listOf(row("other",5)),"")
        assertTrue(row("new",9).finishedSince(seenMarks(marks,listOf(row("new",9)),"")["new"]))
    }

    @Test fun onlyAQuietThreadThatWentWellIsDone() {
        for (state in listOf("attention","working","snoozed","settled")) assertFalse(state,row("a",9,state).finishedSince(1))
        assertFalse(row("a",9,failed=true).finishedSince(1))
        assertFalse(row("a",9,stopped=true).finishedSince(1))
    }
}

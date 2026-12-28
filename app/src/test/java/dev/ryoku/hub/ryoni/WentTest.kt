package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.WorkTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WentTest {
    private val peer="a".repeat(32)
    private fun message(thread:String,id:String=thread) = Went(id,peer,thread,false)
    private val task=Went("t",peer,"",true)

    @Test fun oneLineSaysWhatWentAndLeadsToIt() {
        assertEquals("1 message and 1 task sent",wentLine(listOf(message("x"),task)))
        assertEquals("2 messages sent",wentLine(listOf(message("x","1"),message("x","2"))))
        assertEquals("1 task sent",wentLine(listOf(task)))
        assertEquals("",wentLine(emptyList()))
        assertEquals(WorkTab.Tasks,wentTo(listOf(task)).first)
        assertEquals("x",wentTo(listOf(message("x","1"),message("x","2"),task)).second?.thread)
        assertNull(wentTo(listOf(message("x"),message("y"))).second)
    }

    // Only the thread that shows its own message has told already.
    @Test fun whatThePageShowsGoingIsNotToldAgain() {
        val rows=listOf(message("x"),message("y"),task,Went("o","b".repeat(32),"z",false))
        assertEquals(listOf(message("y"),task),unseen(rows,listOf(peer),peer,"x"))
        assertEquals(listOf(message("x"),message("y"),task),unseen(rows,listOf(peer),"",null))
    }

    @Test fun onlyWhatHadToWaitIsWorthALine() {
        fun job(kind:JobKind,tries:Int=0,created:Long=100_000) =
            OutboxJob(id="1",peer=peer,kind=kind,created=created,tries=tries)
        assertFalse(waited(job(JobKind.Message),101_000))
        assertTrue(waited(job(JobKind.Message,tries=1),101_000))
        assertTrue(waited(job(JobKind.Task,created=1),101_000))
        assertFalse(waited(job(JobKind.NewThread,tries=1),101_000))
        assertFalse(waited(job(JobKind.Share,tries=1),101_000))
    }
}

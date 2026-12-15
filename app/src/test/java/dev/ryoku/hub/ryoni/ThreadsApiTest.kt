package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ThreadsApiTest {
    private val id="a".repeat(32)
    @Test fun threadsBelongToTheSelectedComputer() {
        val index=JSONObject("""{"projects":[{"id":"$id","name":"Desk"}],"threads":[{"id":"$id","title":"Morning","project":"$id"}]}""").workspace()
        assertEquals("Morning",index.threads.single().title)
        assertThrows(IllegalArgumentException::class.java) { "../kit".ticket() }
        val response=JSONObject("""{"thread":{"id":"$id"},"stream":"Writing","busy":true,"messages":[]}""")
        assertThrows(IllegalArgumentException::class.java) { response.transcript("b".repeat(32)) }
        assertEquals("Writing",response.transcript(id).stream)
    }

    @Test fun returningToRyoniKeepsTheProjectOnlyOnTheSameDesktop() {
        val memory=ConversationMemory().select("first")
        memory.tab.value=WorkTab.Issues
        memory.project.value=id
        memory.drafts[id]="Unsent"
        memory.select("first")
        assertEquals(WorkTab.Issues,memory.tab.value)
        assertEquals(id,memory.project.value)
        memory.select("second")
        assertEquals(WorkTab.Threads,memory.tab.value)
        assertEquals("",memory.project.value)
        assertTrue(memory.drafts.isEmpty())
    }

    @Test fun paginationPreservesEarlierTurnsWithoutHidingLiveEdits() {
        val before=Transcript(emptyList(),false,"","",false,emptyList(),false)
        val all=List(5) { Turn(it.toString(),false,it.toString(),"") }
        val previous=before.copy(turns=all.take(4))
        val current=before.copy(turns=all.drop(2),more=true)
        assertEquals(current,current.merge(before))
        assertEquals(all,current.merge(previous).turns)
        assertEquals(previous,previous.merge(current))
        assertEquals(before,before.merge(previous))
    }
}

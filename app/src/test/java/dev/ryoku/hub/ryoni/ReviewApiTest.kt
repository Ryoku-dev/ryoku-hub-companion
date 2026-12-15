package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReviewApiTest {
    private val id="3".repeat(32)
    private val thread="a".repeat(32)
    private val approval=Review(id,"","Bot","confirm","Run tests?","go test",emptyList(),emptyList())

    @Test fun permissionDecisionsAreExplicitAndTyped() {
        assertFalse(approval.payload(Reply.Confirm(false)).getBoolean("allow"))
        assertTrue(approval.payload(Reply.Confirm(true)).getBoolean("allow"))
        assertThrows(IllegalArgumentException::class.java) { approval.payload(Reply.Cancel) }
        assertThrows(IllegalArgumentException::class.java) { approval.copy(kind="desktop").payload(Reply.Confirm(true)) }
        assertThrows(IllegalArgumentException::class.java) { approval.copy(kind="input").payload(Reply.Text("界".repeat(4001))) }
        assertThrows(IllegalArgumentException::class.java) { approval.copy(kind="select").payload(Reply.Text("wrong")) }
    }

    @Test fun questionsAreBoundToTheirThreadAndOriginalOptions() {
        val json=JSONObject("""{"reviews":[{"id":"$id","thread":"$thread","origin":"Desk","kind":"ask","title":"Help","questions":[{"id":"$id","question":"Which?","options":["A","B"]}]}]}""")
        assertThrows(IllegalArgumentException::class.java) { json.reviews() }
        val item=json.reviews(thread).single()
        assertTrue(item.payload(Reply.Cancel).getBoolean("cancelled"))
        fun answer(choice:Choice)=item.payload(Reply.Answers(mapOf(id to choice)))
        assertThrows(IllegalArgumentException::class.java) { answer(Choice(setOf("A","B"))) }
        assertThrows(IllegalArgumentException::class.java) { answer(Choice(setOf("C"))) }
        assertThrows(IllegalArgumentException::class.java) { answer(Choice()) }
        val value=answer(Choice(text="Other"))
        assertEquals(thread,value.getString("thread"))
        val row=value.getJSONArray("answers").getJSONObject(0)
        assertEquals(0,row.getJSONArray("selectedOptions").length())
        assertEquals("Other",row.getString("customInput"))
    }
}

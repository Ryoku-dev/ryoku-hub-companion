package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ComposerApiTest {
    private val thread="9".repeat(32)
    @Test fun keepsLiveProgressAndQueueSeparate() {
        val data=JSONObject("""{"thread":{"id":"$thread"},"queue":[{"type":"steering","text":"now"}],"progress":{"context":{"contextTokens":700,"contextLimit":8000},"tools":[{"name":"Read","state":"running"}],"plan":[{"text":"Look","state":"completed"}],"levels":["high"],"thinking":"high"}}""")
        val chat=data.transcript(thread)
        assertEquals(8000L,chat.progress.limit)
        assertEquals("Read",chat.progress.tools.single().name)
        assertEquals("Look",chat.progress.plan.single().name)
        assertEquals("high",chat.progress.effort)
        val row=chat.queue.single()
        val op=ThreadAction("editQueue",row.text,row.kind).body()
        assertEquals("remove",op.getString("action"))
        assertEquals("steering",op.getString("queue"))
    }
    @Test fun sendsOnlyChosenAttachmentsAndUsesScopedModels() {
        val photo=Attachment("photo.png","image/png","YQ==",null)
        val text=Attachment("readme.txt","text/plain","",null,"Answer")
        val sent=ThreadAction("send","Review").body(listOf(photo,text))
        assertEquals(1,sent.getJSONArray("images").length())
        assertEquals("Review\n\n[readme.txt]\nAnswer",sent.getString("text"))
        assertThrows(IllegalArgumentException::class.java) { ThreadAction("queue","later").body(listOf(photo)) }
        assertThrows(IllegalArgumentException::class.java) { ThreadAction("model","plain-name").body() }
        assertEquals(thread,ThreadAction("model",thread).body().getString("model"))
    }
}

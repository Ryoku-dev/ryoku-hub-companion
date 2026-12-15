package dev.ryoku.hub.kit

import dev.ryoku.hub.ui.BotLine
import dev.ryoku.hub.ui.Download
import dev.ryoku.hub.ui.KitState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KitApiTest {
    private val id = "ab".repeat(16)
    private val thread = "0e".repeat(16)
    private val bot = """{"id":"$id","name":"夏","portrait":"ghost","state":"approval",
        "status":"Approval on desktop","thread":"$thread","blocked":"Review on desktop"}"""

    @Test fun queuePreservesLargeFilesAndUnknownSizes() {
        val jobs = JSONObject("""{"downloads":[
            {"id":"$id","name":"video.mp4","state":"active","size":9876543210,"done":5,"speed":42},
            {"id":"$thread","name":"track.flac","state":"resolving","size":-1}
        ]}""").downloads()
        assertEquals(9876543210L, jobs.first().size)
        assertEquals(42L, jobs.first().speed)
        assertEquals(0L, jobs.last().size)
        assertEquals(0L, jobs.last().speed)
    }

    @Test fun onlyFinishedJobsWithSeparateFileHandlesCanBeSaved() {
        fun read(key: String, state: String = "done", name: String = "music.apk", size: Long = 7620) =
            JSONObject("""{"downloads":[{"id":"$id","name":"Job","state":"$state",
                "file":{"id":"$key","name":"$name","size":$size}}]}""").downloads().single()
        val file = requireNotNull(read(thread).file)
        assertEquals(thread,file.id)
        assertEquals("music.apk",file.name)
        assertEquals(7620L,file.bytes)
        assertNull(read(thread,"active").file)
        assertNull(read(id).file)
        assertNull(read("../files").file)
        assertNull(read(thread,name="../Music.apk").file)
        assertNull(read(thread,size=-1).file)
        assertNull(read(thread,size=536870913).file)
    }

    @Test fun traceFollowsTheCurrentQueueWithoutChangingTheLinkBeingTyped() {
        val job = Download(id, "download", "active", 2048, 1024, 42)
        var state = KitState(url = "https://example.invalid/")
        repeat(50) { state = state.queue(listOf(job.copy(speed = it.toLong()))) }
        assertEquals(40,state.rates.size)
        assertEquals(49L,state.rates.last())
        assertEquals("https://example.invalid/",state.url)
        assertTrue(state.queue(listOf(job.copy(speed = 0, state = "paused"))).rates.isEmpty())
    }

    @Test fun conversationUsesTheSelectedBotAndKeepsTheApprovalOnDesktop() {
        val entry = JSONObject("""{"bots":[$bot]}""").bots().single()
        val (current,lines) = JSONObject("""{"bot":$bot,
            "messages":[{"mine":true,"text":"Hi"},{"mine":false,"text":"Hello!"}]}""").conversation()
        assertEquals(entry,current)
        assertEquals("夏",current.name)
        assertEquals("Review on desktop",current.blocked)
        assertEquals(thread,current.thread)
        assertEquals(listOf(BotLine(true,"Hi"),BotLine(false,"Hello!")),lines)
    }

    @Test fun fullAccessIsDisplayedWithoutChangingTheDesktopDecision() {
        val full = JSONObject(bot).put("permission","full").put("blocked","")
        val (selected,_) = JSONObject("""{"bot":$full,"messages":[]}""").conversation()
        assertEquals("full",selected.permission)
        assertEquals("",selected.blocked)
        full.put("blocked","Waiting for a reply")
        assertEquals("Waiting for a reply",JSONObject("""{"bots":[$full]}""").bots().single().blocked)
    }

    @Test fun rejectInvalidHandles() {
        listOf("", "../clipboard", "abc", "a".repeat(33)).forEach { wrong ->
            assertThrows(IllegalArgumentException::class.java) {
                JSONObject("""{"bots":[${bot.replace(id,wrong)}]}""").bots()
            }
            assertThrows(IllegalArgumentException::class.java) {
                JSONObject("""{"bots":[${bot.replace(thread,wrong)}]}""").bots()
            }
            assertThrows(IllegalArgumentException::class.java) {
                JSONObject("""{"downloads":[{"id":"$wrong","name":"a","state":"queued"}]}""").downloads()
            }
        }
    }
}

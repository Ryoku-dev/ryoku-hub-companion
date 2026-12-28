package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.ThreadDefault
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

    // A time alone reads as today, so an older message says its day too.
    @Test fun anOlderMessageSaysItsDay() {
        val now=System.currentTimeMillis()
        val old=now-3*24*60*60*1000L
        val turns=JSONObject("""{"thread":{"id":"$id"},"messages":[
            {"id":"$id","mine":true,"text":"Old","at":$old},{"id":"$id","mine":true,"text":"New","at":$now}]}""")
            .transcript(id).turns
        val day=java.time.Instant.ofEpochMilli(old).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))
        assertTrue(turns[0].time,turns[0].time.startsWith("$day "))
        assertEquals(savedClock(now),turns[1].time)
        assertFalse(turns[1].time.contains(java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))))
    }

    @Test fun aThreadWhoseAnswerWasStoppedIsReadAsStopped() {
        val threads=JSONObject("""{"threads":[{"id":"$id","title":"A","project":"local","stopped":true},
            {"id":"$id","title":"B","project":"local"}]}""").workspace().threads
        assertEquals(listOf(true,false),threads.map { it.stopped })
    }

    @Test fun aTaskWhoseRunBrokeIsReadAsFailed() {
        val tasks=JSONObject("""{"tasks":[{"id":"$id","title":"A","state":"held","failed":true},
            {"id":"$id","title":"B","state":"held"}]}""").workspace().tasks
        assertEquals(listOf(true,false),tasks.map { it.failed })
    }

    @Test fun aStoppedAnswerIsReadAsStopped() {
        val turns=JSONObject("""{"thread":{"id":"$id"},"messages":[
            {"id":"$id","mine":false,"text":"Half","stopped":true},{"id":"$id","mine":false,"text":"Whole"}]}""")
            .transcript(id).turns
        assertEquals(listOf(true,false),turns.map { it.stopped })
    }

    // Ryoni lists every computer, so its memory is one for all of them and keeps them apart by key.
    @Test fun equalThreadsOfTwoComputersKeepTheirOwnPlaces() {
        val memory=ConversationMemory()
        val first=ownKey("a",id)
        assertNotSame(memory.position(first),memory.position(ownKey("b",id)))
        assertSame(memory.position(first),memory.position(first))
    }

    // The page holds words and requests of the thread it shows, so a notice that names one starts a page.
    @Test fun aThreadNamedByANoticeGetsAPageOfItsOwn() {
        val memory=ConversationMemory()
        memory.threadPeer.value="a"
        memory.threadId.value=id
        val before=memory.page.intValue
        memory.noticed("b",id)
        assertEquals("b",memory.threadPeer.value)
        assertEquals(id,memory.threadId.value)
        assertNotEquals(before,memory.page.intValue)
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

    // An older desktop refuses fields it has not met, so nothing new goes to it.
    @Test fun anOlderDesktopSeesOnlyTheFieldsItKnows() {
        val old=ThreadAction("send","Write more").body()
        assertEquals("""{"action":"send","text":"Write more"}""",old.toString())
        assertFalse(old.has("request"))
        val fresh=ThreadAction("send","Write more").body(emptyList(),id,dedupVersion)
        assertEquals(id,fresh.getString("request"))
        assertEquals("send",fresh.getString("action"))
        val born=JSONObject("""{"projects":[],"threads":[],"tasks":[]}""").desktopVersion()
        assertEquals(1,born)
        val thread=newThreadBody(id,"high","ask",id,1)
        assertEquals("""{"model":"$id"}""",thread.toString())
        val newer=newThreadBody(id,"high","ask",id,dedupVersion)
        assertEquals("high",newer.getString("effort"))
        assertEquals("ask",newer.getString("permission"))
        assertEquals(id,newer.getString("request"))
        val job=OutboxJob(id,id,JobKind.Task,1L,model=id,effort="low",text="Make it so")
        assertEquals("""{"action":"create","text":"Make it so"}""",taskBody(job,1).toString())
        assertEquals(id,taskBody(job,dedupVersion).getString("request"))
    }

    @Test fun theThreadRequestsCarryWhatTheDesktopAskedFor() {
        assertEquals("""{"action":"delete"}""",ThreadAction("delete").body().toString())
        assertEquals("""{"action":"retry"}""",ThreadAction("retry").body().toString())
        assertEquals("""{"action":"compact"}""",ThreadAction("compact").body().toString())
        assertEquals("ask",ThreadAction("access","ask").body().getString("permission"))
        assertEquals(90_000L,ThreadAction("snooze","90000").body(emptyList(),id,dedupVersion).getLong("until"))
        assertFalse(ThreadAction("snooze","").body(emptyList(),id,dedupVersion).has("until")) // no moment, nothing to say
        assertFalse(ThreadAction("snooze","90000").body().has("until")) // an older desktop has not met it
        assertEquals("""{"action":"restore"}""",restoreBody().toString())
        assertThrows(IllegalArgumentException::class.java) { ThreadAction("access","everything").body() }
    }

    @Test fun theDefaultOfANewThreadComesWithTheEngines() {
        val data=JSONObject("""{"options":[{"id":"$id","engine":"Codex","model":"Default model"}],
            "default":{"model":"Atlas Large","effort":"high","access":"ask"}}""")
        assertEquals(ThreadDefault("Atlas Large","high","ask"),data.threadDefault())
        // A third name for the default is not shown: the engine's own row goes by the engine.
        assertEquals("Codex",data.engines().single().name)
        assertEquals(ThreadDefault(),JSONObject("""{"options":[]}""").threadDefault())
    }

    @Test fun enginesComeBackWithTheirEffortLevels() {
        val rows=JSONObject("""{"options":[{"id":"$id","engine":"codex","model":"gpt","default":true,"efforts":["low","high"],"effort":"low"}]}""").engines()
        assertEquals(listOf("low","high"),rows.single().efforts)
        assertEquals("low",rows.single().effort)
        assertTrue(rows.single().preferred)
        assertEquals(3,JSONObject("""{"version":3}""").desktopVersion())
        val gone=JSONObject("""{"threads":[{"id":"$id","title":"Old note","deleted":40}]}""").trash()
        assertEquals("Old note",gone.single().title)
        assertEquals(40L,gone.single().deleted)
    }
}

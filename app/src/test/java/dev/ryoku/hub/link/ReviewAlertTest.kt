package dev.ryoku.hub.link

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReviewAlertTest {
    @Test fun ignoresLockedRequestsAndUnknownFields() {
        val id="1".repeat(32)
        val data=JSONObject("""{"reviewIds":["$id","$id","private details",null]}""")
        assertTrue(data.pendingReviews().isEmpty())
        assertEquals(setOf(id),data.put("unlocked",true).pendingReviews())
        assertTrue(data.put("unlocked",false).pendingReviews().isEmpty())
        assertTrue(JSONObject().put("unlocked",true).pendingReviews().isEmpty())
    }

    // No list means the desktop was never asked. An empty one is an answer: nothing is busy.
    @Test fun namesTheThreadsStillBusy() {
        val id="2".repeat(32)
        assertNull(JSONObject().ryoniWorking())
        assertEquals(emptySet<String>(),JSONObject("""{"working":[]}""").ryoniWorking())
        assertEquals(setOf(id),JSONObject("""{"working":["$id","short",null,"$id"]}""").ryoniWorking())
        assertEquals(setOf(id),JSONObject("""{"unlocked":false,"working":["$id"]}""").ryoniWorking())
    }
}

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
}

package dev.ryoku.hub.ryoni

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardPaneTest {
    // The computer sends its own word for a stage. Home says what the task board says for it.
    @Test fun homeWordsATaskAsTheBoardDoes() {
        val data=JSONObject("""{"usage":{"totals":{}},"recent":[
          {"title":"Ship","bot":"Orbit","state":"held","failed":true},
          {"title":"Wait","bot":"Pip","state":"held"},
          {"title":"Ask","bot":"","state":"ask"}],
          "upcoming":[{"title":"Digest","bot":"Pip","state":"Daily"}]}""").summary()
        assertEquals(listOf("Orbit · Failed","Pip · Paused","Question"),data.recent.map { it.detail })
        assertEquals(listOf("Pip · Daily"),data.upcoming.map { it.detail })
    }
}

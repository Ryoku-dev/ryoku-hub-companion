package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.WorkItem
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

    @Test fun homeSaysWhyATaskFailed() {
        val data=JSONObject("""{"usage":{"totals":{}},"recent":[
          {"title":"Ship","bot":"Orbit","state":"held","failed":true},
          {"title":"Wait","bot":"Pip","state":"held"}]}""").summary()
        val tasks=listOf(WorkItem("Ship","Old reason","Orbit","held",updated=1,failed=true),
            WorkItem("Ship","Pick a model first.","Orbit","held",updated=2,failed=true),
            WorkItem("Ship","A report","Orbit","done",updated=3),
            WorkItem("Wait","Its own words","Pip","held",updated=4))
        assertEquals(listOf("Pick a model first.",""),data.explained(tasks).recent.map { it.reason })
    }

    // Two computers, two bots, one title: a row must carry its own bot's reason, not the newest one's.
    @Test fun twoBotsOneTitleGetTheirOwnReasons() {
        val data=JSONObject("""{"usage":{"totals":{}},"recent":[
          {"title":"Ship","bot":"Orbit","state":"held","failed":true},
          {"title":"Ship","bot":"Pip","state":"held","failed":true}]}""").summary()
        val tasks=listOf(WorkItem("Ship","Orbit out of credits","Orbit","held",updated=1,failed=true),
            WorkItem("Ship","Pip hit a model error","Pip","held",updated=2,failed=true))
        assertEquals(listOf("Orbit out of credits","Pip hit a model error"),data.explained(tasks).recent.map { it.reason })
    }
}

package dev.ryoku.hub.ryoni

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkspaceApiTest {
    @Test fun usageReadsDesktopCountersAndSkipsUnavailableLimits() {
        val summary=JSONObject("""{
          "usage":{"days":7,"conversations":3,"totals":{"tokens":4800000123,"cost":1.2,"cacheRead":11,"cacheWrite":3},
            "providers":[{"provider":"test","totals":{"tokens":10,"cost":0.02}}],
            "daily":[{"date":"2026-12-01","tokens":321,"cost":0.1}]}
        }""").summary()
        assertEquals(4_800_000_123L,summary.total)
        assertEquals(11L,summary.cacheRead)
        assertEquals(3L,summary.cacheWrite)
        assertEquals("$1.20",summary.cost)
        assertEquals(321L,summary.daily.single().tokens)
        assertTrue(summary.limits.isEmpty())
        assertEquals("test",summary.providers.single().name)
    }

    @Test fun dashboardKeepsRemainingOnlyCreditsAndUpcomingAutomations() {
        val result=JSONObject("""{
          "usage":{"totals":{}},
          "prowl":{"saved":3471,"indexed":2},
          "upcoming":[{"title":"Check updates","state":"Daily","at":1000}],
          "limits":[{"label":"Balance","provider":"test","remaining":12,"unit":"credits"},
            {"label":"Monthly","provider":"test","used":30,"limit":60}]
        }""").summary()
        assertEquals(3471L,result.prowl?.saved)
        assertEquals("Check updates",result.upcoming.single().title)
        assertEquals("12 credits left",result.limits.first().balance)
        assertNull(result.limits.first().used)
        assertEquals(50f,result.limits.last().used)
    }

    @Test fun taskActionsRequireAValidHandleWhileOldDesktopsStayReadable() {
        val key="ef".repeat(16)
        val rows=JSONObject("""{"tasks":[{"id":"$key","title":"Respond","flow":true,"state":"ask"},{"title":"Older"}]}""")
            .workspace().tasks
        assertTrue(rows.first().flow)
        assertEquals(key,rows.first().id)
        assertFalse(rows.last().flow)
        assertThrows(IllegalArgumentException::class.java) {
            JSONObject("""{"tasks":[{"id":"../project","title":"Task","flow":true}]}""").workspace()
        }
    }
}

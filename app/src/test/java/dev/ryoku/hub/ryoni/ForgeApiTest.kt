package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.ForgeDetail
import dev.ryoku.hub.ui.ForgeFilter
import dev.ryoku.hub.ui.ForgeList
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ForgeApiTest {
    private val project = "ab".repeat(16)
    private val repo = "ryoku-dev/sample"

    @Test fun filtersAndSearchStayOnTheChosenProject() {
        assertEquals("ryoni/projects/$project/issues?page=1&state=open&q=bug+%26+%23one%3F",
            ForgeFilter(query = "bug & #one?").path(project,1,null))
        val pulls = ForgeFilter(true,"merged")
        assertEquals("ryoni/projects/$project/pulls?page=2&state=merged&q=",pulls.path(project,2,null))
        assertEquals("ryoni/projects/$project/pulls/92?page=3",pulls.path(project,3,92))
        assertThrows(IllegalArgumentException::class.java) { pulls.path("../issues",1,null) }
        assertThrows(IllegalArgumentException::class.java) { pulls.path(project,35,null) }
        assertThrows(IllegalArgumentException::class.java) { pulls.path(project,101,2) }
        assertThrows(IllegalArgumentException::class.java) { pulls.path(project,1,0) }
        assertThrows(IllegalArgumentException::class.java) { ForgeFilter(state = "merged").path(project,1,null) }
    }

    @Test fun searchUsesUnicodeCodePointsAndRejectsControls() {
        val limit = "🎵".repeat(130)
        assertTrue(ForgeFilter(query = limit).path(project,1,null).contains("%F0%9F%8E%B5"))
        for (query in listOf(limit + "X", "first\nsecond")) {
            assertThrows(IllegalArgumentException::class.java) { ForgeFilter(query = query).path(project,1,null) }
        }
    }

    private fun item(n: Int) = JSONObject().put("number",n).put("title","Clean up")
        .put("author","Rei").put("updated","2026-12-05T16:00:00Z").put("state","OPEN")
        .put("labels",JSONArray().put("bug")).put("comments",4).put("draft",true)
        .put("url","https://github.com/$repo/pull/$n")

    private fun page(vararg numbers: Int) = JSONObject().put("repository",repo)
        .put("items",JSONArray(numbers.map(::item))).put("total",3).put("more",true)

    @Test fun pagingDeduplicatesAndRefreshReplacesTheList() {
        val first = ForgeList().withPage(page(3,2),1,true)
        val list = first.withPage(page(2,1).put("more",false),2,true)
        assertEquals(listOf(3,2,1),list.items.map { it.number })
        assertEquals(3,list.total)
        assertFalse(list.more)
        val result = list.items.first()
        assertEquals(listOf("bug"),result.labels)
        assertEquals("open",result.state)
        assertTrue(result.draft)
        assertTrue(result.updated.isNotBlank())
        assertEquals("https://github.com/$repo/pull/3",result.url)
        assertEquals(1,list.withPage(page(9),1,true).items.size)
        assertThrows(IllegalArgumentException::class.java) {
            first.withPage(page(2).put("repository","other/repo"),2,true)
        }
    }

    @Test fun externalLinksMustMatchTheIssueAndRepository() {
        for (url in listOf("file:///tmp/x","javascript:open()","https://github.com/$repo/issues/3",
                    "https://github.com/another/project/pull/3","https://github.com/$repo/pull/300")) {
            val data = page().put("items",JSONArray().put(item(3).put("url",url)))
            assertEquals("",ForgeList().withPage(data,1,true).items.single().url)
        }
    }

    private fun thread(vararg times: Int): JSONObject {
        val replies = times.map { index ->
            JSONObject().put("id","comment:$index").put("author","Jun")
                .put("body","note $index").put("at","2026-12-0${index}T15:45:00Z")
        }
        return JSONObject().put("repository",repo).put("item",item(1)).put("body","Test report")
            .put("comments",JSONArray(replies)).put("more",true)
    }

    @Test fun commentsFromReviewAndDiscussionAreSortedAndCanBeRetried() {
        val initial = ForgeDetail(ForgeList().withPage(page(1),1,true).items.single())
        val first = initial.withPage(thread(2,4),1,repo,true)
        val partial = first.withPage(thread(3).put("commentsError","Retry"),2,repo,true)
        assertEquals("Test report",partial.body)
        assertEquals("Retry",partial.commentsError)
        assertEquals(1,partial.page)
        val done = partial.withPage(thread(3,1).put("more",false),2,repo,true)
        assertEquals(listOf("note 1","note 2","note 3","note 4"),done.comments.map { it.body })
        assertFalse(done.more)
        assertNull(done.commentsError)
        assertThrows(IllegalArgumentException::class.java) {
            first.withPage(thread().put("item",item(2)),2,repo,true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            first.withPage(thread().put("repository","another/repo"),2,repo,true)
        }
    }
    @Test fun pullTabsPinTheirRemoteAndRejectCrossRepositoryRequests() {
        val pulls=ForgeFilter(pulls=true)
        for (tab in listOf("conversation","files","checks","commits")) {
            assertEquals("ryoni/projects/$project/pulls/92?page=1&repo=ryoku-dev%2Fsample&tab=$tab",
                pulls.path(project,1,92,repo,tab))
        }
        assertThrows(IllegalArgumentException::class.java) { pulls.path(project,1,92,"a/../b","files") }
        assertThrows(IllegalArgumentException::class.java) { ForgeFilter().path(project,1,92,repo,"files") }
        assertThrows(IllegalArgumentException::class.java) { pulls.path(project,1,92,repo,"write") }
        val item=ForgeList().withPage(page(1),1,true).items.single()
        val body=thread().put("item",item(1).put("checks","passing").put("head","new").put("base","main"))
            .put("comments",JSONArray().put(JSONObject().put("id","a.kt").put("author","a.kt")
                .put("body","+line").put("at","modified  +1  −0")))
        val result=ForgeDetail(item,tab="files").withPage(body,1,repo,true)
        assertEquals("files",result.tab)
        assertEquals("passing",result.item.checks)
        assertEquals("new",result.item.head)
        assertEquals("modified  +1  −0",result.comments.single().date)
    }
}

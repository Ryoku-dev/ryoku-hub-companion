package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.YouTubeLibrary
import dev.ryoku.hub.ui.YouTubeLibraryDenied
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountAccessTest {
    @Test fun expiredReadRenewsOnceAndRetriesTheSameRequest() = runBlocking {
        val requested = mutableListOf<String>()
        val page = YouTubeLibrary(next = "page2")
        val result = authorizedLibrary("old", { "new" }) {
            requested.add(it)
            if (it == "old") throw YouTubeAccessExpired()
            page
        }
        assertEquals(page,result)
        assertEquals(listOf("old","new"),requested)
    }

    @Test fun repeatedDenialDoesNotLoopOrRequestUnnecessaryConsent() {
        var refreshes = 0
        assertThrows(YouTubeAccessExpired::class.java) {
            runBlocking { authorizedLibrary("old",{ refreshes++; "new" }) { throw YouTubeAccessExpired() } }
        }
        assertThrows(YouTubeLibraryDenied::class.java) {
            runBlocking { authorizedLibrary("old",{ refreshes++; "new" }) { throw libraryDenied("") } }
        }
        assertEquals(1,refreshes)
    }

    @Test fun accountBatchesIncludeEveryPageOnceAndRejectACursorLoop() {
        val first = RyoTrack("a","","Song A")
        val second = RyoTrack("b","","Song B")
        val page = YouTubeLibrary(listOf(first),next = "next")
        val results = runBlocking {
            page.allSongs { if (it == "next") YouTubeLibrary(next = "last") else YouTubeLibrary(listOf(first,second)) }
        }
        assertEquals(listOf(first,second),results)
        assertThrows(IllegalStateException::class.java) { runBlocking { page.allSongs { page } } }
    }

    @Test fun validEmptyLibraryAndAccessErrorsAreDistinct() {
        assertEquals(YouTubeLibrary(),parseLibrary(JSONObject(),false))
        fun reason(value: String) = libraryDenied("""{"error":{"errors":[{"reason":"$value"}]}}""").reason
        assertTrue(reason("accessNotConfigured").contains("YouTube Data API"))
        assertTrue(reason("quotaExceeded").contains("daily"))
        assertFalse(reason("private details").contains("private details"))
    }
}

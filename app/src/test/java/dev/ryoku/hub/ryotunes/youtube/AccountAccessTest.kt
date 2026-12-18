package dev.ryoku.hub.ryotunes.youtube

import com.google.android.gms.common.api.CommonStatusCodes
import dev.ryoku.hub.ui.GoogleAccess
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.YouTubeLibrary
import dev.ryoku.hub.ui.YouTubeLibraryDenied
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountAccessTest {
    private fun libraryDenied(body: String) = libraryFailure(403,body) as YouTubeLibraryDenied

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

    @Test fun missingChannelIsNotAnExpiredToken() {
        var refreshes = 0
        val body = """{"error":{"errors":[{"reason":"youtubeSignupRequired"}]}}"""
        val denial = assertThrows(YouTubeLibraryDenied::class.java) {
            runBlocking { authorizedLibrary("old",{ refreshes++; "new" }) { throw libraryFailure(401,body) } }
        }
        assertEquals(0,refreshes)
        assertTrue(denial.reason.contains("channel"))
        assertTrue(libraryFailure(401,"") is YouTubeAccessExpired)
        assertTrue(libraryFailure(401,"""{"error":{"errors":[{"reason":"authError"}]}}""") is YouTubeAccessExpired)
    }

    @Test fun anUnconfiguredProjectIsDifferentFromInsufficientPermissions() {
        val disabled = """{"error":{"errors":[{"reason":"forbidden"}],"details":[{"reason":"SERVICE_DISABLED"}]}}"""
        assertTrue(libraryDenied(disabled).reason.contains("YouTube Data API"))
        assertTrue(libraryDenied("""{"error":{"errors":[{"reason":"insufficientPermissions"}]}}""").reason.contains("read access"))
    }

    @Test fun onlyAcceptTokensWithYouTubeReadAccess() {
        val allowed = listOf("https://www.googleapis.com/auth/youtube.readonly")
        assertEquals("valid",libraryToken("valid",allowed))
        assertNull(libraryToken(null,allowed))
        assertNull(libraryToken(" ",allowed))
        assertNull(libraryToken("unrelated",listOf("openid")))
    }

    @Test fun setupErrorsAreVisibleEvenWhenPlayServicesReturnsCancellation() {
        val canceled = CommonStatusCodes.CANCELED
        assertEquals(GoogleAccess.Unregistered,signInFailure(CommonStatusCodes.DEVELOPER_ERROR,null).first)
        assertEquals(GoogleAccess.Unregistered,signInFailure(canceled,"This Android application is not registered to use OAuth2.0").first)
        assertEquals(GoogleAccess.Unregistered,signInFailure(canceled,"[28444] Developer console is not set up correctly.").first)
        assertEquals(GoogleAccess.Available,signInFailure(canceled,null).first)
        assertTrue(signInFailure(CommonStatusCodes.NETWORK_ERROR,null).second.contains("connection"))
        assertFalse(signInFailure(9999,"private details").second.contains("private details"))
    }

    @Test fun pickerFailuresDistinguishReauthenticationFromConfigurationAndDismissal() {
        val reauth = signInFailure(16,"[16] Account reauth failed.")
        assertEquals(GoogleAccess.Available,reauth.first)
        assertTrue(reauth.second.contains("verify"))
        assertTrue(reauth.second.contains("16"))
        assertNotEquals(reauth,signInFailure(16,null))
        assertEquals(GoogleAccess.Unregistered,signInFailure(28444,null).first)
        assertEquals(GoogleAccess.Unregistered,signInFailure(16,"[28444]").first)
        assertEquals(GoogleAccess.Available,signInFailure(16,"User canceled").first)
    }

    @Test fun unavailableSignInPointsToMicroGAtTheUsersDiscretion() {
        assertTrue(signInFailure(CommonStatusCodes.INTERNAL_ERROR,null).second.contains("microG"))
        assertTrue(signInFailure(CommonStatusCodes.INTERNAL_ERROR,null).second.contains("8"))
        assertTrue(signInFailure(CommonStatusCodes.DEVELOPER_ERROR,null).second.contains("microG"))
        assertTrue(signInFailure(28444,null).second.contains("microG"))
    }

    @Test fun optionalChannelLookupCannotFailTheSignIn() {
        val result = JSONObject("""{"items":[{"snippet":{"title":"  Night Drive  "}}]}""")
        assertEquals("Night Drive",channelName { result })
        assertNull(channelName { JSONObject() })
        assertNull(channelName { throw java.io.IOException("offline") })
        assertNull(channelName { throw YouTubeAccessExpired() })
        assertNull(channelName { throw libraryDenied("disabled") })
    }

    @Test fun validEmptyLibraryAndAccessErrorsAreDistinct() {
        assertEquals(YouTubeLibrary(),parseLibrary(JSONObject(),false))
        fun reason(value: String) = libraryDenied("""{"error":{"errors":[{"reason":"$value"}]}}""").reason
        assertTrue(reason("accessNotConfigured").contains("YouTube Data API"))
        assertTrue(reason("quotaExceeded").contains("daily"))
        assertFalse(reason("private details").contains("private details"))
    }
}

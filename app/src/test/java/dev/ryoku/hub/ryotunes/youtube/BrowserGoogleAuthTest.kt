package dev.ryoku.hub.ryotunes.youtube

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class BrowserGoogleAuthTest {
    private fun query(form: String) = form.split("&").associate {
        val i = it.indexOf('=')
        URLDecoder.decode(it.substring(0,i),"UTF-8") to URLDecoder.decode(it.substring(i+1),"UTF-8")
    }

    @Test fun pkceMatchesTheKnownS256Vector() {
        // RFC 7636 appendix B
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun verifierAndStateAre43UrlSafeCharsAndChallengeIsSha256OfTheVerifier() {
        val random = SecureRandom()
        val verifier = randomToken(random)
        val state = randomToken(random)
        for (value in listOf(verifier,state)) {
            assertEquals(43,value.length)
            assertTrue(value.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        }
        assertNotEquals(verifier,state)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(digest),pkceChallenge(verifier))
    }

    @Test fun authUrlCarriesEveryRequiredParameterWithEncoding() {
        val url = googleAuthUrl("client-123","http://127.0.0.1:54321","chal","a b&c=d")
        assertTrue(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"))
        val q = query(URI(url).rawQuery)
        assertEquals("client-123",q["client_id"])
        assertEquals("http://127.0.0.1:54321",q["redirect_uri"])
        assertEquals("code",q["response_type"])
        assertEquals("https://www.googleapis.com/auth/youtube.readonly",q["scope"])
        assertEquals("chal",q["code_challenge"])
        assertEquals("S256",q["code_challenge_method"])
        assertEquals("a b&c=d",q["state"])
        assertEquals("offline",q["access_type"])
        assertEquals("consent",q["prompt"])
    }

    @Test fun redirectParsingExtractsCodeAndState() {
        val q = redirectQuery("GET /?state=s1&code=c1 HTTP/1.1")!!
        assertEquals("s1",q["state"])
        assertEquals("c1",q["code"])
        assertEquals("c1",redirectCode(q,"s1"))
        assertEquals("c+1&x",redirectCode(redirectQuery("GET /?state=s1&code=c%2B1%26x HTTP/1.1")!!,"s1"))
    }

    @Test fun unrelatedRequestsAreIgnored() {
        assertNull(redirectQuery("GET /favicon.ico HTTP/1.1"))
        assertNull(redirectQuery("GET / HTTP/1.1"))
        assertNull(redirectQuery("GET /other?code=x&state=s1 HTTP/1.1"))
        assertNull(redirectQuery("POST /?code=x&state=s1 HTTP/1.1"))
    }

    @Test fun stateMismatchIsRejectedBeforeAnyExchange() {
        val q = redirectQuery("GET /?state=evil&code=c1 HTTP/1.1")!!
        assertThrows(IOException::class.java) { redirectCode(q,"expected") }
        assertThrows(IOException::class.java) { redirectCode(emptyMap(),"expected") }
    }

    @Test fun deniedOrIncompleteRedirectsFailWithAUserMessage() {
        val denied = redirectQuery("GET /?state=s1&error=access_denied HTTP/1.1")!!
        assertTrue(assertThrows(IOException::class.java) { redirectCode(denied,"s1") }.message!!.contains("didn’t finish"))
        val other = redirectQuery("GET /?state=s1&error=invalid_scope HTTP/1.1")!!
        assertThrows(IOException::class.java) { redirectCode(other,"s1") }
        val noCode = redirectQuery("GET /?state=s1 HTTP/1.1")!!
        assertThrows(IOException::class.java) { redirectCode(noCode,"s1") }
    }

    @Test fun tokenResponseIsParsedAndNeedsYouTubeReadAccess() {
        val grant = parseGrant("""{"access_token":"at","refresh_token":"rt","expires_in":3600,
            "scope":"openid https://www.googleapis.com/auth/youtube.readonly"}""")!!
        assertEquals("at",grant.access)
        assertEquals("rt",grant.refresh)
        assertEquals(3600L,grant.expiresIn)
        assertEquals("at",libraryToken(grant.access,grant.granted))
        val narrow = parseGrant("""{"access_token":"at","scope":"openid"}""")!!
        assertNull(narrow.refresh)
        assertNull(libraryToken(narrow.access,narrow.granted))
        assertNull(parseGrant("""{"error":"invalid_grant"}"""))
        assertNull(parseGrant("not json"))
    }

    @Test fun exchangeFormSendsPkceAndNoSecret() {
        val q = query(exchangeForm("client-123","code+&=","verifier","http://127.0.0.1:54321"))
        assertEquals("client-123",q["client_id"])
        assertEquals("code+&=",q["code"])
        assertEquals("verifier",q["code_verifier"])
        assertEquals("authorization_code",q["grant_type"])
        assertEquals("http://127.0.0.1:54321",q["redirect_uri"])
        assertFalse(q.containsKey("client_secret"))
    }

    @Test fun refreshFormSendsTheRefreshGrantAndNoSecret() {
        val q = query(refreshForm("client-123","rt+&="))
        assertEquals("refresh_token",q["grant_type"])
        assertEquals("rt+&=",q["refresh_token"])
        assertEquals("client-123",q["client_id"])
        assertFalse(q.containsKey("client_secret"))
    }

    @Test fun invalidGrantMeansTheStoredRefreshTokenIsDead() {
        assertTrue(grantExpired("""{"error":"invalid_grant","error_description":"Token has been expired or revoked."}"""))
        assertFalse(grantExpired("""{"error":"invalid_client"}"""))
        assertFalse(grantExpired("""{"access_token":"at"}"""))
        assertFalse(grantExpired("not json"))
        assertEquals("invalid_grant",grantError("""{"error":"invalid_grant"}"""))
        assertNull(grantError("""{"access_token":"at"}"""))
    }

    @Test fun silentProbeConnectionDoesNotHangTheSignIn() {
        val server = ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))
        try {
            server.soTimeout = 6000
            var code: String? = null
            var failure: Exception? = null
            val worker = Thread {
                try { code = acceptRedirect(server,"s1",250) } catch (e: Exception) { failure = e }
            }
            worker.start()
            Socket().use { probe ->
                probe.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"),server.localPort),1000)
                Thread.sleep(600)
                val response = URL("http://127.0.0.1:${server.localPort}/?state=s1&code=real").openConnection()
                assertEquals(200,(response as java.net.HttpURLConnection).responseCode)
                response.inputStream.use { it.readBytes() }
            }
            worker.join(8000)
            assertNull(failure)
            assertEquals("real",code)
        } finally { server.close() }
    }

    @Test fun acceptTimesOutWhenNoRedirectArrives() {
        val server = ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))
        try {
            server.soTimeout = 300
            val error = assertThrows(IOException::class.java) { acceptRedirect(server,"s1",250) }
            assertTrue(error.message!!.contains("timed out"))
        } finally { server.close() }
    }
}

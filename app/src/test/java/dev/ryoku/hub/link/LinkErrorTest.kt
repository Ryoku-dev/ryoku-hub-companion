package dev.ryoku.hub.link

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.NoRouteToHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLException

class LinkErrorTest {
    private val thread = "ryoni/threads/" + "a".repeat(32)

    private fun failure(
        code: Int,
        body: String,
        path: String = thread,
 )= httpFailure(path, "POST", code, body.takeIf { it.isNotEmpty() }?.let(::JSONObject))

    @Test fun namedReasonsKeepTheDesktopSentence() {
        val locked = failure(403, """{"error":"Unlock your desktop to keep using Ryoni","code":"locked"}""")
        assertEquals("locked", locked.reason)
        assertEquals("Unlock your desktop to keep using Ryoni", locked.message)
        assertEquals(403, locked.code)
        assertTrue(locked.reached)
        assertEquals("denied", failure(403, """{"error":"Ryoni is off for this phone","code":"denied"}""").reason)
        assertEquals("offline", failure(503, """{"error":"Ryoni is not running","code":"offline"}""").reason)
        assertEquals("uncertain", failure(409, """{"error":"The request may have run twice","code":"uncertain"}""").reason)
    }

    @Test fun anUnlistedCodeIsNotAReason() {
        val plain = failure(403, """{"error":"Ryoni is off for this phone","code":"sideways"}""")
        assertEquals("", plain.reason)
        assertTrue(plain.message!!.contains("Super + K → Phone → Access"))
    }

    @Test fun anOlderDesktopStillSaysLockedByItsWords() {
        val old = failure(403, """{"error":"Unlock your desktop first"}""")
        assertEquals("locked", old.reason)
        assertEquals("Unlock your desktop first", old.message)
        assertEquals("", failure(403, """{"error":"Ryoni is off for this phone"}""").reason)
    }

    @Test fun codesWithoutABodyKeepTheFixedSentences() {
        assertTrue(failure(401, "").message!!.contains("Pair it again"))
        assertEquals(401, failure(401, "").code)
        assertEquals("", failure(404, "").reason)
        assertTrue(failure(404, "").message!!.contains("no longer available"))
        // An access change or a delete while a turn runs is answered by its own 409 sentence, and the
        // screens must show that, not our words.
        assertEquals("Wait for this turn before changing access.", failure(409, """{"error":"Wait for this turn before changing access."}""").message)
        assertTrue(failure(413, "").message!!.contains("too large"))
        assertTrue(failure(401, """{"error":"expired"}""", "pair").message!!.contains("Show a new code"))
        assertTrue(failure(500, "").message!!.contains("couldn’t finish"))
    }

    @Test fun aLongSentenceIsCutAndStillKept() {
        val long = failure(409, """{"error":"${"x".repeat(400)}","code":"uncertain"}""")
        assertEquals(180, long.message!!.length)
        assertEquals("uncertain", long.reason)
    }

    @Test fun onlyFailuresAfterSendingReachTheDesktop() {
        assertFalse(reachedBy(UnknownHostException("desk.local")))
        assertFalse(reachedBy(ConnectException("Connection refused")))
        assertFalse(reachedBy(SocketTimeoutException("connect timed out")))
        assertFalse(reachedBy(NoRouteToHostException("No route to host")))
        assertFalse(reachedBy(SSLHandshakeException("Certificate chain validation failed")))
        assertFalse(reachedBy(SSLPeerUnverifiedException("peer not verified")))
        val wrapped = SSLException("handshake failed").apply { initCause(CertificateException("rejected")) }
        assertFalse(reachedBy(wrapped))
        assertTrue(reachedBy(SSLException("closing not allowed")))
        assertTrue(reachedBy(SocketTimeoutException("Read timed out")))
        assertTrue(reachedBy(SocketTimeoutException("timeout")))
        assertTrue(reachedBy(java.io.IOException("unexpected end of stream")))
        assertTrue(httpFailure(thread, "POST", 403, JSONObject("""{"error":"x","code":"locked"}""")).reached)
        assertFalse(LinkException("never connected").reached)
    }

    // A link that resets after the last byte left is not a computer that never heard: it may have it,
    // and a shared file sent again would arrive twice.
    @Test fun aResetAfterSendingIsNotToldAsNeverReached() {
        fun told(error: Exception) = org.junit.Assert.assertThrows(LinkException::class.java) {
            kotlinx.coroutines.runBlocking { linkCall<Unit> { throw error } }
        }
        assertTrue(told(SSLException("Read error: I/O error during system call, Connection reset by peer")).reached)
        assertFalse(told(SSLHandshakeException("Certificate chain validation failed")).reached)
    }
}

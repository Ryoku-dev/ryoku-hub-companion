package dev.ryoku.hub.stream

import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.ui.PhoneMirrorState
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PhoneMirrorSessionTest {
    private fun status(value: String) = JSONObject().put("state",value)

    @Test fun detectedPhoneRequiresExplicitStartAndNeverAutoStartsAgain() = runBlocking {
        for (wire in listOf("ready","available")) {
            val calls = mutableListOf<Boolean>()
            val session = PhoneMirrorSession { start ->
                calls += start
                status(if (start) "started" else wire)
            }
            session.check(start = true)
            session.check()
            assertEquals(wire,session.state.wire)
            session.check(automatic = true)
            session.check(start = true)
            session.check(start = true)
            session.check(automatic = true)
            assertEquals(PhoneMirrorState.Started,session.state)
            assertEquals(listOf(false,false,true),calls)
        }
    }

    @Test fun setupStatesNeverOfferStartOrTreatAndroidAsDisabled() = runBlocking {
        for (wire in listOf("pairing","unauthorized","offline","unseen","tools","lan-required","ambiguous")) {
            val session = PhoneMirrorSession { start -> assertFalse(start); status(wire) }
            session.check()
            session.check(start = true)
            assertEquals(wire,session.state.wire)
            assertFalse(session.state.canStart)
        }
    }

    @Test fun phoneCanBecomeReadyWithoutReopeningMirror() = runBlocking {
        var wire = "unseen"
        val session = PhoneMirrorSession { status(wire) }
        session.check()
        wire = "available"
        session.check(automatic = true)
        assertEquals(PhoneMirrorState.Available,session.state)
        wire = "ready"
        session.check(automatic = true)
        assertEquals(PhoneMirrorState.Ready,session.state)
    }

    @Test fun staleDiscoveryCannotReplaceTheResultOfAnExplicitStart() = runBlocking {
        var count = 0
        val late = CompletableDeferred<Unit>()
        val session = PhoneMirrorSession { start ->
            if (start) status("started")
            else if (++count == 1) status("ready")
            else { late.await(); status("offline") }
        }
        session.check()
        val refresh = launch(start = CoroutineStart.UNDISPATCHED) { session.check(automatic = true) }
        session.check(start = true)
        late.complete(Unit)
        refresh.join()
        assertEquals(PhoneMirrorState.Started,session.state)
    }

    @Test fun unrecognizedAndRevokedDesktopResponsesFailClosed() = runBlocking {
        for (wire in listOf("","started","unknown")) {
            val session = PhoneMirrorSession { status(wire) }
            session.check()
            assertEquals(PhoneMirrorState.Error,session.state)
        }
        val session = PhoneMirrorSession { start ->
            if (start) throw LinkException("Forbidden",403)
            status("ready")
        }
        session.check()
        session.check(start = true)
        assertEquals(PhoneMirrorState.Error,session.state)
        assertTrue(session.error.orEmpty().contains("Mirror phone"))
        session.check(automatic = true)
        assertEquals(PhoneMirrorState.Error,session.state)
    }
}

package dev.ryoku.hub

import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import kotlinx.coroutines.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerPresenceTest {
    @Test fun oneOwnerPerPeer() {
        val ids = listOf("A","B","C","C")
        assertEquals(setOf("B","C"),presenceTargets(ids,"A",null,true))
        assertEquals(emptySet<String>(),presenceTargets(ids,"A","A",true))
        assertEquals(setOf("A","C"),presenceTargets(ids,null,"B",false,true))
        assertEquals(emptySet<String>(),presenceTargets(ids,null,null,false))
        assertEquals(emptySet<String>(),presenceTargets(ids,null,null,true,true))
    }

    @Test fun rejectedPeerDoesNotCancelOtherPresence() = runBlocking {
        val saved = listOf("A","B","B","C").map { Peer(it,it,"example.invalid",0,"test") }
        val rejected = CompletableDeferred<Unit>()
        val healthy = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val job = launch {
            keepPresent(saved,setOf("B","C")) { peer ->
                calls += peer.id
                if (peer.id == "B") {
                    rejected.complete(Unit)
                    throw LinkException("Pair again",401)
                }
                try {
                    healthy.complete(Unit)
                    awaitCancellation()
                } finally { stopped.complete(Unit) }
            }
        }
        withTimeout(5_000) {
            rejected.await()
            healthy.await()
            assertEquals(listOf("B","C"),calls.sorted())
            assertFalse(stopped.isCompleted)
            job.cancelAndJoin()
            assertTrue(stopped.isCompleted)
        }
    }

    @Test fun secondaryPresenceResumesAfterDesktopLockChanges() = runBlocking {
        val peer = Peer("B","B","example.invalid",0,"test")
        var attempts = 0
        withTimeout(15_000) {
            keepPresent(listOf(peer),setOf(peer.id)) {
                if (++attempts == 1) throw LinkException("Desktop lock state changed",403)
                currentCoroutineContext().cancel()
            }
        }
        assertEquals(2,attempts)
    }

    @Test fun missingEventsRetriesSlowlyWithAnUpdateHint() = runBlocking {
        val error = LinkException("Not found",404)
        val waits = mutableListOf<Long>()
        var session = Session(id = "A")
        val next = retryEventPoll(error,1500L,true,{ session = session.copy(detail = it) },{ waits.add(it) })
        assertEquals(listOf(30_000L),waits)
        assertEquals("Update Ryoku on this computer to stay connected.",session.detailFor("A"))
        assertNull(session.detailFor("B"))

        retryEventPoll(error,next,false,{ session = session.copy(detail = it) },{ waits.add(it) })
        assertEquals(listOf(30_000L,3000L),waits)
        assertEquals("Reconnecting…",session.detailFor("A"))
    }

    @Test fun rejectedEventSessionDoesNotRetryAndShowsTheHintOnlyForThatPeer() = runBlocking {
        val unauthorized = LinkException("Unauthorized",401)
        val thrown = runCatching {
            retryEventPoll(unauthorized,1500L,true,{ error("Unexpected retry state") },{ error("Unexpected retry") })
        }.exceptionOrNull()
        assertSame(unauthorized,thrown)
        for (session in listOf(Session(id = "A",rejected = "A"),Session(rejected = "A"))) {
            assertTrue(session.detailFor("A")!!.startsWith("Pair this computer again"))
            assertNull(session.detailFor("B"))
            assertNull(session.detailFor(null))
        }
    }
}

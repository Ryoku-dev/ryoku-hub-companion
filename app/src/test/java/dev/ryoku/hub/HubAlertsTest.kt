package dev.ryoku.hub

import dev.ryoku.hub.link.Events
import dev.ryoku.hub.ryoni.JobKind
import dev.ryoku.hub.ryoni.OutboxJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Which threads stopped working between two answers from the desktop, and which refused messages a queue
// list announces. Nothing here needs a phone, so it is checked as the plain words it grows from.
class HubAlertsTest {
    private val first = "a".repeat(32)
    private val second = "b".repeat(32)
    private val third = "c".repeat(32)

    @Test fun theFirstAnswerAfterAConnectOnlyRecords() {
        // The phone was in a pocket while these were working, so it cannot know what ended.
        assertEquals(emptySet<String>(), finishedSince(null, setOf(first), null))
        assertEquals(emptySet<String>(), finishedSince(null, emptySet(), null))
    }

    @Test fun aThreadThatStoppedWorkingIsNews() {
        assertEquals(setOf(first), finishedSince(setOf(first), emptySet(), null))
    }

    @Test fun aThreadOnTheScreenIsNotShoutedAbout() {
        assertEquals(emptySet<String>(), finishedSince(setOf(first), emptySet(), first))
        // The other two still are, because they are not what the person is looking at.
        assertEquals(
            setOf(second, third),
            finishedSince(setOf(first, second, third), emptySet(), first),
        )
    }

    @Test fun severalThreadsEndingAtOnceAreAllNews() {
        assertEquals(
            setOf(first, second, third),
            finishedSince(setOf(first, second, third), emptySet(), null),
        )
    }

    @Test fun aThreadThePhoneNeverSawWorkingIsNotCalledFinished() {
        // Third only appeared in the second answer, so it started after the connect and is still going.
        assertEquals(setOf(first), finishedSince(setOf(first, second), setOf(second, third), null))
    }

    @Test fun aDesktopThatDoesNotSayWhoIsBusySaysNothing() {
        // An older desktop leaves the busy threads out, so this answer cannot be called news.
        assertEquals(emptySet<String>(), finishedSince(setOf(first), null, null))
        assertEquals(emptySet<String>(), finishedSince(setOf(first, second), null, second))
    }

    @Test fun theFirstQueueListOnlyRecordsWhatStoppedBefore() {
        // A phone that has just started cannot tell an old refusal from a fresh one, so it says nothing and
        // keeps the old refusal in mind instead of shouting it again.
        val news = unsentNews(listOf(first), emptySet(), true)
        assertEquals(emptyList<String>(), news.says)
        assertFalse(news.clears)
        assertEquals(setOf(first), news.remembers)
        // An empty start takes a notice down that may well still be true.
        val clean = unsentNews(emptyList(), setOf(first), true)
        assertEquals(emptyList<String>(), clean.says)
        assertFalse(clean.clears)
    }

    @Test fun anOldRefusalIsNotSaidTwiceButAFreshOneIs() {
        val kept = unsentNews(listOf(first), emptySet(), true).remembers
        assertEquals(emptyList<String>(), unsentNews(listOf(first), kept, false).says)
        assertEquals(listOf(second), unsentNews(listOf(first, second), kept, false).says)
    }

    @Test fun aQueueThatEmptiesTakesTheNoticeAway() {
        val news = unsentNews(emptyList(), setOf(first), false)
        assertTrue(news.clears)
        assertEquals(emptySet<String>(), news.remembers)
    }

    @Test fun aSilentAnswerKeepsWhatThePhoneLastKnew() {
        val beat = DeskBeat()
        assertEquals(emptySet<String>(), beat.read(events(setOf(first)), null)) // the first one records
        assertEquals(emptySet<String>(), beat.read(events(null), null))
        // The desktop did not know, so the thread is still held as busy, and its ending is the news.
        assertEquals(setOf(first), beat.read(events(emptySet()), null))
    }

    // Ryoni answered between two questions, so the thread was never seen at work.
    @Test fun aShortAnswerToThisPhoneIsStillNews() {
        val beat = DeskBeat()
        beat.sent(emptySet())
        assertEquals(emptySet<String>(), beat.read(events(emptySet()), null))
        beat.sent(setOf(first))
        assertEquals(setOf(first), beat.read(events(emptySet()), null))
        assertEquals(emptySet<String>(), beat.read(events(emptySet()), null))
        // Still at work, or in front of the person: no news yet, or none at all.
        beat.sent(setOf(first))
        assertEquals(emptySet<String>(), beat.read(events(setOf(first)), null))
        beat.sent(setOf(second))
        assertEquals(setOf(first), beat.read(events(emptySet()), second))
    }

    private fun events(working: Set<String>?) = Events("marker", false, "", null, emptyList(), emptySet(), working)

    @Test fun forgettingOneComputerKeepsTheWordAboutAnother() {
        fun job(peer: String, thread: String) =
            OutboxJob(id = peer + thread, peer = peer, kind = JobKind.Message, created = 0L, thread = thread)
        val stopped = listOf(job("desk", first), job("lap", second), job("lap", third))
        assertEquals(listOf("lap$second", "lap$third"), unsentLeft(stopped, "desk", null).map { it.id })
        assertEquals(listOf("lap$third"), unsentLeft(stopped, "desk", second).map { it.id })
        assertEquals(emptyList<OutboxJob>(), unsentLeft(stopped.take(1), "desk", null))
    }
}

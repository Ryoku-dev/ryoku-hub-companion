package dev.ryoku.hub.ryotunes.library

import android.content.SharedPreferences
import dev.ryoku.hub.ryotunes.youtube.SongUnavailable
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.useTranslations
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

private class Prefs : SharedPreferences {
    val kept = mutableMapOf<String,Any?>()
    override fun getAll() = kept.toMutableMap()
    override fun getString(key: String, fallback: String?) = kept[key] as String? ?: fallback
    override fun getLong(key: String, fallback: Long) = kept[key] as Long? ?: fallback
    override fun contains(key: String) = key in kept
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, fallback: MutableSet<String>?) = kept[key] as MutableSet<String>? ?: fallback
    override fun getInt(key: String, fallback: Int) = fallback
    override fun getFloat(key: String, fallback: Float) = fallback
    override fun getBoolean(key: String, fallback: Boolean) = fallback
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply { kept[key] = value }
        override fun putLong(key: String, value: Long) = apply { kept[key] = value }
        override fun remove(key: String) = apply { kept.remove(key) }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { kept[key] = values?.toMutableSet() }
        override fun putInt(key: String, value: Int) = this
        override fun putFloat(key: String, value: Float) = this
        override fun putBoolean(key: String, value: Boolean) = this
        override fun clear() = apply { kept.clear() }
        override fun commit() = true
        override fun apply() {}
    }
}

class SongQueueTest {
    private fun song(video: String) =
        RyoTrack("youtube:$video", "https://music.youtube.com/watch?v=$video", video, videoId = video)
    private val first = song("ABCDEFGHIJK")
    private val second = song("LMNOPQRSTUV")

    @Test fun aSongThatFailedStaysListedWithWhyAndTheNextOneGoes() {
        val prefs = Prefs()
        val queue = SongQueue(prefs)
        queue.enqueue(listOf(first, second))
        queue.fail(first.id, "No room")
        assertEquals(listOf(first.id, second.id), queue.tracks.map { it.id })
        assertEquals(second.id, queue.first?.id)
        assertEquals(1, queue.count)
        val later = SongQueue(prefs)
        assertEquals(mapOf(first.id to "No room"), later.failed)
        assertEquals(second.id, later.first?.id)
    }

    @Test fun tryingAgainPutsItBackInTurnAndKeepsItsPlace() {
        val prefs = Prefs()
        val queue = SongQueue(prefs)
        queue.enqueue(listOf(first, second))
        queue.fail(first.id, "No room")
        queue.enqueue(listOf(first))
        assertTrue(queue.failed.isEmpty())
        assertEquals(listOf(first.id, second.id), queue.tracks.map { it.id })
        assertEquals(listOf(first.id, second.id), SongQueue(prefs).tracks.map { it.id })
        assertEquals(first.id, queue.first?.id)
        queue.fail(second.id, "No room")
        queue.remove(second.id)
        assertEquals(listOf(first.id), SongQueue(prefs).tracks.map { it.id })
        assertTrue(SongQueue(prefs).failed.isEmpty())
    }

    @Test fun tryingAnEarlierSongAgainDoesNotDisturbTheOneBeingSaved() {
        val queue = SongQueue(Prefs())
        queue.enqueue(listOf(first, second))
        queue.fail(first.id, "No room")
        val saving = queue.take()!!
        queue.enqueue(listOf(first))
        queue.done(saving)
        assertEquals(listOf(first.id), queue.tracks.map { it.id })
        queue.enqueue(listOf(second))
        queue.fail(first.id, "No room")
        assertEquals(second.id, queue.take()?.id)
        queue.enqueue(listOf(first))
        assertFalse(queue.remove(first.id))
        assertTrue(queue.remove(second.id))
    }

    @Test fun aKeptReasonIsShownInTheLanguageOfTheDay() {
        val prefs = Prefs()
        val queue = SongQueue(prefs)
        queue.enqueue(listOf(first))
        queue.fail(first.id, downloadFault(IOException()))
        useTranslations(mapOf("Couldn’t save. Check your connection or storage." to "Nicht gespeichert."))
        try { assertEquals(mapOf(first.id to "Nicht gespeichert."), SongQueue(prefs).failed) }
        finally { useTranslations(emptyMap()) }
    }

    @Test fun anOriginalThatFailedIsToldOnceEvenAfterAStart() {
        val prefs = Prefs()
        assertFalse(prefs.newFailure(emptySet()))
        assertTrue(prefs.newFailure(setOf("audius:a")))
        assertFalse(prefs.newFailure(setOf("audius:a")))
        assertTrue(prefs.newFailure(setOf("audius:a", "audius:b")))
        assertFalse(prefs.newFailure(setOf("audius:b")))
        // Tried again it leaves the failed ones, and failing once more is news.
        assertFalse(prefs.newFailure(emptySet()))
        assertTrue(prefs.newFailure(setOf("audius:b")))
    }

    @Test fun anOriginalTriedAgainKeepsItsPlace() {
        // Kept before places were: the first request number stands in.
        val older = JSONObject().put("request",13)
        val newer = JSONObject().put("request",14).put("order",14)
        val again = JSONObject().put("request",15).put("order",originalPlace(older))
        assertEquals(listOf(again,newer), listOf(newer,again).sortedBy(::originalPlace))
    }

    @Test fun theMessageGivesTheReasonTheRowGives() {
        assertEquals("Africa: This song can’t be saved on this phone.",
            downloadNotice("Africa", downloadFault(SongUnavailable(true))))
        assertEquals("Africa: Couldn’t save. Check your connection or storage.",
            downloadNotice("Africa", downloadFault(IOException())))
    }

    @Test fun theReasonNamesASongThatCannotBeSavedAtAll() {
        assertEquals("This song can’t be saved on this phone.", downloadFault(SongUnavailable(true)))
        assertEquals("Couldn’t save. Check your connection or storage.", downloadFault(IOException()))
    }
}

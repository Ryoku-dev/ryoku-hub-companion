package dev.ryoku.hub.ryotunes.playback

import dev.ryoku.hub.ui.RyoRepeat
import dev.ryoku.hub.ui.RyoTrack
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PlayQueueTest {
    private val one = RyoTrack("1", "content://media/audio/1", "One", "Artist", "Album", "A1",
        "content://media/audio/albumart/1", 48_273, 1001, 3, "Jazz", "Music", 1999)
    private val two = one.copy(id = "2", uri = "content://media/audio/2", title = "Two")
    private val three = one.copy(id = "3", uri = "content://media/audio/3", title = "Three")
    private val radio = RyoTrack("station", "https://stream.example/live.m3u8", "FM", radio = true)

    private fun song(id: Int): RyoTrack {
        val key = id.toString().padStart(11, '0')
        return RyoTrack("youtube:$key", "https://music.youtube.com/watch?v=$key", key)
    }

    @Test fun onlyASinglePublicStreamCanSeedRadio() {
        val seed = song(1)
        val queue = PlayQueue(listOf(seed))
        assertEquals(seed.title, queue.radioSeed(RyoRepeat.Off))
        for (excluded in listOf(one, radio, seed.copy(radio = true),
            seed.copy(uri = "content://media/external/audio/media/9"),
            seed.copy(uri = "ryoku-preview:desktop"), seed.copy(id = "audius:1"),
            seed.copy(uri = song(2).uri), seed.copy(id = "youtube:private-path"))) {
            assertNull(PlayQueue(listOf(excluded)).radioSeed(RyoRepeat.Off))
        }
        assertNull(PlayQueue(listOf(seed, one)).radioSeed(RyoRepeat.Off))
        assertNull(queue.shuffled().radioSeed(RyoRepeat.Off))
        assertNull(queue.radioSeed(RyoRepeat.One))
        assertNull(queue.radioSeed(RyoRepeat.All))
    }

    @Test fun lateRadioUsesTheCurrentQueueAndRejectsChangedSeeds() {
        val seed = song(1)
        val queue = PlayQueue(listOf(seed, song(2)))
        val mix = listOf(one, radio, song(3).copy(uri = "content://media/1"), song(3), song(3)) + (1..30).map(::song)
        val updated = queue.withRadio(seed.title, mix)
        assertEquals((1..22).map(::song), updated.visible)
        assertEquals(20, updated.radioCount)
        assertSame(queue, queue.withRadio(song(2).title, mix))
        assertSame(queue, queue.withRadio(seed.title, emptyList()))
        assertSame(updated, updated.withRadio(seed.title, mix))
        val shuffled = queue.shuffled(0)
        assertSame(shuffled, shuffled.withRadio(seed.title, mix))
    }

    @Test fun promotionsAndManualEditsPreserveOrderAndOnlySaveChosenTracks() {
        val seed = song(1)
        val queue = PlayQueue(listOf(seed)).withRadio(seed.title, listOf(song(2), song(3), song(4)))
        val manual = queue.add(queue.radioStart, listOf(one))
        assertEquals(2, manual.radioStart)
        assertSame(manual, manual.move(1, 2))
        val last = manual.move(4, manual.radioStart, promote = true)
        assertEquals(listOf(seed, one, song(4), song(2), song(3)), last.visible)
        assertEquals(3, last.radioStart)
        val first = last.move(3, last.radioStart, promote = true)
        assertEquals(last.visible, first.visible)
        assertEquals(4, first.radioStart)
        assertEquals(first.visible.take(4), PlayQueue.decode(first.encode()).visible)
        assertEquals(0, first.remove(4).radioCount)
        assertEquals(1, first.remove(1).radioCount)
        assertEquals(0, first.shuffled(0).radioCount)
        assertEquals(0, first.move(4, 1).radioCount)
        assertEquals(1, manual.advance(3).advance(0).radioCount)
        assertSame(manual, manual.advance(manual.visible.size))
        assertEquals(listOf(4, 2), manual.radioMatches(listOf(song(2), song(4), one)))
    }

    @Test fun explicitlyQueuedCopyReplacesTheSuggestionWithoutChangingOtherRows() {
        val seed = song(1)
        val queue = PlayQueue(listOf(seed)).withRadio(seed.title, (2..4).map(::song))
        val copy = song(3).copy(uri = "content://media/external/audio/media/3")
        val trimmed = queue.radioMatches(listOf(copy)).fold(queue) { list, index -> list.remove(index) }
        val chosen = trimmed.add(trimmed.radioStart, listOf(copy))
        assertEquals(listOf(seed, copy, song(2), song(4)), chosen.visible)
        assertEquals(2, chosen.radioCount)
        assertEquals(listOf(seed, copy), PlayQueue.decode(chosen.encode()).visible)
    }

    @Test fun savedQueuePreservesMetadataDuplicatesAndPlaybackOrder() {
        val queue = PlayQueue(listOf(one, two.copy(trackNumber = 7), one, radio), listOf(2, 0, 3, 1))
        val restored = PlayQueue.decode(queue.encode())
        assertEquals(queue.tracks, restored.tracks)
        assertEquals(queue.visible, restored.visible)
        assertEquals(queue.order, restored.order)
        assertEquals(0, restored.index(2))
        assertEquals(2, restored.source(0))
    }

    @Test fun playNextAndEditsRespectTheOrderShownInShuffle() {
        val initial = PlayQueue(listOf(one, two, three), listOf(2, 0, 1))
        val queued = initial.add(1, listOf(radio, one))
        assertEquals(listOf(three, radio, one, one, two), queued.visible)
        val moved = queued.move(2, 0)
        assertEquals(listOf(one, three, radio, one, two), moved.visible)
        assertEquals(4, moved.source(0))
        val removed = moved.remove(3)
        assertEquals(listOf(one, three, radio, two), removed.visible)
        assertEquals(listOf(two, three, radio, one), removed.tracks)
        removed.tracks.indices.forEach { assertEquals(it, removed.index(removed.source(it))) }
    }

    @Test fun normalEditsAndShuffleRetainTheSelectedSong() {
        val queue = PlayQueue(listOf(one, two)).add(1, listOf(three)).move(0, 2)
        assertEquals(listOf(three, two, one), queue.tracks)
        val shuffled = queue.shuffled(1)
        assertEquals(two, shuffled.visible.first())
        assertEquals(queue.tracks.toSet(), shuffled.visible.toSet())
        assertEquals(listOf(three, one), queue.remove(1).tracks)
    }

    @Test fun untrustedSchemesAndBrokenShuffleOrdersAreRejected() {
        assertTrue(radio.playable())
        assertTrue(radio.copy(id = "audius:1", radio = false).playable())
        assertFalse(one.copy(uri = "https://stream.example").playable())
        for (bad in listOf("file:///data/music", "http://stream.example", "https://me@stream.example", "content://private/track")) {
            assertFalse(radio.copy(uri = bad).playable())
        }
        val saved = JSONObject(PlayQueue(listOf(one, two), listOf(1, 0)).encode())
        saved.getJSONArray("order").put(0, 0)
        assertThrows(IllegalArgumentException::class.java) { PlayQueue.decode(saved.toString()) }
    }

    @Test fun waveformCapturesBothSignsWithoutConsumingTheAudioBuffer() {
        val audio = ByteBuffer.allocate(146).order(ByteOrder.nativeOrder())
        audio.putShort(2, Short.MIN_VALUE)
        audio.putShort(144, Short.MAX_VALUE)
        audio.position(2)
        val bars = peaks(audio)
        assertEquals(2, audio.position())
        assertEquals(36, bars.size)
        assertEquals(1f, bars.first(), 0f)
        assertEquals(1f, bars.last(), 0.001f)
        assertTrue(bars.slice(1..34).all { it == 0f })
    }
}

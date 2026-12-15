package dev.ryoku.hub.ryotunes.playback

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

    @Test fun savedQueuePreservesMetadataDuplicatesAndPlaybackOrder() {
        val queue = PlayQueue(listOf(one, two, one, radio), listOf(2, 0, 3, 1))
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

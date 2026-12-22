package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ui.RyoTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlbumArtTest {
    private val track = RyoTrack("audio:1", "content://media/1", "Red", art = "content://album/7")

    @Test fun sameAlbumDifferentFiles() {
        val other = track.copy(id = "audio:2", uri = "content://media/2", title = "Blue")
        assertNotEquals(coverKey(track, 320), coverKey(other, 320))
        assertNotEquals(coverKey(track, 320), coverKey(track.copy(uri = other.uri), 320))
        assertNotEquals(coverKey(track, 320), coverKey(track, 1024))
        assertNotEquals(coverKey(track, 320), coverKey(track.copy(artRevision = 1), 320))
        assertEquals(coverKey(track, 320), coverKey(track.copy(art = "content://album/8"), 320))
    }

    @Test fun savedAudioUsesItsOwnArtworkInsteadOfTheRemoteCover() {
        val remote = track.copy(id = "audius:1", uri = "https://example.com/audio", art = "https://example.com/red.jpg")
        val downloaded = remote.copy(uri = track.uri)
        val otherArt = "https://example.com/blue.jpg"
        assertNotEquals(coverKey(remote, 320), coverKey(remote.copy(art = otherArt), 320))
        assertEquals(coverKey(downloaded, 320), coverKey(downloaded.copy(art = otherArt), 320))
        assertNotEquals(coverKey(remote, 320), coverKey(downloaded, 320))
    }
}

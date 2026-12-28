package dev.ryoku.hub.ryotunes.playback

import androidx.media3.common.PlaybackException
import dev.ryoku.hub.ryotunes.youtube.SongUnavailable
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayFaultTest {
    @Test fun aSongThatWantsAConfirmationIsSaidToBeUnplayableHere() {
        assertEquals("This song can’t be played here.",
            playFault(SongUnavailable(requiresConfirmation = true), PlaybackException.ERROR_CODE_IO_UNSPECIFIED, true))
    }

    @Test fun otherStopsKeepTheirOwnWords() {
        assertEquals("This track is unavailable here.", playFault(SongUnavailable(), 0, true))
        assertEquals("Can’t reach the stream. Check your connection and retry.",
            playFault(null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, true))
    }
}

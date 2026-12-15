package dev.ryoku.hub.ui

import kotlin.test.*

class ShareReviewTest {
    private val desktop = Desktop("Home",Design.Material,true,"",true,false,false,
        0,false,-1,"","",false,emptyList(),false,false,"LAN",null,null,"")
    private val review = HubState(share = "1 shared file",selected = Computer("id","Home"),desktop = desktop)

    @Test fun sendWaitsForReviewAndHonorsFileAccess() {
        val preview = review.copy(outgoing = listOf(Outgoing("song.flac",1234)))
        assertFalse(review.shareReady)
        assertTrue(preview.shareReady)
        assertFalse(preview.copy(selected = null).shareReady)
        assertFalse(preview.copy(share = null).shareReady)
        assertFalse(preview.copy(progress = -1f).shareReady)
        assertFalse(preview.copy(desktop = null).shareReady)
        assertFalse(preview.copy(desktop = desktop.copy(files = false)).shareReady)
        assertFalse(preview.copy(outgoing = preview.outgoing + Outgoing("archive",999,issue = "Unavailable")).shareReady)
    }

    @Test fun musicPreviewKeepsTheDestinationAndFileChecks() {
        val track = RyoTrack("1","content://songs/1","Track one","Artist")
        val share = review.copy(page = Page.RyoTunes,outgoing = listOf(Outgoing("1.mp3",1234,song = track)))
        assertTrue(share.shareReady)
        assertFalse(share.copy(desktop = desktop.copy(files = false)).shareReady)
        assertFalse(share.copy(selected = null).shareReady)
    }

    @Test fun textStillRequiresClipboardAccess() {
        val text = review.copy(shareText = true)
        assertFalse(text.shareReady)
        assertTrue(text.copy(desktop = desktop.copy(files = false,clipboard = true)).shareReady)
    }
}

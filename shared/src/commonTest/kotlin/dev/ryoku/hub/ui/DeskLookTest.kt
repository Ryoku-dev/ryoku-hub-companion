package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeskLookTest {
    private val kept = DeskLook(Design.Fluent, "#3366ff", false)
    private val answering = Desktop("desktop", Design.Lithic, true, "#ff8800", false, false, false, 0, false, 0, "", "",
        false, emptyList(), false, false, "", null, null, "")
    private val quiet = HubState(page = Page.Home, design = Design.Adwaita, dark = true, kept = kept)

    private fun HubState.worn() = Triple(look, synced?.accent, night)

    @Test fun followingWearsTheDesktopThenWhatItLastWore() {
        assertEquals(Triple(Design.Lithic, "#ff8800", true), quiet.copy(desktop = answering).worn())
        assertEquals(Triple(Design.Fluent, "#3366ff", false), quiet.worn())
        // Never heard from: the phone's own.
        assertEquals(Triple(Design.Adwaita, null, true), quiet.copy(kept = null).worn())
    }

    @Test fun notFollowingKeepsThePhonesOwnLook() {
        assertEquals(Triple(Design.Adwaita, null, true), quiet.copy(follow = false).worn())
        assertEquals(Triple(Design.Adwaita, null, true), quiet.copy(follow = false, desktop = answering).worn())
    }

    @Test fun aLookIsReadBackAsItWasSaved() {
        assertEquals(kept, deskLook(kept.saved()))
        for (junk in listOf(null, "", "Fluent", "Nothing|#fff|true")) assertNull(deskLook(junk))
    }
}

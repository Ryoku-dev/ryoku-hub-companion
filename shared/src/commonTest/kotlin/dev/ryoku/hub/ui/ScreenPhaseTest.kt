package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenPhaseTest {
    @Test fun offersRequireAccessForTheirDirection() {
        for (phase in ScreenPhase.entries) {
            val wire = phase.name.lowercase()
            assertEquals(phase, ScreenPhase.from(wire, screen = !phase.phone, mirror = phase.phone))
            assertEquals(ScreenPhase.Idle, ScreenPhase.from(wire, screen = phase.phone, mirror = !phase.phone))
        }
        assertEquals(ScreenPhase.Idle, ScreenPhase.from("unsupported",true,true))
    }
}

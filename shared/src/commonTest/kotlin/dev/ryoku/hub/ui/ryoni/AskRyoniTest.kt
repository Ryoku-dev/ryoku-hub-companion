package dev.ryoku.hub.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class AskRyoniTest {
    // The computer named when the sheet opens keeps the task, even if the page moves to another one.
    @Test fun theNewTaskSheetKeepsTheComputerItWasOpenedFor() {
        assertEquals("laptop-id",askRyoni("laptop-id").peer)
    }
}

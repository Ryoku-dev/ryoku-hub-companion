package dev.ryoku.hub.ui

import kotlin.test.*

class ForYouTest {
    private fun task(state:String) = WorkItem(state,"","Scout",state)

    // An asking task reaches the phone as a request too, so only work in review adds to the requests.
    @Test fun anAskingTaskIsCountedByItsRequestAlone() {
        val tasks=listOf("ask","review","held","working","planned","done").map(::task)
        assertEquals(1,tasks.forYou())
    }
}

package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.WorkTab
import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationMemoryTest {
    @Test fun goingIntoANewThreadKeepsTheListFilter() {
        for (chosen in listOf("","harbor")) {
            val memory = ConversationMemory()
            memory.project.value = chosen
            memory.tab.value = WorkTab.Tasks
            memory.madeThread()
            assertEquals(chosen,memory.project.value)
            assertEquals(WorkTab.Threads,memory.tab.value)
        }
    }
}

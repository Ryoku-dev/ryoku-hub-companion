package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.Access
import dev.ryoku.hub.ui.NewChoice
import dev.ryoku.hub.ui.Project
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewTaskHostTest {
    private val projects = listOf(Project("local", "No project", true), Project("c".repeat(32), "atlas", false))

    private fun order() = newThreadOrder("a".repeat(32), NewChoice("c".repeat(32), "d".repeat(32), "gpt", "high", Access.Ask),
        projects, "  Fix the build\nIt fails on CI  ", emptyList())

    @Test fun startLeavesOneOrderWithEveryChoice() {
        val job = order()
        assertEquals(JobKind.NewThread, job.kind)
        assertEquals("atlas", job.projectName)
        assertEquals("Fix the build", job.threadTitle)
        assertEquals("Fix the build\nIt fails on CI", job.text)
        assertEquals(listOf("d".repeat(32), "gpt", "high", "ask"), listOf(job.model, job.modelName, job.effort, job.permission))
        assertNull(jobError(job))
    }

    @Test fun theDefaultsSendNoChoiceAtAll() {
        val job = newThreadOrder("a".repeat(32), NewChoice("local"), projects, "Hello", emptyList())
        val body = newThreadBody(job.model, job.effort, job.permission, "e".repeat(32), 2)
        assertEquals(setOf("request"), body.keys().asSequence().toSet())
    }

    @Test fun aRememberedChoiceReadsBackAndAnUnknownAccessIsTheDefault() {
        val choice = NewChoice("local", "d".repeat(32), "gpt", "low", Access.Full)
        assertEquals(choice, JSONObject(choice.json().toString()).newChoice())
        assertEquals(Access.Default, JSONObject("""{"access":"root"}""").newChoice().access)
    }

    @Test fun thePageWaitsOnlyWhileTheComputerIsAnswering() {
        val job = order().copy(id = "1".repeat(32), state = JobState.Sending)
        val thread = "2".repeat(32)
        assertNull(startedAt(job.id, emptyMap(), listOf(job), DeskLink.Live))
        assertNull(startedAt(job.id, emptyMap(), listOf(job.copy(state = JobState.Waiting)), DeskLink.Live))
        assertEquals(thread, startedAt(job.id, mapOf(job.id to thread), emptyList(), DeskLink.Live))
        // Away, refused, put back after a try, or gone: back to the list.
        assertEquals("", startedAt(job.id, emptyMap(), listOf(job), DeskLink.Away))
        assertEquals("", startedAt(job.id, emptyMap(), listOf(job.copy(state = JobState.Failed)), DeskLink.Live))
        assertEquals("", startedAt(job.id, emptyMap(), listOf(job.copy(state = JobState.Unsure)), DeskLink.Live))
        assertEquals("", startedAt(job.id, emptyMap(), listOf(job.copy(state = JobState.Waiting, tries = 1)), DeskLink.Live))
        assertEquals("", startedAt(job.id, emptyMap(), emptyList(), DeskLink.Live))
    }

    // One box per computer: words written under one project must not come back under another, where
    // Start would run them.
    @Test fun aDraftComesBackUnderTheProjectItWasWrittenIn() {
        val last = NewChoice("c".repeat(32))
        assertEquals(last, openedChoice(last, "local", drafted = true))
        assertEquals("local", openedChoice(last, "local", drafted = false).project)
        assertEquals(last, openedChoice(last, "", drafted = false))
    }

    // Start stays on the screen for a frame after it was taken, so a second tap must find that out.
    @Test fun aPageThatStartedTakesNoSecondStart() {
        val memory = ConversationMemory()
        memory.task.value = NewChoice()
        assertTrue(memory.mayStart())
        memory.starting.value = order()
        assertFalse(memory.mayStart())
        memory.starting.value = null
        memory.task.value = null
        assertFalse(memory.mayStart())
    }
}

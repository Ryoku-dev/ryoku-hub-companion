package dev.ryoku.hub.ryoni

import dev.ryoku.hub.ui.Computer
import dev.ryoku.hub.ui.Project
import dev.ryoku.hub.ui.Review
import dev.ryoku.hub.ui.ThreadItem
import dev.ryoku.hub.ui.WorkIndex
import dev.ryoku.hub.ui.WorkItem
import dev.ryoku.hub.ui.key
import dev.ryoku.hub.ui.ownKey
import dev.ryoku.hub.ui.projectKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AllComputersTest {
    private val desk = Computer("a".repeat(32), "desktop")
    private val lap = Computer("b".repeat(32), "laptop")
    private val old = Computer("c".repeat(32), "attic")

    private val project = "d".repeat(32)
    private fun thread(id: String, at: Long) =
        ThreadItem(id.repeat(32), "Thread $id", project, "", "fake-large", "", "", at)

    // Two computers that give the same ids and the same project names, as two copies of one Ryoni would.
    private fun page(vararg threads: ThreadItem, link: DeskLink = DeskLink.Live, extra: String = "") = DeskState(
        WorkIndex(listOf(Project("local", "No project", true), Project(project, "notes", false)) +
            listOfNotNull(Project("e".repeat(32), extra, false).takeIf { extra.isNotEmpty() }),
            threads.toList(), listOf(WorkItem("Count", "", "Controller", "work", "f".repeat(32)))),
        listOf(Review("9".repeat(32), "", "Controller", "confirm", "Run it", "", emptyList(), emptyList())),
        link = link)

    private val pages = mapOf(
        desk.id to page(thread("1", 50), thread("2", 10), extra = "atlas"),
        lap.id to page(thread("1", 30), thread("3", 40)))

    @Test fun equalIdsAndEqualProjectNamesStayApart() {
        val all = merged(listOf(desk, lap), pages)
        val index = all.index!!
        assertEquals(listOf("No project · desktop", "notes · desktop", "atlas", "No project · laptop", "notes · laptop"),
            index.projects.map { it.name })
        assertEquals(index.projects.size, index.projects.map { it.key }.toSet().size)
        assertEquals(index.threads.size, index.threads.map { it.key }.toSet().size)
        for (row in index.threads) assertEquals("notes · " + if (row.peer == desk.id) "desktop" else "laptop",
            index.projects.single { it.key == row.projectKey }.name)
        assertEquals(listOf("desktop · Controller", "laptop · Controller"), index.tasks.map { it.bot })
        assertEquals(listOf(desk.id, lap.id), index.tasks.map { it.peer })
        assertEquals(listOf("desktop · Controller", "laptop · Controller"), all.reviews.map { it.origin })
        assertEquals(listOf(desk.id, lap.id), all.reviews.map { it.peer })
    }

    // Newest first between the computers, and each one's own order as it gave it.
    @Test fun threadsAreOrderedAcrossComputersWithoutResortingOne() {
        assertEquals(listOf(desk.id to "1", lap.id to "1", lap.id to "3", desk.id to "2"),
            merged(listOf(desk, lap), pages).index!!.threads.map { it.peer to it.id.take(1) })
    }

    @Test fun oneComputerKeepsItsOwnWordsAndOrder() {
        val alone = merged(listOf(lap), pages)
        assertEquals(listOf("No project", "notes"), alone.index!!.projects.map { it.name })
        assertEquals(listOf("1", "3"), alone.index!!.threads.map { it.id.take(1) })
        assertEquals("Controller", alone.index!!.tasks.single().bot)
        assertEquals("Controller", alone.reviews.single().origin)
        assertNull(merged(listOf(old), pages).index)
    }

    // A row is parsed once and may stay while its computer is away, so the age is read off the clock here.
    @Test fun agesGoOnWhileAComputerIsAway() {
        val tenAgo = System.currentTimeMillis() - 10 * 60_000
        val stale = page(thread("1", tenAgo).copy(age = "1m"), link = DeskLink.Away)
        assertEquals("10m", merged(listOf(lap), mapOf(lap.id to stale)).index!!.threads.single().age)
    }

    @Test fun theListShowsTheChosenComputerOrAll() {
        val all = listOf(desk, lap)
        assertEquals(all, shownComputers(all, ""))
        assertEquals(listOf(lap), shownComputers(all, lap.id))
        // The chosen computer was removed from the phone.
        assertEquals(all, shownComputers(all, old.id))
    }

    @Test fun onesOwnPagesGoToTheChosenOrTheFirstThatAnswers() {
        val away = pages + (desk.id to page(link = DeskLink.Away))
        assertEquals(lap, hereComputer(listOf(desk, lap), away))
        assertEquals(desk, hereComputer(listOf(desk), away))
        assertEquals(desk, hereComputer(listOf(desk, lap), emptyMap()))
    }

    @Test fun aNewThreadGoesToTheProjectsComputerThenTheShownOneThenTheLast() {
        val all = listOf(desk, lap)
        assertEquals(lap.id, newThreadComputer(all, lap.id, desk.id, desk.id, desk.id))
        assertEquals(lap.id, newThreadComputer(all, "", lap.id, desk.id, desk.id))
        assertEquals(lap.id, newThreadComputer(all, "", "", lap.id, desk.id))
        assertEquals(desk.id, newThreadComputer(all, "", "", old.id, desk.id))
    }

    @Test fun theQuietLineForOneTwoAndThreeComputers() {
        val away = DeskState(link = DeskLink.Away)
        val locked = DeskState(link = DeskLink.Locked)
        val live = DeskState(link = DeskLink.Live)
        assertEquals("", quietLine(listOf(desk), mapOf(desk.id to live)))
        assertEquals("", quietLine(listOf(desk, lap), mapOf(desk.id to live)))
        assertEquals("desktop is away.", quietLine(listOf(desk), mapOf(desk.id to away)))
        assertEquals("laptop is locked.", quietLine(listOf(desk, lap), mapOf(desk.id to live, lap.id to locked)))
        assertEquals("2 of 2 computers are away.", quietLine(listOf(desk, lap), mapOf(desk.id to away, lap.id to locked)))
        assertEquals("2 of 3 computers are away.",
            quietLine(listOf(desk, lap, old), mapOf(desk.id to live, lap.id to away, old.id to away)))
    }

    @Test fun onlyTheComputerBeingLookedAtKeepsTheQuickRhythm() {
        assertEquals(listOf(6000L, 30000L), listOf(listDelay(true, true, 9), listDelay(false, true, 9)))
        for (front in listOf(true, false)) {
            assertEquals(listOf(15000L, 15000L, 30000L), (1..3).map { listDelay(front, false, it) })
        }
    }

    // One computer holds drafts, picked files and scroll places under its own name, even for equal ids.
    @Test fun draftAndMediaKeysNameTheComputer() {
        val thread = "1".repeat(32)
        assertEquals(desk.id + "/" + thread, ownKey(desk.id, thread))
        assertEquals(desk.id + "/", ownKey(desk.id, newTask))
        assertEquals(2, setOf(ownKey(desk.id, thread), ownKey(lap.id, thread)).size)
        assertEquals(thread, ownKey("", thread))
    }

    // An earlier computer that answers again must not take the page, and what is typed on it, away.
    @Test fun onesOwnPagesStayOnTheirComputerWhileItAnswers() {
        val live = DeskState(link = DeskLink.Live)
        val away = DeskState(link = DeskLink.Away)
        assertEquals(lap, hereComputer(listOf(desk, lap), mapOf(desk.id to live, lap.id to live), lap.id))
        assertEquals(desk, hereComputer(listOf(desk, lap), mapOf(desk.id to live, lap.id to away), lap.id))
        // With all of them quiet the page already read stays.
        assertEquals(lap, hereComputer(listOf(desk, lap), mapOf(desk.id to away, lap.id to away), lap.id))
    }

    // "+" must not open a page for a computer that shut this phone out while another one would take it.
    @Test fun aNewThreadAndOnesOwnPagesPassOverAComputerThatShutThePhoneOut() {
        val pages = mapOf(desk.id to DeskState(link = DeskLink.Away), lap.id to DeskState(link = DeskLink.Denied))
        val all = listOf(desk, lap)
        val here = hereComputer(all, pages).id
        assertEquals(desk.id, newThreadComputer(taking(all, pages), "", "", lap.id, here))
        assertEquals(desk, hereComputer(listOf(lap, desk), pages))
        val removed = mapOf(desk.id to DeskState(link = DeskLink.Unpaired), lap.id to DeskState(link = DeskLink.Away))
        assertEquals(lap, hereComputer(all, removed))
        // The only computer is still the one asked, so it can say why.
        assertEquals(lap, hereComputer(listOf(lap), pages))
    }

    // Its rows are gone, so a filter on its project would leave an empty list under "All projects".
    @Test fun aProjectOfAComputerThatShutThePhoneOutStopsFiltering() {
        val gone = ownKey(lap.id, project)
        val denied = pages + (lap.id to DeskState(link = DeskLink.Denied))
        assertEquals(true, projectGone(gone, listOf(desk, lap), denied))
        assertEquals(false, projectGone(gone, listOf(desk, lap), pages))
        assertEquals(false, projectGone(gone, listOf(desk, lap), pages - lap.id))
        // One computer keeps its filter, as before.
        assertEquals(false, projectGone(gone, listOf(lap), denied))
    }

    // A choice left over from a removed pairing shows as "All computers", so it must not narrow the list.
    @Test fun theListTurnsToAComputerOnlyWhenItIsNotShown() {
        val all = listOf(desk, lap)
        assertEquals("", followed(all, "", lap.id))
        assertEquals(old.id, followed(all, old.id, lap.id))
        assertEquals(lap.id, followed(listOf(desk), desk.id, lap.id))
    }

    @Test fun theComputerBeingWrittenToIsTheOneOnTheScreen() {
        assertEquals("laptop", frontComputer("laptop", null, "desktop"))
        assertEquals("laptop", frontComputer("laptop", "desk", "desktop"))
        assertEquals("desk", frontComputer(null, "desk", "desktop"))
        assertEquals("desktop", frontComputer(null, null, "desktop"))
    }

    // A waiting row hides the empty list's own sentence: "Waiting for desktop" alone would be all the page
    // said about a computer that removed this phone.
    @Test fun aRemovedPhoneIsSaidWhileOrdersStillWait() {
        val one = listOf(Computer("a".repeat(32), "desktop"))
        val pages = mapOf(one[0].id to DeskState(link = DeskLink.Unpaired))
        assertEquals("", threadsLine(one, pages, emptySays = true, waiting = 0))
        assertEquals("desktop removed this phone. Pair it again.", threadsLine(one, pages, emptySays = true, waiting = 1))
    }
}

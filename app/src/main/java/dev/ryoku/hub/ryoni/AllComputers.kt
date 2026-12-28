package dev.ryoku.hub.ryoni

import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.*

// The pure half of showing several computers in one list: what is merged, which computer a page belongs
// to and what the quiet line says. The desk keeps each computer's answer apart; only this view joins them.
internal data class Merged(val index: WorkIndex? = null, val reviews: List<Review> = emptyList())

// The chosen computer alone, or all of them: no choice, or one that is no longer paired, is all.
internal fun shownComputers(all: List<Computer>, chosen: String): List<Computer> =
    all.filter { it.id == chosen }.ifEmpty { all }

// Every row carries its computer. With several, a project name two of them hold says which one it is,
// and a task and a request say theirs; with one the words are the computer's own.
internal fun merged(shown: List<Computer>, pages: Map<String, DeskState>): Merged {
    val several = shown.size > 1
    fun named(computer: Computer, word: String) =
        if (!several) word else listOf(computer.name, word).filter { it.isNotBlank() }.joinToString(" · ")
    val held = shown.mapNotNull { computer -> pages[computer.id]?.let { computer to it } }
    val lists = held.mapNotNull { (computer, page) -> page.index?.let { computer to it } }
    val twice = lists.flatMap { (_, index) -> index.projects.map { it.name }.distinct() }
        .groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    val index = if (lists.isEmpty()) null else WorkIndex(
        lists.flatMap { (computer, index) ->
            index.projects.map {
                it.copy(name = if (it.name in twice) it.name + " · " + computer.name else it.name, peer = computer.id)
            }
        },
        newestFirst(lists.map { (computer, index) -> index.threads.map { it.copy(peer = computer.id, age = now(it.updated, it.age)) } }),
        lists.flatMap { (computer, index) ->
            index.tasks.map { it.copy(peer = computer.id, bot = named(computer, it.bot), age = now(it.updated, it.age)) }
        })
    return Merged(index, held.flatMap { (computer, page) ->
        page.reviews.map { it.copy(peer = computer.id, origin = named(computer, it.origin)) }
    })
}

// A row is parsed once and its computer may then stay away, so its age is read again at every merge.
private fun now(updated: Long, parsed: String) = if (updated > 0) age(updated) else parsed

// The newest head of the lists goes next, so each computer's own order is left as it gave it.
private fun newestFirst(lists: List<List<ThreadItem>>): List<ThreadItem> {
    val at = IntArray(lists.size)
    return List(lists.sumOf { it.size }) {
        var best = -1
        for (i in lists.indices) {
            if (at[i] < lists[i].size && (best < 0 || lists[i][at[i]].updated > lists[best][at[best]].updated)) best = i
        }
        lists[best][at[best]++]
    }
}

// A computer that took the right away or removed this phone, and left no list behind.
internal fun DeskState?.shut() = this != null && index == null && (link == DeskLink.Denied || link == DeskLink.Unpaired)

// The ones that can still take work. With none left they are all named, so each can say why.
internal fun taking(all: List<Computer>, pages: Map<String, DeskState>): List<Computer> =
    all.filterNot { pages[it.id].shut() }.ifEmpty { all }

// Bots, Home and GitHub are one computer's pages: the chosen one, or the first that answers. The one
// already on the screen stays while it answers, so another coming back cannot drop what is typed there.
internal fun hereComputer(shown: List<Computer>, pages: Map<String, DeskState>, last: String = ""): Computer {
    val open = taking(shown, pages)
    val live = open.filter { pages[it.id]?.link == DeskLink.Live }
    return live.firstOrNull { it.id == last } ?: live.firstOrNull() ?: open.firstOrNull { it.id == last } ?: open.first()
}

// A project filter goes with its computer or its project. A list not read yet says nothing about it, and
// one computer keeps its filter while it is shut out, as before.
internal fun projectGone(project: String, shown: List<Computer>, pages: Map<String, DeskState>): Boolean {
    val owner = project.substringBefore('/', "")
    return project.isNotEmpty() && (shown.none { it.id == owner } || shown.size > 1 && pages[owner].shut() ||
        pages[owner]?.index?.projects?.none { ownKey(owner, it.id) == project } == true)
}

// Where the list's choice goes when something of one computer was opened or made. A choice of a removed
// pairing already shows every computer, so it stays.
internal fun followed(shown: List<Computer>, chosen: String, to: String): String =
    if (shown.any { it.id == to }) chosen else to

// A new thread goes to the computer of the project it was opened from, else the one the list shows,
// else the one used last.
internal fun newThreadComputer(all: List<Computer>, from: String, chosen: String, last: String, here: String): String =
    listOf(from, chosen, last).firstOrNull { id -> all.any { it.id == id } } ?: here

// The computer on the screen, asked for its list at the page's own rhythm: the one a new thread is being
// written for, else the open thread's, else the tab's.
internal fun frontComputer(writing: String?, open: String?, here: String): String = writing ?: open ?: here

// How long until a computer is asked for its list again. The one being looked at keeps the page's own
// rhythm; the others are asked twice a minute, and a silent one settles to that.
internal fun listDelay(front: Boolean, live: Boolean, tries: Int): Long = when {
    live -> if (front) 6000L else 30000L
    tries < 3 -> 15000L
    else -> 30000L
}

// An empty list says a lone computer's state in full, so the quiet line stands down for it there. Rows
// still waiting fill the list, and then only this line can say it.
internal fun threadsLine(shown: List<Computer>, pages: Map<String, DeskState>, emptySays: Boolean, waiting: Int): String =
    if (emptySays && waiting == 0 && shown.size == 1) "" else quietLine(shown, pages)

// Nothing while all of them answer or are being asked. One that does not is named with its state.
internal fun quietLine(shown: List<Computer>, pages: Map<String, DeskState>): String {
    val quiet = shown.filter { (pages[it.id]?.link ?: DeskLink.Connecting) !in listOf(DeskLink.Connecting, DeskLink.Live) }
    return when (quiet.size) {
        0 -> ""
        1 -> pages.getValue(quiet[0].id).show(quiet[0].name)
        else -> trf("%d of %d computers are away.", quiet.size, shown.size)
    }
}

package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf

private val Turn.activityOnly get() = !mine && text.isBlank() && tools.isNotEmpty()

internal fun List<Turn>.transcriptRows():List<Turn> {
    val rows=mutableListOf<Turn>()
    var i=0
    while (i<size) {
        val turn=this[i++]
        if (!turn.activityOnly || getOrNull(i)?.activityOnly!=true) rows.add(turn)
        else {
            val tools=turn.tools.toMutableList()
            var stopped=turn.stopped
            while (getOrNull(i)?.activityOnly==true) this[i++].let { tools.addAll(it.tools); stopped=stopped || it.stopped }
            rows.add(turn.copy(tools=tools,stopped=stopped))
        }
    }
    return rows
}

internal fun List<WorkStep>.stepRuns():List<Pair<WorkStep,Int>> {
    val rows=mutableListOf<Pair<WorkStep,Int>>()
    var i=0
    while (i<size) {
        val start=i
        val step=this[i++]
        while (getOrNull(i)==step) i++
        rows.add(step to (i-start))
    }
    return rows
}

internal val WorkStep.failed get() = state in listOf("error","failed","failure")
internal val WorkStep.active get() = state in listOf("running","in_progress","working")
internal val WorkStep.done get() = state in listOf("complete","completed","done","success")
internal val WorkStep.waiting get() = state=="waiting"
internal val WorkStep.denied get() = state=="denied"

// The engine calls a tool running from the call on, so while a request waits for the person it is not.
internal fun List<WorkStep>.held(asked:Boolean) =
    if (asked) map { if (it.active) it.copy(state="waiting") else it } else this

internal fun List<WorkStep>.activitySummary():String {
    val failures=count { it.failed }
    if (failures>0) return trf("%d failed",failures)
    if (any { it.waiting }) return tr("Waiting for you")
    lastOrNull { it.active }?.let { return if (size==1) tr("Running") else trf("Running · %s",it.name) }
    val refused=count { it.denied }
    if (refused>0) return if (size==1) tr("Refused") else trf("%d refused",refused)
    return groupingBy { it.name }.eachCount().entries.sortedByDescending { it.value }.take(2)
        .joinToString("  ·  ") { (name,n) ->
            val verb=when (name) {
                "bash" -> "command"
                "grep","find" -> "search"
                "todo" -> "plan update"
                else -> name
            }
            when {
                n==1 -> oneStep(verb)
                verb=="search" -> trf("%d searches",n)
                verb=="command" -> trf("%d commands",n)
                verb=="plan update" -> trf("%d plan updates",n)
                verb=="read" -> trf("%d reads",n)
                verb=="edit" -> trf("%d edits",n)
                verb=="write" -> trf("%d writes",n)
                verb=="wait" -> trf("%d waits",n)
                else -> "$verb ×$n"
            }
        }
}

private fun oneStep(verb: String) = when (verb) {
    "search" -> tr("search\u0004step")
    "command" -> tr("command\u0004step")
    "plan update" -> tr("plan update")
    "read" -> tr("read\u0004step")
    "edit" -> tr("edit\u0004step")
    "write" -> tr("write\u0004step")
    "wait" -> tr("wait\u0004step")
    else -> verb
}

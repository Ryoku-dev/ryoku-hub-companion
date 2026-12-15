package dev.ryoku.hub.ui

private val Turn.activityOnly get() = !mine && text.isBlank() && tools.isNotEmpty()

internal fun List<Turn>.transcriptRows():List<Turn> {
    val rows=mutableListOf<Turn>()
    var i=0
    while (i<size) {
        val turn=this[i++]
        if (!turn.activityOnly || getOrNull(i)?.activityOnly!=true) rows.add(turn)
        else {
            val tools=turn.tools.toMutableList()
            while (getOrNull(i)?.activityOnly==true) tools.addAll(this[i++].tools)
            rows.add(turn.copy(tools=tools))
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

internal fun List<WorkStep>.activitySummary():String {
    val failures=count { it.failed }
    if (failures>0) return "$failures failed"
    lastOrNull { it.active }?.let { return if (size==1) "Running" else "Running · "+it.name }
    return groupingBy { it.name }.eachCount().entries.sortedByDescending { it.value }.take(2)
        .joinToString("  ·  ") { (name,n) ->
            val verb=when (name) {
                "bash" -> "command"
                "grep","find" -> "search"
                "todo" -> "plan update"
                else -> name
            }
            when {
                n==1 -> verb
                verb=="search" -> "$n searches"
                verb in listOf("command","plan update","read","edit","write","wait") -> "$n ${verb}s"
                else -> "$verb ×$n"
            }
        }
}

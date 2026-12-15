package dev.ryoku.hub.ui

data class WorkStep(val name:String, val state:String)
data class PromptCommand(val name:String,val description:String)
data class QueuedMessage(val text:String,val kind:String)
data class ModelOption(val id:String,val name:String,val provider:String,val current:Boolean)
data class ProgressInfo(
    val model:String="",val effort:String="",val levels:List<String> = emptyList(),
    val used:Long=0,val limit:Long=0,val tools:List<WorkStep> = emptyList(),
    val plan:List<WorkStep> = emptyList(),val commands:List<PromptCommand> = emptyList(),
    val error:String=""
)
data class PromptMedia(val count:Int,val photo:()->Unit,val file:()->Unit,val dictate:(()->Unit)?)
data class ThreadAction(val name:String,val text:String="",val queue:String="")
data class ThreadEditor(
    val draft:String,val edit:(String)->Unit,val media:PromptMedia,val pending:Boolean,
    val action:(ThreadAction)->Unit,val models:List<ModelOption>?,val loadModels:()->Unit,
    val copy:(String)->Unit,val share:(String)->Unit
)

internal fun String.quoteInDraft(quote:String):String {
    val cited=quote.trim().lines().joinToString("\n") { "> $it" }
    return listOf(trimEnd(),cited).filter { it.isNotBlank() }.joinToString("\n\n")+"\n\n"
}

internal fun ProgressInfo.suggestions(text:String):List<PromptCommand> {
    if (!text.startsWith('/') || text.any { it.isWhitespace() } || text.length>100) return emptyList()
    return commands.filter { it.name.startsWith(text.drop(1),true) }.take(6)
}

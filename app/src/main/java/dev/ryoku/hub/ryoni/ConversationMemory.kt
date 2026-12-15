package dev.ryoku.hub.ryoni

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import dev.ryoku.hub.ui.WorkTab

internal class ConversationMemory {
    private var desktop=""
    val tab=mutableStateOf(WorkTab.Threads)
    val project=mutableStateOf("")
    val threadId=mutableStateOf<String?>(null)
    val drafts=mutableStateMapOf<String,String>()
    val media=mutableStateMapOf<String,List<Attachment>>()
    private val positions=mutableMapOf<String,LazyListState>()
    fun position(id:String) = positions.getOrPut(id) { LazyListState() }
    fun select(peer:String):ConversationMemory {
        if (desktop!=peer) {
            clear()
            desktop=peer
        }
        return this
    }
    fun clear() {
        tab.value=WorkTab.Threads
        project.value=""
        threadId.value=null
        drafts.clear()
        media.clear()
        positions.clear()
    }
}

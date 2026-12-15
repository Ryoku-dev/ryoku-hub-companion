package dev.ryoku.hub.ryoni

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateMapOf

internal class ConversationMemory {
    private var desktop=""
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
        drafts.clear()
        media.clear()
        positions.clear()
    }
}

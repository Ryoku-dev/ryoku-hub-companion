package dev.ryoku.hub.ui

data class PadState(val error: String? = null, val typing: Boolean = false, val sent: Int = 0)

enum class PointGesture { Click, Right, Drag, Move }

sealed interface PadEvent {
    enum class Gesture { Move, Scroll, Drag }
    data class Motion(val gesture: Gesture, val x: Int, val y: Int) : PadEvent
    data class Point(val x: Int, val y: Int, val gesture: PointGesture) : PadEvent
    data class Click(val right: Boolean) : PadEvent
    data class Key(val name: String) : PadEvent
    data class Type(val text: String) : PadEvent
    data object Release : PadEvent
    data object Dismiss : PadEvent
}

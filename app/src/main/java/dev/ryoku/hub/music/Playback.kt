package dev.ryoku.hub.music

internal data class Playback(
    val title: String = "",
    val artist: String = "",
    val peerId: String? = null,
    val transferId: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val preparing: Boolean = false,
    val error: String? = null
)

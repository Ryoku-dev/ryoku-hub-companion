package dev.ryoku.hub.ui

data class Release(
    val version: String = "",
    val code: Int = 0,
    val channel: String = "",
    val offer: String? = null,
    val bytes: Long = 0L,
    val github: Boolean = false,
    val checked: Boolean = false,
    val loading: Boolean = false,
    val verifiedVersion: String? = null,
    val error: String? = null
)

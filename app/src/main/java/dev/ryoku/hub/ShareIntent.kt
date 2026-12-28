package dev.ryoku.hub

import android.content.Intent

private val shares = setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE, Intent.ACTION_PROCESS_TEXT)

// Opened again from the recents list, Android hands the activity the intent it was first started with.
// A share in it was dealt with then: reading it again would send it a second time.
internal fun staleShare(action: String?, flags: Int) =
    action in shares && flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

package dev.ryoku.hub.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// A phone on its side with the keyboard up has room for the bar and the message box, and nothing between.
@Composable
internal fun cramped():Boolean {
    val ime=WindowInsets.ime
    val density=LocalDensity.current
    val typing by remember(ime,density) { derivedStateOf { ime.getBottom(density)>0 } }
    return typing && with(density) { LocalWindowInfo.current.containerSize.height.toDp() }<500.dp
}

// A sheet opened while the keyboard is still moving is sometimes never drawn, and then eats every tap.
// What is passed waits for the keyboard to be gone, but not for one that will not go.
@Composable
fun rememberAfterKeyboard():(()->Unit)->Unit {
    val keyboard=LocalSoftwareKeyboardController.current
    val focused=LocalFocusManager.current
    val ime=WindowInsets.ime
    val density=LocalDensity.current
    var wanted by remember { mutableStateOf<(()->Unit)?>(null) }
    LaunchedEffect(wanted) {
        val open=wanted ?: return@LaunchedEffect
        withTimeoutOrNull(700) { snapshotFlow { ime.getBottom(density) }.first { it==0 } }
        open()
        wanted=null
    }
    return { open -> focused.clearFocus();keyboard?.hide();wanted=open }
}

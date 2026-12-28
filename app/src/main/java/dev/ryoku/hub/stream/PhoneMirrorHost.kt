package dev.ryoku.hub.stream

import dev.ryoku.hub.tr
import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import dev.ryoku.hub.ui.SharePhone
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ui.Actions
import dev.ryoku.hub.ui.Desktop
import dev.ryoku.hub.ui.PhoneMirrorControls
import dev.ryoku.hub.ui.PhoneMirrorState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import dev.ryoku.hub.Pc
import dev.ryoku.hub.trf

@Composable
internal fun PhoneMirrorHost(client: LinkClient, peer: Peer, desktop: Desktop, actions: Actions, compact: Boolean) {
    val context = LocalContext.current
    val cast by PhoneCastService.state.collectAsState()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        choosing = false
        result.data?.takeIf { result.resultCode == Activity.RESULT_OK }?.let {
            PhoneCastService.start(context, peer, result.resultCode, it)
        }
    }
    val current = cast.takeIf { it.peerId == peer.id }
    val active = current?.live == true || current?.pending == true
    SharePhone(desktop.name, Build.VERSION.SDK_INT >= 34, checking || choosing,
        current?.pending == true, current?.live == true, problem ?: current?.error,
        compact, advanced, { advanced = !advanced }, { PhoneCastService.stop(context) }) {
        if (!checking && !choosing && !active) scope.launch {
            checking = true
            problem = null
            try {
                client.onDesktop(peer) { json("mirror/cast") }
                val manager = context.getSystemService(MediaProjectionManager::class.java)
                consent.launch(manager.createScreenCaptureIntent())
                choosing = true
            } catch (e: LinkException) {
                problem = when (e.code) {
                    403 -> trf("Unlock your computer and turn on %s.",Pc.mirrorPhone)
                    404 -> tr("Update Ryoku on your computer to share without debugging.")
                    else -> e.message
                }
            } catch (_: android.content.ActivityNotFoundException) {
                problem = tr("Screen sharing is unavailable on this phone.")
            } catch (_: SecurityException) {
                problem = tr("Android has restricted screen sharing on this phone.")
            } finally { checking = false }
        }
    }
    if (advanced && !active && !checking && !choosing) ControlPhone(client,peer,desktop,actions)
}

@Composable
private fun ControlPhone(client: LinkClient, peer: Peer, desktop: Desktop, actions: Actions) {
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val session = remember(peer.id,desktop.route) {
        PhoneMirrorSession { start ->
            client.onDesktop(peer) {
                if (start) json("mirror/start",JSONObject()) else json("mirror/status")
            }
        }
    }
    LaunchedEffect(owner,session) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            session.check()
            while (isActive) {
                delay(5000)
                session.check(automatic = true)
            }
        }
    }
    PhoneMirrorControls(session.state,session.error,Build.VERSION.SDK_INT >= 30,actions,
        refresh = { scope.launch { session.check() } },
        start = { scope.launch { session.check(start = true) } })
}

internal class PhoneMirrorSession(private val request: suspend (Boolean) -> JSONObject) {
    var state by mutableStateOf(PhoneMirrorState.Looking)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var generation = 0

    suspend fun check(start: Boolean = false, automatic: Boolean = false) {
        if (state == PhoneMirrorState.Starting || (start && !state.canStart)) return
        if (automatic && state in listOf(PhoneMirrorState.Error, PhoneMirrorState.Started, PhoneMirrorState.Tools,
                PhoneMirrorState.LanRequired)) return
        val current = ++generation
        if (!automatic) state = if (start) PhoneMirrorState.Starting else PhoneMirrorState.Looking
        try {
            val wire = request(start).optString("state")
            if (current != generation) return
            val result = PhoneMirrorState.entries.firstOrNull { it.wire.isNotEmpty() && it.wire == wire }
            if (result == null || start != (result == PhoneMirrorState.Started))
                throw LinkException(tr("Update Ryoku on your computer to check mirroring."))
            state = result
            error = null
        } catch (e: LinkException) {
            if (current != generation) return
            error = when (e.code) {
                403 -> trf("Unlock your computer and turn on %s.",Pc.mirrorPhone)
                404 -> tr("Update Ryoku on your computer to check mirroring.")
                else -> e.message
            }
            state = PhoneMirrorState.Error
        }
    }
}

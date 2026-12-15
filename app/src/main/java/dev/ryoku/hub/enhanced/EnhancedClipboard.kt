package dev.ryoku.hub.enhanced

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import androidx.annotation.MainThread
import rikka.shizuku.Shizuku

internal enum class EnhancedState { Unavailable, PermissionRequired, Ready, Active, Unsupported }

@MainThread
internal class EnhancedClipboard(
    context: Context,
    private val onText: (String) -> Unit,
    private val onState: (EnhancedState) -> Unit,
    private val onUnsafe: () -> Unit = {}
) : AutoCloseable {
    private val component = ComponentName(context, ClipboardWorker::class.java)
    private var current: Session? = null

    fun start() {
        if (current != null) return
        val state = access()
        if (state != EnhancedState.Ready) return onState(state)
        val session = Session()
        current = session
        Shizuku.addBinderDeadListener(session, main)
        main.postDelayed(session.timeout, 10_000)
        try {
            Shizuku.bindUserService(session.args, session)
        } catch (_: Exception) {
            session.fail()
        }
    }

    override fun close() {
        val session = current ?: return
        current = null
        main.removeCallbacks(session.timeout)
        Shizuku.removeBinderDeadListener(session)
        runCatching { session.watcher?.destroy() }
        runCatching { Shizuku.unbindUserService(session.args, session, true) }
        // A failed bind may never deliver the disconnect callback that releases the client.
        runCatching { Shizuku.unbindUserService(session.args, session, false) }
    }

    private inner class Session : ServiceConnection, Shizuku.OnBinderDeadListener {
        // A previous computer may still be disconnecting when a new session starts.
        val args = Shizuku.UserServiceArgs(component).daemon(false)
            .processNameSuffix("clipboard").tag("clipboard-${System.nanoTime()}")
        var watcher: IClipWatcher? = null
        val timeout = Runnable { fail() }
        private val events = object : IClipEvents.Stub() {
            override fun ready(protectedClip: Boolean) {
                dispatch {
                    main.removeCallbacks(timeout)
                    if (protectedClip) onUnsafe()
                    if (current === this@Session) onState(EnhancedState.Active)
                }
            }

            override fun changed(text: String?) {
                dispatch { if (text == null) onUnsafe() else onText(text) }
            }

            override fun failed() { main.post { fail() } }
        }

        private fun dispatch(action: () -> Unit) {
            main.post {
                if (current !== this) return@post
                val state = access()
                if (state == EnhancedState.Ready) action() else fail(state)
            }
        }

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (current !== this || watcher != null) return
            try {
                watcher = IClipWatcher.Stub.asInterface(binder)
                watcher?.watch(events)
            } catch (_: Exception) {
                main.post { fail() }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) { main.post { fail() } }
        override fun onBinderDead() = fail(EnhancedState.Unavailable)

        fun fail(state: EnhancedState = access()) {
            if (current !== this) return
            close()
            onState(if (state == EnhancedState.Ready) EnhancedState.Unsupported else state)
        }
    }

    companion object {
        private val main by lazy { Handler(Looper.getMainLooper()) }
        private const val BACKGROUND_READ = "android.permission.READ_CLIPBOARD_IN_BACKGROUND"
        private const val REQUEST = 8301
        private var pending: PermissionRequest? = null

        fun access(): EnhancedState = try {
            when {
                !Shizuku.pingBinder() -> EnhancedState.Unavailable
                Shizuku.isPreV11() || Shizuku.getVersion() < 13 ||
                    Process.myUserHandle() != UserHandle.getUserHandleForUid(Process.SHELL_UID) ||
                    Shizuku.getUid() != Process.SHELL_UID -> EnhancedState.Unsupported
                Shizuku.checkSelfPermission() != PERMISSION_GRANTED -> EnhancedState.PermissionRequired
                Shizuku.checkRemotePermission(BACKGROUND_READ) != PERMISSION_GRANTED -> EnhancedState.Unsupported
                else -> EnhancedState.Ready
            }
        } catch (_: SecurityException) {
            EnhancedState.PermissionRequired
        } catch (_: RuntimeException) {
            EnhancedState.Unavailable
        }

        fun requestAccess(result: (EnhancedState) -> Unit) {
            val state = access()
            if (state != EnhancedState.PermissionRequired) return result(state)
            if (pending != null) return
            val request = PermissionRequest(result)
            pending = request
            Shizuku.addRequestPermissionResultListener(request, main)
            Shizuku.addBinderDeadListener(request, main)
            main.postDelayed(request.timeout, 60_000)
            try {
                Shizuku.requestPermission(REQUEST)
            } catch (_: Exception) {
                request.finish(EnhancedState.Unavailable)
            }
        }

        private class PermissionRequest(val result: (EnhancedState) -> Unit) :
            Shizuku.OnRequestPermissionResultListener, Shizuku.OnBinderDeadListener {
            val timeout = Runnable { finish(access()) }
            override fun onBinderDead() = finish(EnhancedState.Unavailable)
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode == REQUEST) finish(
                    if (grantResult == PERMISSION_GRANTED) access() else EnhancedState.PermissionRequired
                )
            }

            fun finish(state: EnhancedState) {
                if (pending !== this) return
                pending = null
                main.removeCallbacks(timeout)
                Shizuku.removeRequestPermissionResultListener(this)
                Shizuku.removeBinderDeadListener(this)
                result(state)
            }
        }
    }
}

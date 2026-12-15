package dev.ryoku.hub.enhanced

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import androidx.annotation.MainThread
import dev.ryoku.hub.ui.AutoCopy
import rikka.shizuku.Shizuku

@MainThread
internal class EnhancedClipboard(
    private val context: Context,
    private val unlocked: () -> Boolean,
    private val onText: (String) -> Unit,
    private val onState: (AutoCopy) -> Unit,
    private val onUnsafe: () -> Unit = {}
) : AutoCloseable {
    private val component = ComponentName(context, ClipboardWorker::class.java)
    @Volatile private var current: Session? = null

    private var pending: PermissionRequest? = null

    fun start() {
        if (current != null || pending != null) return
        val issue = accessIssue()
        if (issue != AutoCopy.PermissionRequired) return bind(issue)
        val request = PermissionRequest(nextRequest++)
        pending = request
        Shizuku.addRequestPermissionResultListener(request, main)
        Shizuku.addBinderDeadListener(request, main)
        main.postDelayed(request.timeout, 60_000)
        try {
            if (Shizuku.shouldShowRequestPermissionRationale()) request.finish(issue)
            else Shizuku.requestPermission(request.code)
        } catch (_: RuntimeException) {
            request.finish(AutoCopy.Unavailable)
        }
    }

    private fun bind(issue: AutoCopy?) {
        if (issue != null) return onState(issue)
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
        pending?.cancel()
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
            override fun unlocked(): Boolean {
                if (Binder.getCallingUid() != Process.SHELL_UID || current !== this@Session) return false
                val token = Binder.clearCallingIdentity()
                return try { this@EnhancedClipboard.unlocked() }
                finally { Binder.restoreCallingIdentity(token) }
            }

            override fun ready(protectedClip: Boolean) {
                dispatch {
                    main.removeCallbacks(timeout)
                    if (protectedClip) onUnsafe()
                    if (current === this@Session) onState(AutoCopy.Active)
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
                val issue = accessIssue()
                if (issue == null) action() else fail(issue)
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
        override fun onBinderDead() = fail(AutoCopy.Unavailable)

        fun fail(state: AutoCopy = accessIssue() ?: AutoCopy.Failed) {
            if (current !== this) return
            close()
            onState(state)
        }
    }

    private fun accessIssue(): AutoCopy? = try {
        when {
            !Shizuku.pingBinder() -> if (context.packageManager.getLaunchIntentForPackage(MANAGER) == null)
                AutoCopy.Missing else AutoCopy.Unavailable
            Shizuku.isPreV11() || Shizuku.getVersion() < 13 ||
                Process.myUserHandle() != UserHandle.getUserHandleForUid(Process.SHELL_UID) ||
                Shizuku.getUid() != Process.SHELL_UID -> AutoCopy.Unsupported
            Shizuku.checkSelfPermission() != PERMISSION_GRANTED -> AutoCopy.PermissionRequired
            Shizuku.checkRemotePermission(BACKGROUND_READ) != PERMISSION_GRANTED -> AutoCopy.Unsupported
            else -> null
        }
    } catch (_: SecurityException) {
        AutoCopy.PermissionRequired
    } catch (_: RuntimeException) {
        AutoCopy.Unavailable
    }

    private inner class PermissionRequest(val code: Int) :
        Shizuku.OnRequestPermissionResultListener, Shizuku.OnBinderDeadListener {
        val timeout = Runnable { finish(accessIssue()) }
        override fun onBinderDead() = finish(AutoCopy.Unavailable)
        override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
            if (requestCode == code) finish(
                if (grantResult == PERMISSION_GRANTED) accessIssue() else AutoCopy.PermissionRequired
            )
        }

        fun finish(issue: AutoCopy?) {
            if (pending !== this) return
            cancel()
            bind(issue)
        }

        fun cancel() {
            pending = null
            main.removeCallbacks(timeout)
            Shizuku.removeRequestPermissionResultListener(this)
            Shizuku.removeBinderDeadListener(this)
        }
    }

    companion object {
        const val MANAGER = "moe.shizuku.privileged.api"
        private val main by lazy { Handler(Looper.getMainLooper()) }
        private const val BACKGROUND_READ = "android.permission.READ_CLIPBOARD_IN_BACKGROUND"
        private var nextRequest = 8301
    }
}

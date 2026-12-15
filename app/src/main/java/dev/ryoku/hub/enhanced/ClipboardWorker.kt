package dev.ryoku.hub.enhanced

import android.app.KeyguardManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.UserHandle
import kotlin.system.exitProcess

/** Created only by Shizuku in its separate, non-daemon ADB process. */
internal class ClipboardWorker(private val context: Context) : IClipWatcher.Stub() {
    private val main = Handler(Looper.getMainLooper())
    private val owner = context.applicationInfo.uid
    private var clipboard: ClipboardManager? = null
    private var listener: ClipboardManager.OnPrimaryClipChangedListener? = null

    override fun watch(events: IClipEvents) {
        if (Binder.getCallingUid() != owner) return
        main.post {
            if (listener != null) return@post
            guard(events) {
                check(Process.myUid() == Process.SHELL_UID)
                check(Process.myUserHandle() == UserHandle.getUserHandleForUid(owner))
                events.asBinder().linkToDeath({ destroy() }, 0)
                val manager = shellClipboard()
                val lock = context.getSystemService(KeyguardManager::class.java)
                val power = context.getSystemService(PowerManager::class.java)
                fun locked() = !power.isInteractive || lock.isKeyguardLocked || lock.isDeviceLocked
                val filter = ClipFilter(manager.primaryClipDescription?.timestamp)
                val changes = ClipboardManager.OnPrimaryClipChangedListener {
                    guard(events) {
                        val meta = manager.primaryClipDescription
                        val change = filter.change(meta?.timestamp, locked() || meta?.restricted() == true,
                            meta?.label?.toString() == "Ryoku Hub") {
                            manager.primaryClip?.takeIf {
                                it.itemCount == 1 && it.description.timestamp == meta?.timestamp &&
                                    !it.description.restricted() && !locked()
                            }?.getItemAt(0)?.text?.toString()
                        }
                        when (change) {
                            ClipFilter.Event.Ignore -> Unit
                            ClipFilter.Event.Protect -> events.changed(null)
                            is ClipFilter.Event.Text -> events.changed(change.value)
                        }
                    }
                }
                clipboard = manager
                listener = changes
                manager.addPrimaryClipChangedListener(changes)
                events.ready(locked() || manager.primaryClipDescription?.restricted() == true)
            }
        }
    }

    private fun ClipDescription.restricted() =
        extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true || !hasMimeType("text/*")

    private fun shellClipboard(): ClipboardManager {
        // The supplied context belongs to Hub, but this process runs as the Android shell.
        val caller = object : ContextWrapper(context) {
            override fun getOpPackageName() = "com.android.shell"
            override fun getPackageName() = opPackageName
        }
        return ClipboardManager::class.java.getConstructor(Context::class.java, Handler::class.java)
            .newInstance(caller, main)
    }

    private inline fun guard(events: IClipEvents, action: () -> Unit) {
        try {
            action()
        } catch (_: Exception) {
            runCatching { events.failed() }
            destroy()
        }
    }

    override fun destroy() {
        main.post {
            listener?.let { runCatching { clipboard?.removePrimaryClipChangedListener(it) } }
            exitProcess(0)
        }
    }
}

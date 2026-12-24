package dev.ryoku.hub.ryotunes.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.ryoku.hub.ryotunes.HubApp
import dev.ryoku.hub.ryotunes.playback.ResumeStore
import dev.ryoku.hub.ui.RyoPlayback
import kotlinx.coroutines.*

class RyoWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        refresh(context)

    private fun refresh(context: Context) {
        val pending = goAsync()
        request(context).invokeOnCompletion { pending?.finish() }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) +
            CoroutineExceptionHandler { _, error -> Log.w("RyoTunes", "Widget refresh failed (${error.javaClass.simpleName})") })
        private var latest: WidgetState? = null
        private var render: Job? = null

        internal fun playback(context: Context, playback: RyoPlayback) {
            val state = playback.widgetState()
            if (latest == state) return
            latest = state
            request(context)
        }

        /** The widget's text was set for the old language. */
        internal fun redraw(context: Context) { request(context) }

        private fun request(context: Context): Job {
            val app = context.applicationContext as HubApp
            val snapshot = latest
            render?.cancel()
            return scope.launch {
                val manager = AppWidgetManager.getInstance(app)
                val ids = manager.getAppWidgetIds(ComponentName(app, RyoWidget::class.java))
                if (ids.isEmpty()) return@launch
                val state = snapshot ?: ResumeStore(app).restore().second.widgetState()
                val hosts = ids.associateWith { id ->
                    val options = manager.getAppWidgetOptions(id)
                    val category = options.getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY)
                    options to state.forHost(category and AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD != 0)
                }
                fun publish(art: Bitmap?) {
                    hosts.forEach { (id, host) ->
                        ensureActive()
                        val (options, visible) = host
                        manager.updateAppWidget(id, widgetViews(app, options, visible, art.takeIf { visible.track != null }))
                    }
                }
                val track = state.track
                if (track == null || hosts.values.none { it.second.track != null }) {
                    publish(null)
                    return@launch
                }
                val cover = async(Dispatchers.IO) {
                    withTimeoutOrNull(6_000) { app.collection.artwork(track, 320)?.asAndroidBitmap() }
                }
                val cached = withTimeoutOrNull(60) { cover.await() }
                publish(cached)
                if (cached == null) cover.await()?.let(::publish)
            }.also { render = it }
        }
    }
}

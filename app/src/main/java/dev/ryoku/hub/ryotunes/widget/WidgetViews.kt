package dev.ryoku.hub.ryotunes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import dev.ryoku.hub.MainActivity
import dev.ryoku.hub.R
import dev.ryoku.hub.ryotunes.playback.RyoPlaybackService

internal fun widgetViews(context: Context, options: Bundle, state: WidgetState, artwork: Bitmap?): RemoteViews {
    val track = state.track
    val action = if (state.primary == null) "dev.ryoku.hub.LIBRARY" else "dev.ryoku.hub.RYOTUNES"
    val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE)
    fun transport(command: WidgetAction) = PendingIntent.getForegroundService(context, command.ordinal,
        Intent(context, RyoPlaybackService::class.java).setAction(command.action), PendingIntent.FLAG_IMMUTABLE)

    val primary = state.primary?.let(::transport) ?: open
    val description = when (state.primary) {
        WidgetAction.Play -> R.string.ryotunes_widget_play
        WidgetAction.Pause -> R.string.ryotunes_widget_pause
        else -> R.string.ryotunes_widget_open
    }
    val status = context.getString(when {
        state.error -> R.string.ryotunes_widget_retry
        state.loading -> R.string.ryotunes_widget_loading
        state.resume -> R.string.ryotunes_widget_paused
        track == null -> R.string.ryotunes_widget_browse
        !state.active -> R.string.ryotunes_widget_paused
        track.radio -> R.string.ryotunes_widget_radio
        else -> R.string.ryotunes_widget_playing
    })
    val artist = track?.artist?.ifBlank { track.album }.orEmpty()
    fun layout(height: Int) = RemoteViews(context.packageName, R.layout.ryotunes_widget).apply {
        val compact = height < 116
        val tall = height >= 156
        if (artwork == null) setImageViewResource(R.id.ryo_backdrop, R.drawable.ryo_widget_sleeve)
        else setImageViewBitmap(R.id.ryo_backdrop, artwork)
        setOnClickPendingIntent(R.id.ryo_card, open)
        setViewVisibility(R.id.ryo_status, if (tall) View.VISIBLE else View.GONE)
        setTextViewText(R.id.ryo_brand, if (artist.isBlank()) context.getString(R.string.ryotunes_widget_device) else status)
        setTextViewText(R.id.ryo_title, track?.title ?: context.getString(R.string.ryotunes))
        setTextViewTextSize(R.id.ryo_title, TypedValue.COMPLEX_UNIT_SP, if (compact) 16f else if (tall) 22f else 18f)
        setTextViewText(R.id.ryo_artist, if (!tall && (state.error || state.loading)) status else artist.ifBlank { status })
        setViewVisibility(R.id.ryo_mini_play, if (compact) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.ryo_transport, if (compact) View.GONE else View.VISIBLE)
        val button = if (compact) R.id.ryo_mini_play else R.id.ryo_play
        setImageViewResource(button, if (state.active) R.drawable.ryo_widget_pause else R.drawable.ryo_widget_play)
        setContentDescription(button, context.getString(description))
        setOnClickPendingIntent(button, primary)
        setViewVisibility(R.id.ryo_previous, if (state.previous) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.ryo_next, if (state.next) View.VISIBLE else View.GONE)
        if (state.previous) setOnClickPendingIntent(R.id.ryo_previous, transport(WidgetAction.Previous))
        if (state.next) setOnClickPendingIntent(R.id.ryo_next, transport(WidgetAction.Next))
    }
    return if (Build.VERSION.SDK_INT >= 31) RemoteViews(
        listOf(56, 116, 156).associate { height -> SizeF(160f, height.toFloat()) to layout(height) }
    ) else RemoteViews(
        layout(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 116)),
        layout(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 116))
    )
}

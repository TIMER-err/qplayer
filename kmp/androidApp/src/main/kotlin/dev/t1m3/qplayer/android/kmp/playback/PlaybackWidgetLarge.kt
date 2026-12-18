package dev.t1m3.qplayer.android.kmp.playback

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * The 4x2 player card. Drawing lives in [PlaybackWidget.update] so both widget sizes
 * refresh together from the same playback snapshot; favorite clicks route through
 * [PlaybackWidget] too.
 */
class PlaybackWidgetLarge : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        PlaybackService.refreshWidgets(context, true)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, options: Bundle) {
        PlaybackService.refreshWidgets(context, true)
    }

    override fun onDisabled(context: Context) {
        PlaybackWidget.forgetLarge()
    }
}

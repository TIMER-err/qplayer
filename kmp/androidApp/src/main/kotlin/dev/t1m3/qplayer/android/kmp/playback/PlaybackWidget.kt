package dev.t1m3.qplayer.android.kmp.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import dev.t1m3.qplayer.android.kmp.MainActivity
import dev.t1m3.qplayer.android.kmp.R
import dev.t1m3.qplayer.bridge.PlaybackSnapshot
import dev.t1m3.qplayer.util.Logger
import kotlin.math.roundToInt

/** Displays the existing playback session; adding a widget does not start the player. */
class PlaybackWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        PlaybackService.refreshWidgets(context, true)
    }

    override fun onDisabled(context: Context) {
        published = null
        sourceCover = null
        smallCover = null
    }

    companion object {
        const val PREVIOUS = "dev.t1m3.qplayer.widget.PREVIOUS"
        const val TOGGLE = "dev.t1m3.qplayer.widget.TOGGLE"
        const val NEXT = "dev.t1m3.qplayer.widget.NEXT"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE
        private const val MAX_COVER_PX = 192

        private data class Content(val title: String, val artist: String, val playing: Boolean, val cover: Bitmap?)

        // All widget callbacks and service publishing run on the Android main thread.
        private var published: Content? = null
        private var sourceCover: Bitmap? = null
        private var smallCover: Bitmap? = null

        @JvmStatic
        fun isControl(action: String?): Boolean = action == PREVIOUS || action == TOGGLE || action == NEXT

        @JvmStatic
        fun update(context: Context, snapshot: PlaybackSnapshot?, artwork: Bitmap?, force: Boolean) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, PlaybackWidget::class.java))
                if (ids.isEmpty()) return
                val track = snapshot?.track()
                val content = Content(
                    track?.title()?.takeIf { it.isNotBlank() } ?: context.getString(R.string.widget_idle),
                    if (track != null) track.artist().orEmpty() else context.getString(R.string.widget_open),
                    track != null && snapshot?.playing() == true,
                    artwork,
                )
                // A seek or position update doesn't change what the launcher displays.
                if (!force && content == published) return
                val views = RemoteViews(context.packageName, R.layout.playback_widget)
                views.setTextViewText(R.id.widget_title, content.title)
                views.setTextViewText(R.id.widget_artist, content.artist)
                views.setImageViewResource(R.id.widget_toggle,
                    if (content.playing) R.drawable.ic_overlay_pause else R.drawable.ic_overlay_play)
                views.setContentDescription(R.id.widget_toggle, context.getString(
                    if (content.playing) R.string.widget_pause else R.string.widget_play))
                val cover = boundedCover(content.cover)
                if (cover == null) views.setImageViewResource(R.id.widget_cover, R.mipmap.ic_launcher)
                else views.setImageViewBitmap(R.id.widget_cover, cover)

                val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), FLAGS)
                views.setOnClickPendingIntent(R.id.widget_cover, open)
                views.setOnClickPendingIntent(R.id.widget_metadata, open)
                views.setOnClickPendingIntent(R.id.widget_previous, control(context, PREVIOUS))
                views.setOnClickPendingIntent(R.id.widget_toggle, control(context, TOGGLE))
                views.setOnClickPendingIntent(R.id.widget_next, control(context, NEXT))
                manager.updateAppWidget(ids, views)
                published = content
            } catch (error: RuntimeException) {
                // A launcher failure must not disrupt playback or service cleanup.
                Logger.warn("playback widget update failed: {}", error.toString())
            }
        }

        private fun control(context: Context, action: String): PendingIntent =
            PendingIntent.getForegroundService(context, 0,
                Intent(context, PlaybackService::class.java).setAction(action), FLAGS)

        private fun boundedCover(cover: Bitmap?): Bitmap? {
            if (cover === sourceCover) return smallCover
            val scaled = cover?.let {
                val largestSide = maxOf(it.width, it.height)
                if (largestSide <= MAX_COVER_PX) it else {
                    val scale = MAX_COVER_PX.toFloat() / largestSide
                    Bitmap.createScaledBitmap(it, (it.width * scale).roundToInt().coerceAtLeast(1),
                        (it.height * scale).roundToInt().coerceAtLeast(1), true)
                }
            }
            sourceCover = cover
            smallCover = scaled
            return scaled
        }
    }
}

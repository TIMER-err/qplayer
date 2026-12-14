package dev.t1m3.qplayer.android.kmp.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import dev.t1m3.qplayer.android.kmp.MainActivity
import dev.t1m3.qplayer.android.kmp.QPlayerKmpApplication
import dev.t1m3.qplayer.android.kmp.R
import dev.t1m3.qplayer.bridge.PlaybackSnapshot
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.media.MediaId
import dev.t1m3.qplayer.util.Logger
import kotlin.math.min
import kotlin.math.roundToInt

/** Displays the existing playback session; adding a widget does not start the player. */
class PlaybackWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        PlaybackService.refreshWidgets(context, true)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, options: Bundle) {
        // A resize changes the background bitmap's aspect ratio.
        PlaybackService.refreshWidgets(context, true)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FAVORITE) {
            super.onReceive(context, intent)
            return
        }
        val expectedId = intent.data?.lastPathSegment ?: return
        val app = context.applicationContext as QPlayerKmpApplication
        val controller = app.bridge.controller
        val pending = goAsync()
        app.ownerTasks.execute {
            try {
                // A delayed launcher click must not favorite the next song.
                val track = controller.playbackSnapshot().track()
                if (track != null && track.canonicalId() == expectedId && track.likeable()) {
                    if (controller.providerLoggedIn(MediaId.parse(expectedId).provider())) {
                        controller.toggleLikeMedia(expectedId)
                    } else {
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(app, I18n.tr("toast.signInRequired"), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDisabled(context: Context) {
        published = null
        art = null
    }

    /** Large-card helpers: blurred backdrop, rounded cover and live progress. */
    private object Large {
        const val COVER_DP = 56f
        const val COVER_RADIUS_DP = 10f
        /** Progress refresh while playing; the elapsed-time text ticks on its own. */
        const val PROGRESS_TICK_MS = 5_000L
    }

    companion object {
        const val PREVIOUS = "dev.t1m3.qplayer.widget.PREVIOUS"
        const val TOGGLE = "dev.t1m3.qplayer.widget.TOGGLE"
        const val NEXT = "dev.t1m3.qplayer.widget.NEXT"
        private const val FAVORITE = "dev.t1m3.qplayer.widget.FAVORITE"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE

        /** Background bitmaps are rendered at this fraction of the widget's pixel size;
         *  RemoteViews bitmaps count against a binder transaction limit. */
        private const val BACKGROUND_SCALE = 0.6f
        private const val BACKGROUND_RADIUS_DP = 20f
        /** Fraction of the cover's width over which it fades into the colour field. */
        private const val COVER_FADE = 0.55f
        /** The colour field without a seed colour, and its luminance ceiling: white text
         *  must stay readable, as on the colorized media notification. */
        private const val FALLBACK_COLOR = 0xFF3A3540.toInt()
        private const val MAX_LUMINANCE = 0.32f

        private data class Content(
            val title: String,
            val artist: String,
            val playing: Boolean,
            val cover: Bitmap?,
            val accent: Int,
            val likeableId: String?,
            val liked: Boolean,
        )

        /** Backgrounds drawn for one cover and colour, keyed by widget size. */
        private class Art(val source: Bitmap?, val accent: Int) {
            val backgrounds = HashMap<Long, Bitmap>()
        }

        // All widget callbacks and service publishing run on the Android main thread.
        private var published: Content? = null
        private var art: Art? = null

        @JvmStatic
        fun isControl(action: String?): Boolean = action == PREVIOUS || action == TOGGLE || action == NEXT

        /**
         * @param accent the cover seed colour the media notification is colorized with,
         *   0 when there is none yet.
         */
        @JvmStatic
        fun update(context: Context, snapshot: PlaybackSnapshot?, artwork: Bitmap?, accent: Int, force: Boolean) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, PlaybackWidget::class.java))
                val track = snapshot?.track()
                val content = Content(
                    track?.title()?.takeIf { it.isNotBlank() } ?: context.getString(R.string.widget_idle),
                    if (track != null) track.artist().orEmpty() else context.getString(R.string.widget_open),
                    track != null && snapshot?.playing() == true,
                    artwork,
                    if (track != null) accent else 0,
                    track?.takeIf { it.likeable() }?.canonicalId(),
                    track?.liked() == true,
                )
                updateLarge(context, manager, content, snapshot, force)
                if (ids.isEmpty()) return
                // A seek or position update doesn't change what the launcher displays.
                if (!force && content == published) return
                val art = artFor(content.cover, content.accent)
                // Each widget can be a different size, and its background is drawn to fit.
                for (id in ids) manager.updateAppWidget(id, views(context, manager, id, content, art))
                published = content
            } catch (error: RuntimeException) {
                // A launcher failure must not disrupt playback or service cleanup.
                Logger.warn("playback widget update failed: {}", error.toString())
            }
        }

        // ---- 4x2 player card -------------------------------------------------------------

        private data class LargeKey(val content: Content, val durationMs: Long)

        private var largePublished: LargeKey? = null
        private var largePositionMs = -1L
        private var largeBackdrop: Pair<Bitmap?, Bitmap?>? = null // source cover -> blurred backdrop
        private var largeCover: Pair<Bitmap?, Bitmap?>? = null // source cover -> rounded cover
        private val ticker = Handler(Looper.getMainLooper())
        private val tick = Runnable { PlaybackService.refreshWidgets(appContext ?: return@Runnable, false) }
        private var appContext: Context? = null

        /** Drops cached bitmaps once the last 4x2 card is removed. */
        @JvmStatic
        fun forgetLarge() {
            ticker.removeCallbacks(tick)
            largePublished = null
            largeBackdrop = null
            largeCover = null
        }

        private fun updateLarge(context: Context, manager: AppWidgetManager, content: Content,
                                snapshot: PlaybackSnapshot?, force: Boolean) {
            val ids = manager.getAppWidgetIds(ComponentName(context, PlaybackWidgetLarge::class.java))
            ticker.removeCallbacks(tick)
            if (ids.isEmpty()) return
            appContext = context.applicationContext
            val hasTrack = snapshot?.track() != null
            val duration = if (hasTrack) snapshot!!.durationMs().coerceAtLeast(0L) else 0L
            val position = if (hasTrack) snapshot!!.positionMs().coerceIn(0L, duration.coerceAtLeast(0L)) else 0L
            val key = LargeKey(content, duration)
            // Position alone changes every frame; redraw for it only on a seek-sized jump
            // or on the periodic tick, so the bar advances without flooding the launcher.
            val expected = if (largePositionMs >= 0 && content.playing) largePositionMs else position
            val jumped = kotlin.math.abs(position - expected) > 3_000L
            val tickDue = content.playing && largePositionMs >= 0 &&
                position - largePositionMs >= Large.PROGRESS_TICK_MS - 250L
            if (force || key != largePublished || jumped || tickDue || largePositionMs < 0) {
                for (id in ids) manager.updateAppWidget(id, largeViews(context, manager, id, content, position, duration))
                largePublished = key
                largePositionMs = position
            }
            if (content.playing) ticker.postDelayed(tick, Large.PROGRESS_TICK_MS)
        }

        private fun largeViews(context: Context, manager: AppWidgetManager, id: Int, content: Content,
                               positionMs: Long, durationMs: Long): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.playback_widget_large)
            views.setTextViewText(R.id.widget_title, content.title)
            views.setTextViewText(R.id.widget_artist, content.artist)

            val cover = roundedCoverFor(context, content.cover)
            if (cover != null) views.setImageViewBitmap(R.id.widget_cover, cover)
            else views.setImageViewResource(R.id.widget_cover, R.drawable.widget_cover_placeholder)

            val backdrop = largeBackdropFor(context, manager, id, content.cover, content.accent)
            if (backdrop == null) views.setImageViewResource(R.id.widget_background, R.drawable.widget_background)
            else views.setImageViewBitmap(R.id.widget_background, backdrop)

            views.setImageViewResource(R.id.widget_toggle,
                if (content.playing) R.drawable.ic_widget_pause_dark else R.drawable.ic_widget_play_dark)
            views.setContentDescription(R.id.widget_toggle, context.getString(
                if (content.playing) R.string.widget_pause else R.string.widget_play))

            // Elapsed time runs on the launcher; the bar is redrawn on each tick.
            views.setChronometer(R.id.widget_position,
                android.os.SystemClock.elapsedRealtime() - positionMs, null, content.playing)
            views.setTextViewText(R.id.widget_duration, clock(durationMs))
            views.setProgressBar(R.id.widget_progress, 1000,
                if (durationMs > 0) (positionMs * 1000 / durationMs).toInt().coerceIn(0, 1000) else 0, false)

            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), FLAGS)
            views.setOnClickPendingIntent(R.id.widget_background, open)
            views.setOnClickPendingIntent(R.id.widget_metadata, open)
            views.setOnClickPendingIntent(R.id.widget_badge, open)
            val queue = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_QUEUE, true)
                .setData(Uri.parse("qplayer-widget://queue"))
            views.setOnClickPendingIntent(R.id.widget_queue,
                PendingIntent.getActivity(context, 1, queue, FLAGS))
            views.setOnClickPendingIntent(R.id.widget_previous, control(context, PREVIOUS))
            views.setOnClickPendingIntent(R.id.widget_toggle, control(context, TOGGLE))
            views.setOnClickPendingIntent(R.id.widget_next, control(context, NEXT))

            val likeableId = content.likeableId
            views.setImageViewResource(R.id.widget_favorite,
                if (likeableId != null && content.liked) R.drawable.ic_widget_heart_red
                else R.drawable.ic_widget_heart_outline)
            views.setContentDescription(R.id.widget_favorite, context.getString(
                if (content.liked) R.string.widget_unlike else R.string.widget_like))
            if (likeableId != null) {
                val favorite = Intent(context, PlaybackWidget::class.java).setAction(FAVORITE)
                    .setData(Uri.Builder().scheme("qplayer-widget").appendPath(likeableId).build())
                views.setOnClickPendingIntent(R.id.widget_favorite,
                    PendingIntent.getBroadcast(context, 0, favorite, FLAGS))
            } else {
                // Keep the five-slot row even when the source can't favorite: the heart opens the app.
                views.setOnClickPendingIntent(R.id.widget_favorite, open)
            }
            return views
        }

        private fun clock(ms: Long): String {
            val total = (ms / 1000).coerceAtLeast(0)
            return "%02d:%02d".format(total / 60, total % 60)
        }

        private fun roundedCoverFor(context: Context, cover: Bitmap?): Bitmap? {
            if (cover == null) return null
            largeCover?.let { if (it.first === cover) return it.second }
            val density = context.resources.displayMetrics.density
            val side = (Large.COVER_DP * density).roundToInt().coerceIn(16, 256)
            val crop = min(cover.width, cover.height)
            val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            Canvas(square).drawBitmap(cover,
                Rect((cover.width - crop) / 2, (cover.height - crop) / 2,
                    (cover.width + crop) / 2, (cover.height + crop) / 2),
                Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
            val out = rounded(square, Large.COVER_RADIUS_DP * density)
            largeCover = cover to out
            return out
        }

        /**
         * The NetEase card's look: the cover blurred across the whole card under a
         * darkening tint, so white text stays readable on any artwork.
         */
        private fun largeBackdropFor(context: Context, manager: AppWidgetManager, id: Int,
                                     cover: Bitmap?, accent: Int): Bitmap? {
            if (cover == null && accent == 0) return null
            largeBackdrop?.let { if (it.first === cover && cover != null) return it.second }
            val density = context.resources.displayMetrics.density
            val options = manager.getAppWidgetOptions(id)
            val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 320
            val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 170
            val width = (widthDp * density * BACKGROUND_SCALE).roundToInt().coerceIn(16, 900)
            val height = (heightDp * density * BACKGROUND_SCALE).roundToInt().coerceIn(16, 900)
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val field = readableField(if (accent != 0) accent else FALLBACK_COLOR)
            canvas.drawColor(field)
            if (cover != null) {
                // Downscale hard, then stretch with filtering: a cheap, smooth blur.
                val crop = min(cover.width, cover.height)
                val tiny = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
                Canvas(tiny).drawBitmap(cover,
                    Rect((cover.width - crop) / 2, (cover.height - crop) / 2,
                        (cover.width + crop) / 2, (cover.height + crop) / 2),
                    Rect(0, 0, 12, 12), Paint(Paint.FILTER_BITMAP_FLAG))
                val mid = Bitmap.createScaledBitmap(tiny, 48, 48, true)
                // Cover-fit: the square fills the card's wider side.
                val edge = maxOf(width, height)
                val left = (width - edge) / 2
                val top = (height - edge) / 2
                canvas.drawBitmap(mid, null, Rect(left, top, left + edge, top + edge), Paint(Paint.FILTER_BITMAP_FLAG))
                // Tint toward the readable field so the text keeps contrast.
                canvas.drawColor((field and 0x00FFFFFF) or (0x80 shl 24))
            }
            val result = rounded(out, BACKGROUND_RADIUS_DP * density * BACKGROUND_SCALE)
            if (cover != null) largeBackdrop = cover to result
            return result
        }

        private fun views(context: Context, manager: AppWidgetManager, id: Int, content: Content, art: Art): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.playback_widget)
            views.setTextViewText(R.id.widget_title, content.title)
            views.setTextViewText(R.id.widget_artist, content.artist)
            views.setImageViewResource(R.id.widget_toggle,
                if (content.playing) R.drawable.ic_overlay_pause else R.drawable.ic_overlay_play)
            views.setContentDescription(R.id.widget_toggle, context.getString(
                if (content.playing) R.string.widget_pause else R.string.widget_play))
            val background = backgroundFor(context, manager, id, art)
            if (background == null) views.setImageViewResource(R.id.widget_background, R.drawable.widget_background)
            else views.setImageViewBitmap(R.id.widget_background, background)

            // The whole card opens the app; the buttons take their own clicks.
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), FLAGS)
            views.setOnClickPendingIntent(R.id.widget_background, open)
            views.setOnClickPendingIntent(R.id.widget_metadata, open)
            views.setOnClickPendingIntent(R.id.widget_previous, control(context, PREVIOUS))
            views.setOnClickPendingIntent(R.id.widget_toggle, control(context, TOGGLE))
            views.setOnClickPendingIntent(R.id.widget_next, control(context, NEXT))

            val likeableId = content.likeableId
            views.setViewVisibility(R.id.widget_favorite, if (likeableId == null) View.GONE else View.VISIBLE)
            if (likeableId != null) {
                views.setImageViewResource(R.id.widget_favorite,
                    if (content.liked) R.drawable.ic_widget_heart_filled else R.drawable.ic_widget_heart_outline)
                views.setContentDescription(R.id.widget_favorite, context.getString(
                    if (content.liked) R.string.widget_unlike else R.string.widget_like))
                // A distinct PendingIntent per track keeps a stale view bound to its original track.
                val favorite = Intent(context, PlaybackWidget::class.java).setAction(FAVORITE)
                    .setData(Uri.Builder().scheme("qplayer-widget").appendPath(likeableId).build())
                views.setOnClickPendingIntent(R.id.widget_favorite,
                    PendingIntent.getBroadcast(context, 0, favorite, FLAGS))
            }
            return views
        }

        private fun control(context: Context, action: String): PendingIntent =
            PendingIntent.getForegroundService(context, 0,
                Intent(context, PlaybackService::class.java).setAction(action), FLAGS)

        private fun artFor(cover: Bitmap?, accent: Int): Art {
            art?.let { if (it.source === cover && it.accent == accent) return it }
            return Art(cover, accent).also { art = it }
        }

        /** Null when nothing plays: the layout's translucent shape is used instead. */
        private fun backgroundFor(context: Context, manager: AppWidgetManager, id: Int, art: Art): Bitmap? {
            if (art.source == null && art.accent == 0) return null
            val density = context.resources.displayMetrics.density
            // Launchers report the portrait size as minWidth x maxHeight.
            val options = manager.getAppWidgetOptions(id)
            val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 250
            val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 72
            val width = (widthDp * density * BACKGROUND_SCALE).roundToInt().coerceIn(16, 900)
            val height = (heightDp * density * BACKGROUND_SCALE).roundToInt().coerceIn(16, 900)
            val key = width.toLong() shl 32 or height.toLong()
            return art.backgrounds.getOrPut(key) {
                notificationBackground(art.source, art.accent, width, height,
                    BACKGROUND_RADIUS_DP * density * BACKGROUND_SCALE)
            }
        }

        /**
         * The colorized media notification's look: a solid field in the cover's seed colour,
         * with the cover filling the card's height on the right and fading into the field.
         */
        private fun notificationBackground(cover: Bitmap?, accent: Int, width: Int, height: Int, radius: Float): Bitmap {
            val field = readableField(if (accent != 0) accent else FALLBACK_COLOR)
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(field)
            if (cover != null) {
                // A square crop of the cover, as tall as the card, flush right.
                val side = min(cover.width, cover.height)
                val sx = (cover.width - side) / 2
                val sy = (cover.height - side) / 2
                val edge = min(height, width)
                val left = width - edge
                canvas.drawBitmap(cover, Rect(sx, sy, sx + side, sy + side),
                    Rect(left, 0, width, edge.coerceAtMost(height)), Paint(Paint.FILTER_BITMAP_FLAG))
                // Fade the cover's left part into the field so the text side stays a flat colour.
                val transparent = field and 0x00FFFFFF
                val fade = Paint().apply {
                    shader = LinearGradient(left.toFloat(), 0f, left + edge * COVER_FADE, 0f,
                        field, transparent, Shader.TileMode.CLAMP)
                }
                canvas.drawRect(left.toFloat(), 0f, left + edge * COVER_FADE, height.toFloat(), fade)
            }
            return rounded(out, radius)
        }

        /** Keeps the seed's hue but darkens it until white text reads, like the notification. */
        private fun readableField(color: Int): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            var value = hsv[2]
            var c = color
            while (luminance(c) > MAX_LUMINANCE && value > 0.05f) {
                value -= 0.05f
                c = Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], value))
            }
            return c or 0xFF000000.toInt()
        }

        private fun luminance(color: Int): Float {
            fun channel(v: Int): Float {
                val s = v / 255f
                return if (s <= 0.03928f) s / 12.92f else Math.pow(((s + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
            }
            return 0.2126f * channel(Color.red(color)) + 0.7152f * channel(Color.green(color)) +
                0.0722f * channel(Color.blue(color))
        }

        /** RemoteViews cannot clip a view, so the corners are cut into the bitmap. */
        private fun rounded(source: Bitmap, radius: Float): Bitmap {
            val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            Canvas(out).drawRoundRect(RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
                radius, radius, paint)
            return out
        }
    }
}

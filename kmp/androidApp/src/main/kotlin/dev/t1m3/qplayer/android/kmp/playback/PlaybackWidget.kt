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
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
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
import kotlin.math.max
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

    companion object {
        const val PREVIOUS = "dev.t1m3.qplayer.widget.PREVIOUS"
        const val TOGGLE = "dev.t1m3.qplayer.widget.TOGGLE"
        const val NEXT = "dev.t1m3.qplayer.widget.NEXT"
        private const val FAVORITE = "dev.t1m3.qplayer.widget.FAVORITE"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE

        /** Cover thumbnail edge in px; the view is 48dp. */
        private const val COVER_PX = 160
        private const val COVER_RADIUS = 0.2f
        /** Background bitmaps are rendered at this fraction of the widget's pixel size. A
         *  blurred image loses nothing, and RemoteViews bitmaps count against a binder limit. */
        private const val BACKGROUND_SCALE = 0.5f
        private const val BACKGROUND_RADIUS_DP = 20f
        /** Darkens the blurred cover so white text stays readable on light covers. */
        private const val SCRIM = 0x66000000

        private data class Content(
            val title: String,
            val artist: String,
            val playing: Boolean,
            val cover: Bitmap?,
            val likeableId: String?,
            val liked: Boolean,
        )

        /** Bitmaps derived from one cover, reused until the cover or a widget size changes. */
        private class Art(val source: Bitmap?, val cover: Bitmap) {
            val backgrounds = HashMap<Long, Bitmap>()
        }

        // All widget callbacks and service publishing run on the Android main thread.
        private var published: Content? = null
        private var art: Art? = null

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
                    track?.takeIf { it.likeable() }?.canonicalId(),
                    track?.liked() == true,
                )
                // A seek or position update doesn't change what the launcher displays.
                if (!force && content == published) return
                val art = artFor(context, content.cover)
                // Each widget can be a different size, and its background is drawn to fit.
                for (id in ids) manager.updateAppWidget(id, views(context, manager, id, content, art))
                published = content
            } catch (error: RuntimeException) {
                // A launcher failure must not disrupt playback or service cleanup.
                Logger.warn("playback widget update failed: {}", error.toString())
            }
        }

        private fun views(context: Context, manager: AppWidgetManager, id: Int, content: Content, art: Art): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.playback_widget)
            views.setTextViewText(R.id.widget_title, content.title)
            views.setTextViewText(R.id.widget_artist, content.artist)
            views.setImageViewResource(R.id.widget_toggle,
                if (content.playing) R.drawable.ic_overlay_pause else R.drawable.ic_overlay_play)
            views.setContentDescription(R.id.widget_toggle, context.getString(
                if (content.playing) R.string.widget_pause else R.string.widget_play))
            views.setImageViewBitmap(R.id.widget_cover, art.cover)
            val background = backgroundFor(context, manager, id, art)
            if (background == null) views.setImageViewResource(R.id.widget_background, R.drawable.widget_background)
            else views.setImageViewBitmap(R.id.widget_background, background)

            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), FLAGS)
            views.setOnClickPendingIntent(R.id.widget_cover, open)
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

        private fun artFor(context: Context, cover: Bitmap?): Art {
            art?.let { if (it.source === cover) return it }
            val thumb = if (cover != null) centerCrop(cover, COVER_PX) else appIcon(context, COVER_PX)
            return Art(cover, rounded(thumb, COVER_PX * COVER_RADIUS)).also { art = it }
        }

        /** Null without a cover: the layout's translucent shape is used instead. */
        private fun backgroundFor(context: Context, manager: AppWidgetManager, id: Int, art: Art): Bitmap? {
            val source = art.source ?: return null
            val density = context.resources.displayMetrics.density
            // Launchers report the portrait size as minWidth x maxHeight.
            val options = manager.getAppWidgetOptions(id)
            val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 250
            val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 72
            val width = (widthDp * density * BACKGROUND_SCALE).roundToInt().coerceIn(16, 720)
            val height = (heightDp * density * BACKGROUND_SCALE).roundToInt().coerceIn(16, 720)
            val key = width.toLong() shl 32 or height.toLong()
            return art.backgrounds.getOrPut(key) {
                blurredBackground(source, width, height, BACKGROUND_RADIUS_DP * density * BACKGROUND_SCALE)
            }
        }

        /**
         * The cover blurred into a soft colour field. Blurring happens at a quarter of the
         * output size, where it is cheap, and the result is smooth enough that scaling it up
         * shows no steps.
         */
        private fun blurredBackground(cover: Bitmap, width: Int, height: Int, radius: Float): Bitmap {
            // Sample the cover's center band at the widget's aspect ratio.
            val aspect = width.toFloat() / height
            val srcW: Int
            val srcH: Int
            if (cover.width.toFloat() / cover.height > aspect) {
                srcH = cover.height
                srcW = (cover.height * aspect).roundToInt().coerceIn(1, cover.width)
            } else {
                srcW = cover.width
                srcH = (cover.width / aspect).roundToInt().coerceIn(1, cover.height)
            }
            val left = (cover.width - srcW) / 2
            val top = (cover.height - srcH) / 2
            val smallW = max(8, width / 4)
            val smallH = max(8, height / 4)
            val small = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888)
            Canvas(small).drawBitmap(cover, Rect(left, top, left + srcW, top + srcH),
                Rect(0, 0, smallW, smallH), Paint(Paint.FILTER_BITMAP_FLAG))
            val pixels = IntArray(smallW * smallH)
            small.getPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
            // Three box passes approximate a Gaussian; the radius washes out all detail.
            val blurRadius = max(2, min(smallW, smallH) / 5)
            repeat(3) { boxBlur(pixels, smallW, smallH, blurRadius) }
            small.setPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
            val field = Bitmap.createScaledBitmap(small, width, height, true)
            Canvas(field).drawColor(SCRIM)
            return rounded(field, radius)
        }

        /** One horizontal and one vertical box blur, in place, clamping at the edges. */
        private fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int) {
            val line = IntArray(max(width, height))
            blurLines(pixels, line, count = height, length = width, step = 1, stride = width, radius)
            blurLines(pixels, line, count = width, length = height, step = width, stride = 1, radius)
        }

        private fun blurLines(pixels: IntArray, line: IntArray, count: Int, length: Int, step: Int, stride: Int, radius: Int) {
            val window = radius * 2 + 1
            for (n in 0 until count) {
                val base = n * stride
                for (i in 0 until length) line[i] = pixels[base + i * step]
                var r = 0
                var g = 0
                var b = 0
                for (k in -radius..radius) {
                    val c = line[k.coerceIn(0, length - 1)]
                    r += c shr 16 and 0xFF
                    g += c shr 8 and 0xFF
                    b += c and 0xFF
                }
                for (i in 0 until length) {
                    pixels[base + i * step] = (0xFF shl 24) or (r / window shl 16) or (g / window shl 8) or (b / window)
                    val out = line[(i - radius).coerceIn(0, length - 1)]
                    val into = line[(i + radius + 1).coerceIn(0, length - 1)]
                    r += (into shr 16 and 0xFF) - (out shr 16 and 0xFF)
                    g += (into shr 8 and 0xFF) - (out shr 8 and 0xFF)
                    b += (into and 0xFF) - (out and 0xFF)
                }
            }
        }

        private fun centerCrop(source: Bitmap, edge: Int): Bitmap {
            val side = min(source.width, source.height)
            val out = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            val left = (source.width - side) / 2
            val top = (source.height - side) / 2
            Canvas(out).drawBitmap(source, Rect(left, top, left + side, top + side),
                Rect(0, 0, edge, edge), Paint(Paint.FILTER_BITMAP_FLAG))
            return out
        }

        /** The launcher icon's own layers. An adaptive icon drawn whole in an ImageView gets
         *  the launcher's mask applied inconsistently (a dark ring on some ROMs). */
        private fun appIcon(context: Context, edge: Int): Bitmap {
            val out = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val icon = context.getDrawable(R.mipmap.ic_launcher)
            if (icon is AdaptiveIconDrawable) {
                // Layers are 108dp with the visible 72dp in the middle.
                val inset = edge / 4
                for (layer in listOfNotNull(icon.background, icon.foreground)) {
                    layer.setBounds(-inset, -inset, edge + inset, edge + inset)
                    layer.draw(canvas)
                }
            } else if (icon != null) {
                icon.setBounds(0, 0, edge, edge)
                icon.draw(canvas)
            }
            return out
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

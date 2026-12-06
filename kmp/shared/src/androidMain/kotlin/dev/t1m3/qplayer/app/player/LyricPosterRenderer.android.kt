package dev.t1m3.qplayer.app.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

actual fun renderLyricPosterPng(
    title: String,
    artist: String,
    lines: List<Pair<String, String>>,
    coverBytes: ByteArray?,
    seedArgb: Int,
    dark: Boolean,
): ByteArray? = runCatching {
    val palette = posterPalette(seedArgb, dark)
    val width = 1080
    val padX = 72
    val padTop = 84
    val padBottom = 72
    val contentW = width - padX * 2
    val coverSize = 168
    val headerGap = 32
    val textW = contentW - coverSize - headerGap

    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.textPrimary
        textSize = 40f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.textSecondary
        textSize = 28f
        typeface = Typeface.DEFAULT
    }
    val mainLyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.textPrimary
        textSize = 46f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val transLyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.textSecondary
        textSize = 30f
        typeface = Typeface.DEFAULT
    }
    val quotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.accent
        alpha = if (dark) 110 else 95
        textSize = 96f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.textMuted
        textSize = 24f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.08f
    }

    val titleLayout = buildLayout(title.ifBlank { "QPlayer" }, titlePaint, textW, maxLines = 2)
    val artistLayout = buildLayout(artist, artistPaint, textW, maxLines = 1)

    data class MeasuredLine(val main: StaticLayout, val trans: StaticLayout?)
    val measuredLines = lines.mapNotNull { (main, trans) ->
        val cleanMain = main.trim()
        if (cleanMain.isEmpty()) return@mapNotNull null
        val mainLayout = buildLayout(cleanMain, mainLyricPaint, contentW, lineMult = 1.32f)
        val cleanTrans = trans.trim()
        val transLayout = if (cleanTrans.isNotEmpty()) {
            buildLayout(cleanTrans, transLyricPaint, contentW, lineMult = 1.28f)
        } else null
        MeasuredLine(mainLayout, transLayout)
    }

    val headerH = max(coverSize, titleLayout.height + 12 + artistLayout.height)
    val quoteH = 56
    val lyricsBlockH = measuredLines.sumOf { item ->
        item.main.height + (item.trans?.let { 10 + it.height } ?: 0) + 36
    }.coerceAtLeast(120)
    val footerH = 68
    val rawHeight = padTop + headerH + 44 + 1 + 48 + quoteH + lyricsBlockH + 40 + 1 + footerH + padBottom
    val height = rawHeight.coerceIn(1280, 2600)

    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    // Background vertical gradient
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, width.toFloat() * 0.35f, height.toFloat(),
            palette.bgTop, palette.bgBottom, Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

    // Subtle inset border frame
    val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = palette.cardBorder
    }
    canvas.drawRoundRect(RectF(28f, 28f, width - 28f, height - 28f), 40f, 40f, framePaint)

    // Cover artwork
    val coverRect = RectF(
        padX.toFloat(),
        padTop.toFloat(),
        (padX + coverSize).toFloat(),
        (padTop + coverSize).toFloat(),
    )
    val coverBitmap = coverBytes?.takeIf { it.isNotEmpty() }?.let {
        BitmapFactory.decodeByteArray(it, 0, it.size)
    }
    val clipPath = Path().apply { addRoundRect(coverRect, 24f, 24f, Path.Direction.CW) }
    canvas.save()
    canvas.clipPath(clipPath)
    if (coverBitmap != null) {
        val side = min(coverBitmap.width, coverBitmap.height)
        val sx = (coverBitmap.width - side) / 2
        val sy = (coverBitmap.height - side) / 2
        val src = Rect(sx, sy, sx + side, sy + side)
        canvas.drawBitmap(coverBitmap, src, coverRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        coverBitmap.recycle()
    } else {
        val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.coverPlaceholder }
        canvas.drawRect(coverRect, placeholderPaint)
    }
    canvas.restore()
    canvas.drawRoundRect(coverRect, 24f, 24f, framePaint)

    // Header title & artist vertically centered beside cover
    val textBlockH = titleLayout.height + (if (artist.isNotBlank()) 12 + artistLayout.height else 0)
    val textX = (padX + coverSize + headerGap).toFloat()
    val textY = padTop + (headerH - textBlockH) / 2f
    canvas.save()
    canvas.translate(textX, textY)
    titleLayout.draw(canvas)
    if (artist.isNotBlank()) {
        canvas.translate(0f, titleLayout.height + 12f)
        artistLayout.draw(canvas)
    }
    canvas.restore()

    // Top divider
    var y = (padTop + headerH + 44).toFloat()
    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.divider
        strokeWidth = 2f
    }
    canvas.drawLine(padX.toFloat(), y, (width - padX).toFloat(), y, dividerPaint)

    // Vertically center the lyric block between top divider and footer divider
    val footerDividerY = (height - padBottom - footerH).toFloat()
    val availableH = (footerDividerY - (y + 36f)).coerceAtLeast(120f)
    val totalLyricsH = (quoteH + lyricsBlockH).toFloat()
    val startY = y + 36f + ((availableH - totalLyricsH) / 2f).coerceAtLeast(0f)

    // Opening decorative quote
    canvas.drawText("\u201C", padX.toFloat() - 6f, startY + 62f, quotePaint)

    var lyricY = startY + quoteH
    for (item in measuredLines) {
        if (lyricY + item.main.height > footerDividerY - 16f) break
        canvas.save()
        canvas.translate(padX.toFloat(), lyricY)
        item.main.draw(canvas)
        canvas.restore()
        lyricY += item.main.height
        val trans = item.trans
        if (trans != null && lyricY + 10f + trans.height <= footerDividerY - 12f) {
            lyricY += 10f
            canvas.save()
            canvas.translate(padX.toFloat(), lyricY)
            trans.draw(canvas)
            canvas.restore()
            lyricY += trans.height
        }
        lyricY += 36f
    }

    // Footer divider & watermark
    canvas.drawLine(padX.toFloat(), footerDividerY, (width - padX).toFloat(), footerDividerY, dividerPaint)
    val footerBaseline = footerDividerY + 46f
    canvas.drawText("QPLAYER", padX.toFloat(), footerBaseline, footerPaint)
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.accent
        alpha = if (dark) 160 else 140
    }
    canvas.drawCircle((width - padX - 8).toFloat(), footerBaseline - 8f, 7f, dotPaint)

    val out = ByteArrayOutputStream()
    val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    bitmap.recycle()
    if (ok) out.toByteArray() else null
}.getOrNull()

private fun buildLayout(
    text: String,
    paint: TextPaint,
    widthPx: Int,
    maxLines: Int = Int.MAX_VALUE,
    lineMult: Float = 1.2f,
): StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(1))
    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
    .setLineSpacing(0f, lineMult)
    .setIncludePad(false)
    .setMaxLines(maxLines)
    .setEllipsize(if (maxLines < Int.MAX_VALUE) TextUtils.TruncateAt.END else null)
    .build()

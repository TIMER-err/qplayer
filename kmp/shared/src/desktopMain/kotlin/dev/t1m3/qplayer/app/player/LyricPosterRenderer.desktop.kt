package dev.t1m3.qplayer.app.player

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle
import org.jetbrains.skia.paragraph.TextStyle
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
    val padX = 72f
    val padTop = 84f
    val padBottom = 72f
    val contentW = width - padX * 2f
    val coverSize = 168f
    val headerGap = 32f
    val textW = contentW - coverSize - headerGap

    val fontCollection = FontCollection().apply {
        setDefaultFontManager(FontMgr.default)
    }

    fun makeParagraph(
        text: String,
        size: Float,
        color: Int,
        bold: Boolean = false,
        maxLines: Int? = null,
        lineHeight: Float = 1.25f,
        letterSpacing: Float = 0f,
    ): Paragraph {
        val pStyle = ParagraphStyle().apply {
            if (maxLines != null) {
                this.maxLinesCount = maxLines
                this.ellipsis = "\u2026"
            }
        }
        val tStyle = TextStyle().apply {
            this.color = color
            this.fontSize = size
            this.fontStyle = if (bold) FontStyle.BOLD else FontStyle.NORMAL
            this.height = lineHeight
            if (letterSpacing != 0f) this.letterSpacing = letterSpacing
        }
        return ParagraphBuilder(pStyle, fontCollection).use { builder ->
            builder.pushStyle(tStyle)
            builder.addText(text)
            builder.popStyle()
            builder.build()
        }
    }

    val titleP = makeParagraph(title.ifBlank { "QPlayer" }, 40f, palette.textPrimary, bold = true, maxLines = 2, lineHeight = 1.2f).apply {
        layout(textW)
    }
    val artistP = if (artist.isNotBlank()) {
        makeParagraph(artist, 28f, palette.textSecondary, bold = false, maxLines = 1, lineHeight = 1.2f).apply {
            layout(textW)
        }
    } else null

    data class MeasuredLine(val main: Paragraph, val trans: Paragraph?)
    val measuredLines = lines.mapNotNull { (main, trans) ->
        val cleanMain = main.trim()
        if (cleanMain.isEmpty()) return@mapNotNull null
        val mainP = makeParagraph(cleanMain, 46f, palette.textPrimary, bold = true, lineHeight = 1.32f).apply {
            layout(contentW)
        }
        val cleanTrans = trans.trim()
        val transP = if (cleanTrans.isNotEmpty()) {
            makeParagraph(cleanTrans, 30f, palette.textSecondary, bold = false, lineHeight = 1.28f).apply {
                layout(contentW)
            }
        } else null
        MeasuredLine(mainP, transP)
    }

    val headerH = max(coverSize, titleP.height + (artistP?.let { 12f + it.height } ?: 0f))
    val quoteH = 56f
    val lyricsBlockH = measuredLines.fold(0f) { acc, item ->
        acc + item.main.height + (item.trans?.let { 10f + it.height } ?: 0f) + 36f
    }.coerceAtLeast(120f)
    val footerH = 68f
    val rawHeight = ceil(padTop + headerH + 44f + 1f + 48f + quoteH + lyricsBlockH + 40f + 1f + footerH + padBottom).toInt()
    val height = rawHeight.coerceIn(1280, 2600)

    val surface = Surface.makeRasterN32Premul(width, height)
    try {
        val canvas = surface.canvas

        // Background vertical gradient (banded for Skiko version independence)
        Paint().use { bgPaint ->
            bgPaint.isAntiAlias = false
            val steps = 64
            val stepH = height.toFloat() / steps
            for (i in 0 until steps) {
                val t = i.toFloat() / (steps - 1).coerceAtLeast(1)
                bgPaint.color = lerpArgb(palette.bgTop, palette.bgBottom, t)
                canvas.drawRect(Rect.makeXYWH(0f, i * stepH, width.toFloat(), stepH + 1f), bgPaint)
            }
        }

        // Subtle inset border frame
        Paint().use { framePaint ->
            framePaint.isAntiAlias = true
            framePaint.mode = PaintMode.STROKE
            framePaint.strokeWidth = 2f
            framePaint.color = palette.cardBorder
            canvas.drawRRect(RRect.makeLTRB(28f, 28f, width - 28f, height - 28f, 40f), framePaint)
        }

        // Cover artwork
        val coverRect = Rect.makeXYWH(padX, padTop, coverSize, coverSize)
        val coverRRect = RRect.makeLTRB(coverRect.left, coverRect.top, coverRect.right, coverRect.bottom, 24f)
        val coverImg = coverBytes?.takeIf { it.isNotEmpty() }?.let {
            runCatching { Image.makeFromEncoded(it) }.getOrNull()
        }
        canvas.save()
        canvas.clipRRect(coverRRect, antiAlias = true)
        if (coverImg != null) {
            try {
                val side = min(coverImg.width, coverImg.height).toFloat()
                val sx = (coverImg.width - side) / 2f
                val sy = (coverImg.height - side) / 2f
                val src = Rect.makeXYWH(sx, sy, side, side)
                canvas.drawImageRect(coverImg, src, coverRect, SamplingMode.LINEAR, null, true)
            } finally {
                coverImg.close()
            }
        } else {
            Paint().use { phPaint ->
                phPaint.isAntiAlias = true
                phPaint.color = palette.coverPlaceholder
                canvas.drawRect(coverRect, phPaint)
            }
        }
        canvas.restore()
        Paint().use { borderPaint ->
            borderPaint.isAntiAlias = true
            borderPaint.mode = PaintMode.STROKE
            borderPaint.strokeWidth = 2f
            borderPaint.color = palette.cardBorder
            canvas.drawRRect(coverRRect, borderPaint)
        }

        // Header title & artist
        val textBlockH = titleP.height + (artistP?.let { 12f + it.height } ?: 0f)
        val textX = padX + coverSize + headerGap
        val textY = padTop + (headerH - textBlockH) / 2f
        titleP.paint(canvas, textX, textY)
        artistP?.paint(canvas, textX, textY + titleP.height + 12f)

        // Top divider
        val topDividerY = padTop + headerH + 44f
        Paint().use { divPaint ->
            divPaint.isAntiAlias = true
            divPaint.color = palette.divider
            divPaint.strokeWidth = 2f
            canvas.drawLine(padX, topDividerY, width - padX, topDividerY, divPaint)

            val footerDividerY = height - padBottom - footerH
            val availableH = (footerDividerY - (topDividerY + 36f)).coerceAtLeast(120f)
            val totalLyricsH = quoteH + lyricsBlockH
            val startY = topDividerY + 36f + ((availableH - totalLyricsH) / 2f).coerceAtLeast(0f)

            // Opening quote mark
            val quoteAlpha = if (dark) 0x6E else 0x5F
            val quoteColor = (quoteAlpha shl 24) or (palette.accent and 0x00FFFFFF)
            val quoteP = makeParagraph("\u201C", 88f, quoteColor, bold = true, lineHeight = 1.0f).apply {
                layout(120f)
            }
            quoteP.paint(canvas, padX - 6f, startY - 14f)
            quoteP.close()

            var lyricY = startY + quoteH
            for (item in measuredLines) {
                if (lyricY + item.main.height > footerDividerY - 16f) break
                item.main.paint(canvas, padX, lyricY)
                lyricY += item.main.height
                val trans = item.trans
                if (trans != null && lyricY + 10f + trans.height <= footerDividerY - 12f) {
                    lyricY += 10f
                    trans.paint(canvas, padX, lyricY)
                    lyricY += trans.height
                }
                lyricY += 36f
            }

            // Footer divider & watermark
            canvas.drawLine(padX, footerDividerY, width - padX, footerDividerY, divPaint)
            val footerP = makeParagraph("QPLAYER", 24f, palette.textMuted, bold = true, lineHeight = 1.1f, letterSpacing = 2.0f).apply {
                layout(contentW)
            }
            footerP.paint(canvas, padX, footerDividerY + 22f)
            footerP.close()

            Paint().use { dotPaint ->
                dotPaint.isAntiAlias = true
                val dotAlpha = if (dark) 0xA0 else 0x8C
                dotPaint.color = (dotAlpha shl 24) or (palette.accent and 0x00FFFFFF)
                canvas.drawCircle(width - padX - 8f, footerDividerY + 36f, 7f, dotPaint)
            }
        }

        surface.makeImageSnapshot().use { img ->
            img.encodeToData(EncodedImageFormat.PNG)?.bytes
        }
    } finally {
        titleP.close()
        artistP?.close()
        for (item in measuredLines) {
            item.main.close()
            item.trans?.close()
        }
        surface.close()
    }
}.getOrNull()

private fun lerpArgb(a: Int, b: Int, t: Float): Int {
    val inv = 1f - t
    val r = (((a ushr 16) and 0xFF) * inv + ((b ushr 16) and 0xFF) * t).toInt().coerceIn(0, 255)
    val g = (((a ushr 8) and 0xFF) * inv + ((b ushr 8) and 0xFF) * t).toInt().coerceIn(0, 255)
    val bl = ((a and 0xFF) * inv + (b and 0xFF) * t).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
}

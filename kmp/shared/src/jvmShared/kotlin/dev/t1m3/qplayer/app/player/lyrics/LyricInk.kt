package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.bridge.LyricVocalChannel
import dev.t1m3.qplayer.app.lyrics.closeFluidShader
import dev.t1m3.qplayer.lyric.LyricHaloBlur
import dev.t1m3.qplayer.lyric.LyricMotion
import dev.t1m3.qplayer.lyric.LyricTextLayout
import dev.t1m3.qplayer.lyric.UnicodeBreaks
import java.util.LinkedHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.shader.isRuntimeShaderSupported
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/** One shaped lyric surface for the Android and desktop Compose hosts. All geometry is in pixels. */
internal class LyricInk(private val textMeasurer: TextMeasurer) : AutoCloseable {
    class Line internal constructor(val height: Float, val mainHeight: Float, internal val rows: Array<GlyphRow>)

    internal class GlyphRow(
        val text: TextLayoutResult,
        val origin: Offset,
        val inkTop: Float,
        val inkLeft: Float,
        val width: Float,
        val height: Float,
        val em: Float,
        val sidecar: Boolean,
        val pieces: Array<Piece>,
        val visualOrder: IntArray,
        val direction: Float,
        val timedPath: Path,
        val heldPath: Path?,
        val heldWords: Array<HeldWord>,
    ) {
        val lifts = FloatArray(pieces.size)
        val fills = FloatArray(pieces.size)
        val wordEdges = FloatArray(heldWords.size)
        val wordEnvelopes = FloatArray(heldWords.size)
        /** Per-piece afterglow strength this frame (newest sung word brightest). */
        val trails = FloatArray(pieces.size)
    }

    internal class Piece(
        val bounds: Rect,
        val head: Float,
        val tail: Float,
        val from: Float,
        val to: Float,
        val start: Long,
        val end: Long,
        val heldWord: Int,
    ) {
        var left = -1
        var right = -1
    }

    internal class HeldWord(val index: Int, val start: Long, val end: Long, val head: Float) {
        var left = head
        var right = head
    }

    private class Word(val start: Long, val end: Long)
    private class Note(val from: Int, val to: Int, val start: Long, val end: Long, val realEnd: Long) {
        var word: Word? = null
    }
    private class Slice(val line: Int, val left: Float, val right: Float, val rtl: Boolean)
    private class Wrapped(val text: TextLayoutResult, val offsets: IntArray? = null, val starts: IntArray? = null)
    private class Raster(val ink: ImageBitmap, val pad: Int, val withShadow: Boolean) {
        val size = IntSize(ink.width / TextureSamples, ink.height / TextureSamples)
        val offset = IntOffset(-pad, -pad)
        val depth = arrayOfNulls<ImageBitmap>(DepthSteps.size)
        var glow: ImageBitmap? = null
        private var inkTexture: Shader? = null
        var glowTexture: Shader? = null

        fun texture(): Shader = inkTexture ?: lyricTexture(ink).also { inkTexture = it }

        fun closeTextures() {
            inkTexture?.let(::closeFluidShader)
            glowTexture?.let(::closeFluidShader)
        }
        var bytes = ink.width.toLong() * ink.height * 4L
    }

    private val rasterizer = CanvasDrawScope()
    private val rasterCache = LinkedHashMap<GlyphRow, Raster>(32, 0.75f, true)
    private var cachedBytes = 0L
    private val layerPaint = Paint()
    private val featherBrush = Brush.horizontalGradient(listOf(Color.Transparent, Color.White), 0f, 1f)
    private val rasterShadow = Shadow(Color.Black.copy(alpha = .48f), Offset(0f, 2f), 2.2f)
    private val glowTint = ColorFilter.tint(Color.White, BlendMode.SrcIn)
    private val staticShadows = arrayOfNulls<Shadow>(256)
    private val rowShader = lazy(LazyThreadSafetyMode.NONE) {
        if (isRuntimeShaderSupported()) LyricRowShader() else null
    }

    fun prepareShader() { rowShader.value }

    override fun close() {
        for (raster in rasterCache.values) release(raster)
        rasterCache.clear()
        cachedBytes = 0L
        if (rowShader.isInitialized()) rowShader.value?.close()
    }

    suspend fun prewarm(row: GlyphRow, shadow: Boolean, glow: Boolean) {
        val needsGlow = glow && row.pieces.isNotEmpty()
        fun ready(raster: Raster?): Boolean = raster != null && raster.withShadow == shadow &&
            (!needsGlow || raster.glow != null)
        if (ready(rasterCache[row])) return
        val raster = withContext(Dispatchers.Default) {
            // TextLayoutResult's platform paint can be mutated while drawing.
            // Use a separate paragraph on the worker, not the one on screen.
            val input = row.text.layoutInput
            val copy = textMeasurer.measure(input.text, input.style, input.overflow, input.softWrap,
                input.maxLines, input.placeholders, input.constraints, input.layoutDirection,
                input.density, input.fontFamilyResolver, skipCache = true)
            val worker = CanvasDrawScope()
            rasterize(row, shadow, worker, copy).apply {
                if (needsGlow) this.glow = rasterizeGlow(row, this, worker, copy).also { bytes += bitmapBytes(it) }
            }
        }
        if (!ready(rasterCache[row])) cache(row, raster)
    }

    /** Closes a raster's GPU textures, first unbinding them from the row shader that may still hold them. */
    private fun release(raster: Raster) {
        if (rowShader.isInitialized()) rowShader.value?.unbindInputs()
        raster.closeTextures()
    }

    fun clearCache() {
        for (raster in rasterCache.values) release(raster)
        rasterCache.clear()
        cachedBytes = 0L
    }

    fun layout(
        row: LyricRow,
        width: Int,
        fontPx: Float,
        fontFamily: FontFamily,
        fontWeight: FontWeight,
        density: Density,
        showTranslation: Boolean,
        showRomaji: Boolean,
        linearLrc: Boolean,
        lineSpacing: Float = 2f,
        scaleEmphasis: Boolean = true,
        centered: Boolean = false,
        rhymeSpans: List<RhymeSpan> = emptyList(),
    ): Line {
        val background = row.channel.background
        val align = when (row.channel) {
            LyricVocalChannel.DUET_RIGHT, LyricVocalChannel.BACKGROUND_RIGHT -> 1f
            LyricVocalChannel.DUET_LEFT, LyricVocalChannel.BACKGROUND_LEFT -> 0f
            else -> if (centered) 0.5f else 0f
        }
        val em = (fontPx * if (background) 0.70f else 1f).coerceAtLeast(1f)
        val wrapWidth = (if (background || !scaleEmphasis) width else (width / 1.14f).toInt()).coerceAtLeast(1)
        val breaks = UnicodeBreaks.analyze(row.text)
        val wrapped = wrap(row.text, em, wrapWidth, fontFamily, fontWeight, density, breaks,
            tokenOffsets(row), mapOffsets = row.timed || linearLrc, rhymeSpans = if (background) emptyList() else rhymeSpans)
        val text = wrapped.text
        val edges = Array(text.lineCount) { inkBounds(text, it, trimLeading = true) }
        val pieces = Array(text.lineCount) { ArrayList<Piece>() }
        val words = Array(text.lineCount) { LinkedHashMap<Word, HeldWord>() }
        if (row.timed || linearLrc) {
            val notes = notes(row, breaks.graphemes)
            for (note in notes) {
                val slices = slices(text, edges, note, wrapped.offsets)
                var previousRow = -1
                var total = 0f
                var distance = 0f
                var startMs = note.start
                var endMs = note.end
                for (i in slices.indices) {
                    val slice = slices[i]
                    val r = slice.line
                    if (previousRow != r) {
                        previousRow = r
                        total = 0f
                        distance = 0f
                        var j = i
                        while (j < slices.size && slices[j].line == r) {
                            total += slices[j].right - slices[j].left
                            j++
                        }
                        // The reference assigns fragments of a wrapped timed token
                        // duration by source UTF-16 coverage, not visual advance.
                        val fragmentFrom = maxOf(note.from, wrapped.starts?.getOrNull(r) ?: note.from)
                        val fragmentTo = minOf(note.to, wrapped.starts?.getOrNull(r + 1) ?: note.to)
                        val durationPerUnit = (note.end - note.start) / (note.to - note.from).toDouble()
                        startMs = note.start + ((fragmentFrom - note.from) * durationPerUnit).roundToLong()
                        endMs = note.start + ((fragmentTo - note.from) * durationPerUnit).roundToLong()
                    }
                    val lineLeft = edges[r].left
                    val lineRight = edges[r].right
                    val from = distance / total
                    distance += slice.right - slice.left
                    val head = (if (slice.rtl) slice.right else slice.left) - lineLeft
                    val tail = (if (slice.rtl) slice.left else slice.right) - lineLeft
                    val word = note.word
                    val wordIndex = if (word == null) -1 else {
                        val rowWords = words[r]
                        val held = rowWords.getOrPut(word) { HeldWord(rowWords.size, word.start, word.end, head) }
                        held.left = minOf(held.left, head, tail)
                        held.right = maxOf(held.right, head, tail)
                        held.index
                    }
                    val edgePad = em * 0.24f + 3f
                    val verticalPad = em * 0.22f + 6f
                    val bounds = Rect(
                        slice.left - lineLeft - if (slice.left - lineLeft < 0.5f) edgePad else 0f,
                        -verticalPad,
                        slice.right - lineLeft + if (lineRight - slice.right < 0.5f) edgePad else 0f,
                        edges[r].height + verticalPad,
                    )
                    pieces[r].add(Piece(bounds, head, tail, from, distance / total, startMs, endMs, wordIndex))
                }
            }
        }

        val rows = ArrayList<GlyphRow>(text.lineCount + 2)
        val firstHeight = em * lineSpacing
        val mainHeight = firstHeight + em * (text.lineCount - 1)
        var blockWidth = 0f
        for (i in 0 until text.lineCount) {
            val top = firstHeight + i * em - edges[i].height - 4f
            val glyphWidth = edges[i].width
            blockWidth = maxOf(blockWidth, glyphWidth)
            rows.add(glyphRow(text, i, edges[i], ((width - glyphWidth) * align).coerceAtLeast(0f),
                top, em, false, pieces[i].toTypedArray(), words[i].values.toTypedArray()))
        }
        val romaji = showRomaji && row.romaji.isNotBlank()
        val translation = showTranslation && row.translation.isNotBlank()
        val sidecarGap = 4f * density.density
        var height = mainHeight
        if (romaji || translation) {
            height += if (text.lineCount > 1) 2f * sidecarGap else sidecarGap
        }
        val subEm = em * 0.5f
        fun append(sidecar: String) {
            val side = wrap(sidecar, subEm, wrapWidth, fontFamily, fontWeight, density).text
            val blockLeft = (width - blockWidth) * align
            for (i in 0 until side.lineCount) {
                val bounds = inkBounds(side, i, trimLeading = false)
                val drawnWidth = bounds.width
                val x = blockLeft + (blockWidth - drawnWidth) * align
                rows.add(glyphRow(side, i, bounds, x, height, subEm, true, emptyArray(), emptyArray()))
                height += maxOf(bounds.height, subEm * 1.1f)
            }
        }
        if (romaji) append(row.romaji)
        if (translation) append(row.translation)
        return Line(height, mainHeight, rows.toTypedArray())
    }

    fun draw(
        scope: DrawScope,
        line: Line,
        timeMs: Long,
        activeK: Float,
        alpha: Float,
        spring: Boolean,
        glow: Boolean,
        shadow: Boolean,
        blurPx: Float,
    ) {
        if (alpha <= 0f) return
        val emphasis = activeK.coerceIn(0f, 1f)
        for (row in line.rows) {
            if (row.width <= 0f || row.height <= 0f) continue
            scope.translate(row.origin.x, row.origin.y) {
                drawRow(row, timeMs, emphasis, alpha * if (row.sidecar) 0.75f else 1f, spring, glow, shadow, blurPx)
            }
        }
    }

    private fun DrawScope.drawRow(
        row: GlyphRow, time: Long, focus: Float, alpha: Float, spring: Boolean,
        glow: Boolean, shadow: Boolean, blurPx: Float,
    ) {
        val timed = row.pieces.isNotEmpty() && focus > .001f
        if (!timed && blurPx < 1f) {
            val pad = row.em * .5f
            clipRect(-pad, 0f, row.width + pad, row.height) {
                drawText(row.text, color = if (row.sidecar) Color(0xFFE6E6E6) else Color.White,
                    topLeft = Offset(-row.inkLeft, -row.inkTop), alpha = alpha,
                    shadow = if (shadow) staticShadow(alpha) else null)
            }
            return
        }
        val raster = rasterCache[row]?.takeIf { it.withShadow == shadow }
            ?: rasterize(row, shadow).also { cache(row, it) }
        val ink = depthInk(row, raster, blurPx)
        if (!timed) {
            drawInk(raster, ink, alpha)
            return
        }

        var needsGlow = false
        for (i in row.heldWords.indices) {
            val word = row.heldWords[i]
            row.wordEdges[i] = word.head
            val envelope = if (glow) focus * LyricMotion.ribbonEnvelope(time, word.start, word.end) else 0f
            row.wordEnvelopes[i] = envelope
            needsGlow = needsGlow || envelope > .001f
        }
        val feather = maxOf(10f * row.text.layoutInput.density.density, row.em * .4f)
        var edge = if (row.direction > 0f) -feather * .5f else row.width + feather * .5f
        for (i in row.pieces.indices) {
            val piece = row.pieces[i]
            val fill = ((progress(time, piece.start, piece.end) - piece.from) / (piece.to - piece.from)).coerceIn(0f, 1f)
            row.fills[i] = fill
            row.lifts[i] = -row.em * 0.05f * focus * rise(time, piece, spring)
            val trail = if (glow) focus * trailEnvelope(time, piece.start, piece.end) else 0f
            row.trails[i] = trail
            needsGlow = needsGlow || trail > .003f
            if (fill > 0f && piece.heldWord >= 0) row.wordEdges[piece.heldWord] = lerp(piece.head, piece.tail, fill)
            if (fill > 0f) {
                val from = piece.head - if (i == 0) row.direction * feather * .5f else 0f
                val to = piece.tail + if (i == row.pieces.lastIndex) row.direction * feather * .5f else 0f
                val candidate = lerp(from, to, fill)
                edge = if (row.direction > 0f) maxOf(edge, candidate) else minOf(edge, candidate)
            }
        }

        val dark = 1f - .64f * focus
        val halo = if (needsGlow) raster.glow ?: rasterizeGlow(row, raster).also {
            raster.glow = it
            retainEffect(row, raster, it)
        } else null
        val shader = rowShader.value
        if (shader != null && blurPx < 1f && rasterCache[row] === raster) {
            val haloTexture = halo?.let { raster.glowTexture ?: lyricTexture(it).also { tex -> raster.glowTexture = tex } }
            shader.draw(drawContext.canvas, row, raster.texture(), haloTexture, raster.pad.toFloat(),
                raster.size.width.toFloat(), raster.size.height.toFloat(), TextureSamples.toFloat(),
                GlowSamples, edge, feather, dark, alpha)
            return
        }

        // Pre-AGSL Android still sweeps once across the complete shaped line.
        val canvas = drawContext.canvas
        val leftEdge = -raster.pad.toFloat()
        val rightEdge = raster.size.width + leftEdge
        val bottom = raster.size.height + leftEdge
        layerPaint.alpha = alpha
        canvas.saveLayer(Rect(leftEdge, leftEdge, rightEdge, bottom), layerPaint)
        try {
            clipPath(row.timedPath, ClipOp.Difference) { drawInk(raster, ink, 1f) }
            drawFallbackPieces(row, raster, ink, halo)
            val origin = edge - row.direction * feather * .5f
            val a = (leftEdge - origin) / (feather * row.direction)
            val b = (rightEdge - origin) / (feather * row.direction)
            translate(left = origin) {
                scale(feather * row.direction, 1f, Offset.Zero) {
                    drawRect(featherBrush, Offset(minOf(a, b), leftEdge), Size(abs(b - a), raster.size.height.toFloat()),
                        alpha = 1f - dark, blendMode = BlendMode.DstOut)
                }
            }
        } finally {
            canvas.restore()
        }
    }

    private fun DrawScope.drawFallbackPieces(row: GlyphRow, raster: Raster, ink: ImageBitmap, halo: ImageBitmap?) {
        for (i in row.pieces.indices) {
            val piece = row.pieces[i]
            val fill = row.fills[i]
            val lift = row.lifts[i]
            val leftLift = if (piece.left < 0) lift else (lift + row.lifts[piece.left]) * 0.5f
            val rightLift = if (piece.right < 0) lift else (lift + row.lifts[piece.right]) * 0.5f
            val word = row.heldWords.getOrNull(piece.heldWord)
            val envelope = if (word == null) 0f else row.wordEnvelopes[piece.heldWord]
            val crest = if (word == null) 0f else row.wordEdges[piece.heldWord]
            val halfWidth = if (word == null) 1f else ((word.right - word.left) * 0.5f).coerceIn(0.55f * row.em, 2.2f * row.em)
            val pulse = envelope * row.em * 0.055f
            val trail = row.trails[i]
            if (halo != null && trail > .003f) {
                // Afterglow of a sung word, fading behind the newest one.
                val bleed = 0.36f * row.em
                val b = piece.bounds
                clipRect(b.left - bleed, -bleed, b.right + bleed, row.height + bleed) {
                    translate(top = lift) { drawInk(raster, halo, TrailGlow * trail, glowTint) }
                }
            }
            if (word != null && halo != null && envelope > .001f && fill > 0f) {
                val bleed = 0.36f * row.em
                val edge = lerp(piece.head, piece.tail, fill)
                val rtl = piece.head > piece.tail
                val left = if (rtl) edge - bleed else piece.bounds.left - bleed
                val right = if (rtl) piece.bounds.right + bleed else edge + bleed
                clipRect(left, -bleed, right, row.height + bleed) {
                    translate(top = lift - pulse) { drawInk(raster, halo, .55f * envelope, glowTint) }
                }
            }

            drawLifted(row, piece, raster, ink, 1f, lift, leftLift, rightLift, crest, halfWidth, pulse)
        }
    }

    private fun DrawScope.drawLifted(
        row: GlyphRow, piece: Piece, raster: Raster, ink: ImageBitmap, alpha: Float,
        lift: Float, leftLift: Float, rightLift: Float, crest: Float, halfWidth: Float, pulse: Float,
    ) {
        val b = piece.bounds
        if (pulse < 0.01f && abs(lift - leftLift) < 0.01f && abs(lift - rightLift) < 0.01f) {
            translate(top = lift) { clipRect(b.left, b.top, b.right, b.bottom) { drawInk(raster, ink, alpha) } }
            return
        }
        // Narrow cached-source strips approximate the reference displacement field. The
        // boundary blend and ribbon bend the existing glyphs instead of re-shaping words.
        val blend = minOf(row.em * 0.09f, b.width * 0.5f)
        val strips = ceil(b.width / maxOf(4f, row.em * .20f)).toInt().coerceIn(2, 6)
        val step = b.width / strips
        for (i in 0 until strips) {
            val left = b.left + i * step
            val right = if (i + 1 == strips) b.right else left + step
            val x = (left + right) * 0.5f
            val y = when {
                x - b.left < blend -> lerp(leftLift, lift, smooth((x - b.left) / blend))
                b.right - x < blend -> lerp(rightLift, lift, smooth((b.right - x) / blend))
                else -> lift
            } - pulse * (1f - smooth(abs(x - crest) / halfWidth))
            translate(top = y) { clipRect(left, b.top, right, b.bottom) { drawInk(raster, ink, alpha) } }
        }
    }

    private fun wrap(
        source: String,
        em: Float,
        width: Int,
        family: FontFamily,
        weight: FontWeight,
        density: Density,
        breaks: UnicodeBreaks.Analysis = UnicodeBreaks.analyze(source),
        tokenOffsets: IntArray? = null,
        mapOffsets: Boolean = false,
        rhymeSpans: List<RhymeSpan> = emptyList(),
    ): Wrapped {
        val style = TextStyle(
            fontSize = with(density) { em.toSp() }, fontFamily = family, fontWeight = weight,
            textAlign = TextAlign.Left, textMotion = TextMotion.Animated,
        )
        val boldWeight = if (weight.weight >= FontWeight.Bold.weight) FontWeight.Black else FontWeight.ExtraBold
        fun buildStyled(value: String, map: IntArray?): AnnotatedString {
            if (rhymeSpans.isEmpty()) return AnnotatedString(value)
            return buildAnnotatedString {
                append(value)
                for (sp in rhymeSpans) {
                    val s = if (map != null && sp.startChar in map.indices) map[sp.startChar] else sp.startChar
                    val e = if (map != null && sp.endChar in map.indices) map[sp.endChar] else sp.endChar
                    val cs = s.coerceIn(0, value.length)
                    val ce = e.coerceIn(cs, value.length)
                    if (ce > cs) addStyle(SpanStyle(fontWeight = boldWeight), cs, ce)
                }
            }
        }
        fun measure(value: String, map: IntArray? = null) = textMeasurer.measure(
            buildStyled(value, map), style, softWrap = false,
            layoutDirection = LayoutDirection.Ltr, density = density, skipCache = true,
        )

        val measured = measure(source, null)
        val hasHardBreaks = breaks.mandatory.any { it }
        if (measured.lineCount == 1 && measured.getLineRight(0) - measured.getLineLeft(0) <= width + 0.5f &&
            !hasHardBreaks) return Wrapped(measured)

        // Take widths from the shaped run, not separately shaped syllables. Unicode
        // break selection is the same one used by the native reference renderer.
        val graphemes = breaks.graphemes
        val widths = FloatArray(graphemes.size - 1)
        for (i in widths.indices) {
            val start = graphemes[i]
            val end = LyricTextLayout.visibleRowEnd(source, start, graphemes[i + 1])
            var left = Float.POSITIVE_INFINITY
            var right = Float.NEGATIVE_INFINITY
            for (offset in start until end) {
                val box = measured.getBoundingBox(offset)
                if (box.width > 0f) {
                    left = minOf(left, box.left)
                    right = maxOf(right, box.right)
                }
            }
            if (right > left) widths[i] = right - left
        }
        val starts = if (tokenOffsets == null) LyricTextLayout.wrapTextStarts(breaks, widths, width.toFloat())
        else LyricTextLayout.wrapTimedTextStarts(breaks, tokenOffsets, widths, width.toFloat())
        if (starts.size <= 2 && !hasHardBreaks) return Wrapped(measured)

        // Re-shape at selected line boundaries (as the reference renderer does).
        // Keep a UTF-16 source map for timings; inserted breaks never become notes.
        val text = StringBuilder(source.length + starts.size)
        val needOffsets = mapOffsets || rhymeSpans.isNotEmpty()
        val offsets = if (needOffsets) IntArray(source.length + 1) else null
        for (i in 0 until starts.lastIndex) {
            val start = starts[i]
            val end = starts[i + 1]
            val visibleEnd = LyricTextLayout.visibleRowEnd(source, start, end)
            val base = text.length
            if (offsets != null) {
                for (offset in start until end) offsets[offset] = base + minOf(offset, visibleEnd) - start
            }
            text.append(source, start, visibleEnd)
            if (i + 1 < starts.lastIndex) text.append('\n')
        }
        if (offsets != null) offsets[source.length] = text.length
        return Wrapped(measure(text.toString(), offsets), if (mapOffsets) offsets else null, if (mapOffsets) starts else null)
    }

    private fun tokenOffsets(row: LyricRow): IntArray? {
        if (row.syllables.isEmpty()) return null
        val offsets = IntArray(row.syllables.size + 1)
        for (i in row.syllables.indices) {
            val value = row.syllables[i].text
            if (!row.text.startsWith(value, offsets[i])) return null
            offsets[i + 1] = offsets[i] + value.length
        }
        return offsets.takeIf { it.last() == row.text.length }
    }

    private fun inkBounds(text: TextLayoutResult, line: Int, trimLeading: Boolean): Rect {
        var left = text.getLineLeft(line)
        var right = text.getLineRight(line)
        if (trimLeading) {
            val source = text.layoutInput.text.text
            val end = text.getLineEnd(line, visibleEnd = true)
            var index = text.getLineStart(line)
            while (index < end && source[index].isWhitespace()) {
                val space = text.getBoundingBox(index++)
                if (space.width <= 0f) continue
                if (abs(space.left - left) < 1f) left = space.right.coerceIn(left, right)
                else if (abs(space.right - right) < 1f) right = space.left.coerceIn(left, right)
            }
        }
        return Rect(left, text.getLineTop(line), right, text.getLineBottom(line))
    }

    private fun glyphRow(
        text: TextLayoutResult, line: Int, bounds: Rect, x: Float, top: Float, em: Float, sidecar: Boolean,
        pieces: Array<Piece>, words: Array<HeldWord>,
    ): GlyphRow {
        val path = Path()
        val held = if (words.isEmpty()) null else Path()
        for (piece in pieces) {
            path.addRect(piece.bounds)
            if (piece.heldWord >= 0) held?.addRect(piece.bounds)
        }
        return GlyphRow(text, Offset(x, top),
            bounds.top, bounds.left, bounds.width, bounds.height, em, sidecar, pieces,
            linkNeighbors(pieces), if (text.getParagraphDirection(text.getLineStart(line)) == ResolvedTextDirection.Rtl) -1f else 1f,
            path, held, words)
    }

    private fun notes(row: LyricRow, graphemes: IntArray): List<Note> {
        val text = row.text
        fun followingBoundary(offset: Int): Int {
            val match = graphemes.binarySearch(offset)
            return graphemes[if (match >= 0) match else -match - 1]
        }
        val result = ArrayList<Note>(row.syllables.size)
        var cursor = 0
        var covered = 0
        for (i in row.syllables.indices) {
            val syllable = row.syllables[i]
            if (syllable.text.isEmpty()) continue
            val offset = text.indexOf(syllable.text, cursor)
            if (offset < 0) continue
            cursor = offset + syllable.text.length
            val from = maxOf(covered, followingBoundary(offset))
            val to = followingBoundary(cursor)
            if (from >= to) continue
            val realEnd = syllable.startMs + syllable.durationMs.coerceAtLeast(0L)
            val end = if (syllable.durationMs > 0L) realEnd else row.syllables.getOrNull(i + 1)?.startMs ?: realEnd
            result.add(Note(from, to, syllable.startMs, maxOf(syllable.startMs, end), realEnd))
            covered = to
        }
        if (!row.timed) return result
        var first = 0
        for ((start, end) in LyricTextLayout.displayWordRanges(text)) {
            while (first < result.size && result[first].to <= start) first++
            var last = first
            while (last < result.size && result[last].from < end) last++
            if (first < last) {
                val wordStart = result[first].start
                val wordEnd = result[last - 1].realEnd
                if (wordEnd - wordStart >= LyricMotion.RIBBON_MIN_MS) {
                    val word = Word(wordStart, wordEnd)
                    for (i in first until last) {
                        val previous = result[i].word
                        if (previous == null || previous.end - previous.start < wordEnd - wordStart) result[i].word = word
                    }
                }
            }
        }
        return result
    }

    private fun slices(text: TextLayoutResult, edges: Array<Rect>, note: Note, offsets: IntArray?): List<Slice> {
        val from = offsets?.get(note.from) ?: note.from
        val to = offsets?.get(note.to) ?: note.to
        if (from >= to) return emptyList()
        val output = ArrayList<Slice>(1)
        val last = text.getLineForOffset(to - 1)
        for (line in text.getLineForOffset(from)..last) {
            val min = edges[line].left
            val max = edges[line].right
            if (max <= min) continue
            val end = minOf(to, text.getLineEnd(line, visibleEnd = true))
            var start = maxOf(from, text.getLineStart(line))
            while (start < end) {
                val direction = text.getBidiRunDirection(start)
                var limit = start
                var left = max
                var right = min
                do {
                    val box = text.getBoundingBox(limit++)
                    if (box.width > 0f) {
                        left = minOf(left, box.left.coerceIn(min, max))
                        right = maxOf(right, box.right.coerceIn(min, max))
                    }
                } while (limit < end && text.getBidiRunDirection(limit) == direction)
                if (left < right) output.add(Slice(line, left, right, direction == ResolvedTextDirection.Rtl))
                start = limit
            }
        }
        return output
    }

    private fun linkNeighbors(pieces: Array<Piece>): IntArray {
        val visual = pieces.indices.sortedBy { pieces[it].bounds.left }.toIntArray()
        for (i in 1 until visual.size) {
            val left = visual[i - 1]
            val right = visual[i]
            if (abs(pieces[left].bounds.right - pieces[right].bounds.left) < 0.75f) {
                pieces[left].right = right
                pieces[right].left = left
            }
        }
        return visual
    }

    private fun rasterize(
        row: GlyphRow,
        withShadow: Boolean,
        renderer: CanvasDrawScope = rasterizer,
        shaped: TextLayoutResult = row.text,
    ): Raster {
        val minimumPad = 8f * row.text.layoutInput.density.density
        val pad = ceil(maxOf(minimumPad, row.em * .5f)).toInt()
        val width = ceil(row.width).toInt() + pad * 2
        val height = ceil(row.height).toInt() + pad * 2
        // Keep 2× ink even on wide rows; only the blurred halo is downsampled.
        val image = ImageBitmap(width * TextureSamples, height * TextureSamples)
        val raster = Raster(image, pad, withShadow)
        render(row, image, renderer) {
            scale(TextureSamples.toFloat(), TextureSamples.toFloat(), Offset.Zero) {
                translate(pad.toFloat(), pad.toFloat()) {
                    drawGlyphRow(row, shaped, pad.toFloat(), if (withShadow) rasterShadow else null)
                }
            }
        }
        return raster
    }

    private fun DrawScope.drawGlyphRow(row: GlyphRow, shaped: TextLayoutResult, pad: Float, shadow: Shadow?) {
        clipRect(-pad, 0f, row.width + pad, row.height) {
            drawText(shaped, color = if (row.sidecar) Color(0xFFE6E6E6) else Color.White,
                topLeft = Offset(-row.inkLeft, -row.inkTop), shadow = shadow)
        }
    }

    private fun rasterizeGlow(
        row: GlyphRow, raster: Raster, renderer: CanvasDrawScope = rasterizer, shaped: TextLayoutResult = row.text,
    ): ImageBitmap {
        val mask = ImageBitmap((raster.size.width + 1) / 2, (raster.size.height + 1) / 2)
        val pad = raster.pad.toFloat()
        render(row, mask, renderer) {
            scale(GlowSamples, GlowSamples, Offset.Zero) {
                translate(pad, pad) {
                    clipPath(row.timedPath) { drawGlyphRow(row, shaped, pad, null) }
                }
            }
        }
        val pixels = IntArray(mask.width * mask.height)
        mask.readPixels(pixels)
        LyricHaloBlur.blur(pixels, mask.width, mask.height, row.em * .12f * GlowSamples)
        writeLyricHaloPixels(mask, pixels)
        return mask
    }

    private fun cache(row: GlyphRow, raster: Raster) {
        if (raster.bytes > CacheBytes) return
        rasterCache.put(row, raster)?.let { previous ->
            cachedBytes -= previous.bytes
            release(previous)
        }
        cachedBytes += raster.bytes
        trimCache()
    }

    private fun retainEffect(row: GlyphRow, raster: Raster, effect: ImageBitmap) {
        val bytes = bitmapBytes(effect)
        raster.bytes += bytes
        if (rasterCache[row] === raster) {
            cachedBytes += bytes
            trimCache()
        }
    }

    private fun trimCache() {
        if (cachedBytes <= CacheBytes) return
        val iterator = rasterCache.values.iterator()
        while (cachedBytes > CacheBytes && iterator.hasNext()) {
            val evicted = iterator.next()
            cachedBytes -= evicted.bytes
            release(evicted)
            iterator.remove()
        }
    }

    private fun DrawScope.drawInk(raster: Raster, image: ImageBitmap, alpha: Float, tint: ColorFilter? = null) {
        drawImage(image, dstOffset = raster.offset, dstSize = raster.size, alpha = alpha, colorFilter = tint)
    }

    private fun depthInk(row: GlyphRow, raster: Raster, blurPx: Float): ImageBitmap {
        var level = 0
        while (level < DepthSteps.lastIndex && blurPx >= (DepthSteps[level] + DepthSteps[level + 1]) * .5f) level++
        if (level == 0) return raster.ink
        return raster.depth[level] ?: run {
            val radius = DepthSteps[level]
            blur(row, raster.ink, radius * TextureSamples, maxOf(2, (radius * .5f).roundToInt()) * TextureSamples)
                .also { raster.depth[level] = it; retainEffect(row, raster, it) }
        }
    }

    /** Premultiplied separable blur. Software bitmap targets make it available below Android API 31. */
    private fun blur(
        row: GlyphRow, image: ImageBitmap, radius: Float, downsample: Int, renderer: CanvasDrawScope = rasterizer,
    ): ImageBitmap {
        val width = (image.width + downsample - 1) / downsample
        val height = (image.height + downsample - 1) / downsample
        val size = IntSize(width, height)
        val sample = ImageBitmap(width, height)
        render(row, sample, renderer) { drawImage(image, dstSize = size) }
        val horizontal = ImageBitmap(width, height)
        val result = ImageBitmap(width, height)
        val step = radius / downsample * 0.65f
        render(row, horizontal, renderer) {
            for (i in BlurWeights.indices) {
                translate(left = (i - 2) * step) { drawImage(sample, alpha = BlurWeights[i], blendMode = BlendMode.Plus) }
            }
        }
        render(row, result, renderer) {
            for (i in BlurWeights.indices) {
                translate(top = (i - 2) * step) { drawImage(horizontal, alpha = BlurWeights[i], blendMode = BlendMode.Plus) }
            }
        }
        return result
    }

    private fun render(row: GlyphRow, image: ImageBitmap, renderer: CanvasDrawScope, block: DrawScope.() -> Unit) {
        renderer.draw(row.text.layoutInput.density, LayoutDirection.Ltr, Canvas(image),
            Size(image.width.toFloat(), image.height.toFloat()), block = block)
    }

    private fun progress(now: Long, start: Long, end: Long): Float = when {
        now < start -> 0f
        now >= end -> 1f
        else -> (now - start) / (end - start).toFloat()
    }

    private fun rise(now: Long, piece: Piece, spring: Boolean): Float {
        if (now <= piece.start) return 0f
        val elapsed = now - piece.start
        if (spring) {
            if (elapsed >= 2_500L) return 1f
            val seconds = elapsed / 1000.0
            val phase = seconds * 1.322876
            return (1.0 - exp(-3.5 * seconds) * (cos(phase) + 3.5 / 1.322876 * sin(phase))).toFloat().coerceAtLeast(0f)
        }
        val inverse = 1f - (elapsed / maxOf(1_000L, piece.end - piece.start).toFloat()).coerceAtMost(1f)
        return 1f - inverse * inverse * inverse
    }

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, k: Float): Float = a + (b - a) * k

    private fun bitmapBytes(image: ImageBitmap): Long = image.width.toLong() * image.height * 4L

    private fun staticShadow(alpha: Float): Shadow {
        val step = (alpha * 255f).roundToInt().coerceIn(0, 255)
        return staticShadows[step] ?: Shadow(Color.Black.copy(alpha = .48f * step / 255f),
            Offset(0f, 2f), 2.2f).also { staticShadows[step] = it }
    }

    private companion object {
        const val CacheBytes = 24L * 1024 * 1024
        const val TextureSamples = 2
        val DepthSteps = floatArrayOf(0f, 2f, 4f, 6f, 9f, 13f, 19f, 27f)
        val BlurWeights = floatArrayOf(14f / 255f, 62f / 255f, 103f / 255f, 62f / 255f, 14f / 255f)
    }
}

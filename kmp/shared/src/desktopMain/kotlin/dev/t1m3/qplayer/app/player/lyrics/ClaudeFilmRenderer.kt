package dev.t1m3.qplayer.app.player.lyrics

import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle
import org.jetbrains.skia.paragraph.RectHeightMode
import org.jetbrains.skia.paragraph.RectWidthMode
import org.jetbrains.skia.paragraph.TextStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val CLAUDE_BG_SETTING_KEY = "claudeLyricBg"

internal enum class ClaudePaperTheme(
    val paperArgb: Int,
    val inkArgb: Int,
    val light: Boolean,
    val transparentPaper: Boolean = false,
) {
    /** 深墨绿（Anthropic 宣传片默认深色底） */
    Green(0xFF192722.toInt(), 0xFFFFFAF3.toInt(), false),
    /** Claude 暖纸黄（宣传片米纸底） */
    Parchment(0xFFEEE9DC.toInt(), 0xFF262420.toInt(), true),
    /** 暖陶黑（Claude 暗色主题底） */
    Charcoal(0xFF1F1E1B.toInt(), 0xFFF1EEE5.toInt(), false),
    /** 象牙白（Claude 浅色主题底） */
    Ivory(0xFFFAF9F5.toInt(), 0xFF141413.toInt(), true),
    /** 居中放大动态/静态封面 + 左右无缝镜像渐进模糊 + 整体柔焦底图 */
    MirrorCover(0x00000000, 0xFFFFFAF3.toInt(), false, transparentPaper = true),
    /** 播放页同款动态流光背景 */
    Fluid(0x00000000, 0xFFFFFAF3.toInt(), false, transparentPaper = true);

    companion object {
        fun fromIndex(index: Int): ClaudePaperTheme =
            entries.getOrElse(index) { Green }
    }
}

internal const val CLAUDE_DARK_PAPER = 0xFF192722.toInt()
internal const val CLAUDE_DARK_INK = 0xFFFFFAF3.toInt()
internal const val CLAUDE_LIGHT_PAPER = 0xFFEEE9DC.toInt()
internal const val CLAUDE_LIGHT_INK = 0xFF262420.toInt()

private const val STAGE_W = 1280f
private const val STAGE_H = 720f
private const val EXPOSURE_W = 800
private const val EXPOSURE_H = 450

// 散字归位、由虚入实、同行逐词渐现使用高步进以获得 60fps 流畅观感。
private const val SMOOTH_STEPS = 96

private val SERIF_FAMILIES = arrayOf(
    "Georgia", "Times New Roman", "Noto Serif SC", "Noto Serif CJK SC",
    "Source Han Serif SC", "Source Han Serif CN", "Songti SC", "STSong",
    "SimSun", "NSimSun", "Microsoft YaHei", "serif",
)
private val MONO_FAMILIES = arrayOf(
    "Consolas", "Courier New", "Noto Sans Mono CJK SC", "Noto Sans SC",
    "Microsoft YaHei", "monospace",
)

private val coupletLeadingWordRegex = Regex("""^\s*\S+\s+(?=\S)""")

private val uniqueStartFrames: Map<CaptionEffect, IntArray> = mapOf(
    CaptionEffect.Center to intArrayOf(0, 13, 21, 38),
    CaptionEffect.Grow to intArrayOf(0, 7, 15, 24, 32),
    CaptionEffect.Relay to intArrayOf(0, 17, 35),
    CaptionEffect.Heavy to intArrayOf(0, 10, 18, 25, 37),
)

private enum class FaceKind { Serif, Mono }

private data class StampKey(val text: String, val face: FaceKind, val weight: Int, val detail: Int)

private class GlyphStamp(
    val alpha: ByteArray,
    val w: Int,
    val h: Int,
    val px: Float,
    val pad: Int,
    val top: Int,
    val bottom: Int,
) {
    var distance: FloatArray? = null
}

private data class MaskKey(
    val text: String,
    val face: FaceKind,
    val weight: Int,
    val detail: Int,
    val color: Int,
    val style: FilmStyle,
)

private data class MeasureKey(val text: String, val face: FaceKind, val weight: Int, val sizeMilli: Int)

/**
 * 复刻参考包 render/film-type.js + render/renderer.js 的 Skia 渲染引擎，
 * 支持用户固定背景色与高流畅度散字归位。
 */
internal class ClaudeFilmRenderer(private val multiplier: Float = 1f) : AutoCloseable {
    private val fontCollection = FontCollection().apply {
        setDefaultFontManager(FontMgr.default)
    }
    private val exposureSurface: Surface = Surface.makeRaster(
        ImageInfo(EXPOSURE_W, EXPOSURE_H, ColorType.RGBA_8888, ColorAlphaType.PREMUL),
    )

    private val stampCache = object : LinkedHashMap<StampKey, GlyphStamp>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<StampKey, GlyphStamp>): Boolean = size > 32
    }
    private val widthCache = object : LinkedHashMap<MeasureKey, Float>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MeasureKey, Float>): Boolean = size > 512
    }

    private var previousMaskKey: MaskKey? = null
    private var previousImage: Image? = null
    private var rgbaScratch = ByteArray(0)

    // 当前帧押韵上下文（由 drawStage 设置并在 finally 清空，供全部特效的公共文字原语统一读取）
    private var frameCueText: String = ""
    private var frameRhymeSpans: List<RhymeSpan> = emptyList()
    private var frameLight: Boolean = false
    private var frameInk: Int = 0
    private var frameProgress: Float = 0f
    private var activeGlyphRhyme: RhymeSpan? = null
    private var colXScratch = FloatArray(0)
    private var colYScratch = FloatArray(0)

    private fun effectStepCount(effect: CaptionEffect, hasRhymes: Boolean = false, hasTimedParts: Boolean = false): Int {
        val base = when (effect) {
            CaptionEffect.Gather,
            CaptionEffect.Resolve,
            CaptionEffect.WordBuild,
            CaptionEffect.RhymeCadence,
            -> SMOOTH_STEPS
            CaptionEffect.AnchorEcho -> 180
            else -> if (hasTimedParts) SMOOTH_STEPS else effect.frameCount
        }
        return if (hasRhymes) max(base, 48) else base
    }

    /** 缓存键使用的离散步进：平滑类动效与带真实逐词时间轴的动效采用高帧率步进，确保与 AM 逐词进度严格同步。 */
    fun frameStep(cue: CaptionCue, progress: Float): Int {
        val steps = effectStepCount(cue.effect, cue.rhymeSpans.isNotEmpty(), !cue.partStartFracs.isNullOrEmpty())
        return floor(progress.coerceIn(0f, 1f) * steps + 0.00001f).toInt().coerceIn(0, steps - 1)
    }

    fun renderFrame(
        canvas: Canvas,
        cue: CaptionCue,
        step: Int,
        viewportWidth: Float,
        viewportHeight: Float,
        theme: ClaudePaperTheme = ClaudePaperTheme.Green,
    ) {
        val steps = effectStepCount(cue.effect, cue.rhymeSpans.isNotEmpty(), !cue.partStartFracs.isNullOrEmpty())
        val clampedStep = step.coerceIn(0, steps - 1)
        val p = clampedStep.toFloat() / steps.toFloat()
        val f = floor(p * cue.effect.frameCount + 0.00001f).toInt().coerceIn(0, cue.effect.frameCount - 1)

        if (theme.transparentPaper) {
            canvas.clear(0)
        } else {
            Paint().use { bg ->
                bg.color = theme.paperArgb
                canvas.drawRect(Rect.makeWH(viewportWidth, viewportHeight), bg)
            }
        }
        val raw = cue.text
        if (raw.isBlank() || viewportWidth <= 0f || viewportHeight <= 0f) return

        val scale = min(viewportWidth / STAGE_W, viewportHeight / STAGE_H)
        val ox = (viewportWidth - STAGE_W * scale) * 0.5f
        val oy = (viewportHeight - STAGE_H * scale) * 0.5f

        val save = canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(scale, scale)
        frameCueText = cue.text
        frameRhymeSpans = if (cue.effect == CaptionEffect.RhymeCadence || cue.effect == CaptionEffect.WordBuild) {
            emptyList() // 这两种特效内部自带专属押韵渲染，避免重复叠加
        } else {
            cue.rhymeSpans
        }
        frameLight = theme.light
        frameInk = theme.inkArgb
        frameProgress = p
        activeGlyphRhyme = null
        try {
            drawStage(canvas, cue, f, p, theme.light, theme.inkArgb)
        } finally {
            frameCueText = ""
            frameRhymeSpans = emptyList()
            activeGlyphRhyme = null
            canvas.restoreToCount(save)
        }
    }

    private fun drawStage(
        canvas: Canvas,
        cue: CaptionCue,
        f: Int,
        p: Float,
        light: Boolean,
        ink: Int,
    ) {
        val effect = cue.effect
        val plain = cue.text
        val face = if (effect == CaptionEffect.Label) FaceKind.Mono else FaceKind.Serif
        val pieces = captionGroupsFor(cue) ?: listOf(plain)
        val count = effect.frameCount

        val unique = uniqueStartFrames[effect]
        val timedFracs = cue.partStartFracs?.takeIf { it.size == pieces.size && it.size >= 2 }
        val starts: FloatArray = when {
            timedFracs != null -> FloatArray(timedFracs.size) { if (it == 0) 0f else timedFracs[it] }
            unique != null && unique.size == pieces.size -> FloatArray(unique.size) { unique[it].toFloat() / count.toFloat() }
            else -> FloatArray(pieces.size) { it.toFloat() / pieces.size.toFloat() }
        }
        var pieceIdx = 0
        for (idx in starts.indices) {
            if (starts[idx] <= p) pieceIdx = idx
        }
        val word = pieces.getOrElse(pieceIdx) { "" }

        fun fit(s: String, sz: Float, room: Float, weight: Int = 400): Float {
            val w = measureWidth(s, face, weight, sz)
            return min(sz * multiplier, sz * room / max(1f, w))
        }

        fun recordedSize(ref: String, widthOnStage: Float, weight: Int = 400): Float {
            return 100f * widthOnStage / max(1f, measureWidth(ref, face, weight, 100f))
        }

        fun filmed(
            s: String,
            x: Float,
            y: Float,
            size: Float,
            style: FilmStyle = ClaudeFilmData.filmStyle(f),
            weight: Int = 400,
            room: Float = min(1120f, 2f * min(x - 36f, 1244f - x)),
            color: Int = ink,
            alpha: Float = 1f,
            shadowBlur: Float = 0f,
        ) {
            inkRun(canvas, s, face, weight, fit(s, size, max(64f, room), weight), x, y, color, style, alpha, shadowBlur)
        }

        fun drawPlainText(
            s: String,
            x: Float = 640f,
            y: Float = 360f,
            size: Float = 64f,
            weight: Int = 400,
            room: Float = 2f * min(x - 36f, 1244f - x),
            alpha: Float = 1f,
            blur: Float = 0f,
        ) {
            val fitted = fit(s, size, max(48f, room), weight)
            if (effect == CaptionEffect.Label || effect == CaptionEffect.Couplet || effect == CaptionEffect.Resolve) {
                fillParagraphCentered(canvas, s, face, weight, fitted, x, y, ink, alpha, blur)
            } else {
                val series = if (effect == CaptionEffect.Heavy) FilmSeries.Heavy else FilmSeries.Center
                inkRun(canvas, s, face, weight, fitted, x, y, ink, ClaudeFilmData.filmStyle(f, series), alpha)
            }
        }

        fun glyphs(
            s: String,
            x: Float,
            y: Float,
            maxSize: Float,
            weight: Int = 400,
            action: (c: String, cx: Float, cy: Float, j: Int, frac: Float, size: Float) -> Unit,
        ) {
            val g = graphemeClusters(s)
            if (g.isEmpty()) return
            val localSpans = resolveLocalRhymeSpans(s)
            val room = min(1100f, 2f * min(x, 1280f - x) - 64f)
            val size = fit(s, maxSize, max(48f, room), weight)
            val widths = FloatArray(g.size) { measureWidth(g[it], face, weight, size) }
            var total = 0f
            for (w in widths) total += w
            var left = x - total * 0.5f
            val denom = max(1, g.size - 1).toFloat()
            var charPos = 0
            try {
                for (i in g.indices) {
                    val token = g[i]
                    val tokenEnd = charPos + token.length
                    activeGlyphRhyme = if (localSpans.isEmpty()) null else {
                        localSpans.firstOrNull { charPos < it.endChar && tokenEnd > it.startChar }
                    }
                    action(token, left + widths[i] * 0.5f, y, i, i / denom, size)
                    left += widths[i]
                    charPos = tokenEnd
                }
            } finally {
                activeGlyphRhyme = null
            }
        }

        fun relayEnd(s: String, age: Int, anchorX: Float = 890f, anchorY: Float = 356f) {
            val scaleVal = if (age < 10) 1f else lerp(0.93f, 0.88f, clamp((age - 10f) / 12f))
            val settleShift = if (anchorX > 640f) -18f else if (anchorX < 640f) 18f else -8f
            val x = if (age < 10) anchorX else anchorX + settleShift
            val y = if (age < 10) anchorY else anchorY - 4f
            val size = recordedSize("unreachable?", 394f * scaleVal)
            val style = ClaudeFilmData.filmStyle(age)
            val fitted = fit(s, size, max(80f, 2f * min(x - 36f, 1244f - x)))
            val copies: IntArray = when {
                age < 3 -> intArrayOf()
                age < 5 -> intArrayOf(-22, -9, 8)
                age < 7 -> intArrayOf(-5, 6)
                age < 9 -> intArrayOf(-35, -12, 11)
                age == 9 -> intArrayOf(-20, -7)
                else -> intArrayOf()
            }
            val spanW = measureWidth(s, face, 400, fitted)
            val cyanTint = if (light) 0xFF4D8F82.toInt() else 0xFFD2F3EA.toInt()
            val roseTint = if (light) 0xFFB96862.toInt() else 0xFFF9DFDE.toInt()
            for (j in copies.indices) {
                val c = copies[j]
                val copySave = canvas.save()
                val pivot = x - spanW * 0.5f
                canvas.translate(pivot, 0f)
                canvas.scale(1f + c / 230f, 1f)
                canvas.translate(-pivot, 0f)
                val tint = if (j % 2 == 1) cyanTint else roseTint
                inkRun(
                    canvas = canvas,
                    text = s,
                    face = face,
                    weight = 400,
                    size = fitted,
                    x = x + c * 0.33f,
                    y = y + if (j % 2 == 1) 4f else -2f,
                    color = tint,
                    style = style.copy(seed = style.seed + j + 3, stroke = 1.25f),
                    alpha = (0.85f - j * 0.08f).coerceIn(0f, 1f),
                )
                canvas.restoreToCount(copySave)
            }
            inkRun(
                canvas = canvas,
                text = s,
                face = face,
                weight = 400,
                size = fitted,
                x = x,
                y = y,
                color = ink,
                style = style.copy(stroke = if (copies.isNotEmpty()) 0.55f else 0f),
            )
        }

        fun growEnd(s: String, age: Int, ofWord: Boolean) {
            val index = age.coerceIn(0, 19)
            val t = index / 19f
            val ww = if (ofWord) lerp(61f, 92f, t) else lerp(554f, 770f, clamp((age - 8f) / 12f))
            val fontSize = recordedSize(if (ofWord) "of" else "Alzheimer’s?", ww, 700)
            val fitted = fit(s, fontSize, 1120f, 700)
            val span = measureWidth(s, face, 700, fitted)
            val base = ClaudeFilmData.filmStyle(age)
            val bias = when {
                age < 10 -> 0.50f
                age < 13 -> 0.26f
                else -> 0.04f
            }
            val style = base.copy(
                stroke = 0.6f,
                scan = ScanStyle(index = index, width = ww / 680f, bias = bias),
            )
            if (index >= 12 && !ofWord) {
                val bloomRgb = if (light) 0x9E805E else 0xFFF7DC
                val bloom = ClaudeFilmData.bloomImage(age.coerceIn(0, 20), bloomRgb)
                val sc = span / max(1f, ww)
                val alpha = clamp((index - 11f) / 6f)
                Paint().use { bp ->
                    bp.setAlphaf(alpha)
                    canvas.drawImageRect(
                        bloom,
                        Rect.makeWH(bloom.width.toFloat(), bloom.height.toFloat()),
                        Rect.makeXYWH(640f - 428f * sc, 359f - 91f * sc, 864f * sc, 188f * sc),
                        SamplingMode.LINEAR,
                        bp,
                        false,
                    )
                }
            }
            val gs = canvas.save()
            canvas.translate(640f, 359f)
            canvas.scale(1f, 1.12f)
            inkRun(canvas, s, face, 700, fitted, 0f, 0f, ink, style)
            canvas.restoreToCount(gs)
        }

        fun punchTitle() {
            if (f >= 38) return
            val sw = when {
                f < 11 -> 246f
                f < 13 -> 397f
                f < 33 -> 1018f
                f == 33 -> 1260f
                f < 36 -> 1810f
                else -> 2440f
            }
            val fitted = fit(plain, recordedSize("second?", sw), min(1160f, sw * 1.45f))
            val age = f - 13
            val amount = when {
                age < 4 -> 0f
                age < 6 -> 0.65f
                age < 8 -> 0f
                age < 10 -> 0.46f
                age < 14 -> 0.17f
                age < 16 -> 0.96f
                age < 18 -> 1.23f
                age < 20 -> 0f
                else -> 1.2f
            }
            val dir = when {
                age < 10 -> 0.30f
                age < 16 -> 1.47f
                else -> 2.45f
            }
            val style = ClaudeFilmData.filmStyle(f).copy(
                seed = max(0, age) / 2,
                punch = PunchStyle(
                    index = age.coerceIn(0, 19),
                    damage = amount,
                    direction = dir,
                    grain = amount * 0.18f,
                ),
            )
            val x = when {
                f < 11 -> 640f
                f < 13 -> 638f
                f < 15 -> 678f
                else -> 658f
            }
            val y = when {
                f < 13 -> 360f
                f < 15 -> 334f
                else -> 342f
            }
            if (f < 33) {
                val blur = if (amount > 0.35f) amount * 2.1f else 0f
                inkRun(canvas, plain, face, 400, fitted, x, y, ink, style, shadowBlur = blur)
                return
            }
            val streak = f - 33
            val ec = exposureSurface.canvas
            ec.clear(0)
            val eSave = ec.save()
            ec.scale(0.625f, 0.625f)
            inkRun(ec, plain, face, 400, fitted, x, y, ink, style)
            val positions: FloatArray
            val alphas: FloatArray
            if (streak < 3) {
                positions = floatArrayOf(0f, 0.14f, 0.30f, 0.46f, 0.58f, 0.72f, 0.90f, 1f)
                alphas = floatArrayOf(0.35f, 1f, 0.25f, 0.90f, 1f, 0.24f, 0.55f, 0.12f)
            } else {
                positions = floatArrayOf(0f, 0.15f, 0.23f, 0.29f, 0.43f, 0.53f, 0.57f, 0.64f, 0.69f, 1f)
                alphas = floatArrayOf(0f, 0.05f, 0.44f, 0.02f, 0f, 0.17f, 1f, 0.72f, 0f, 0f)
            }
            val colors = Array(alphas.size) { Color4f(0f, 0f, 0f, alphas[it]) }
            Shader.makeLinearGradient(
                0f, 0f, STAGE_W, 0f,
                Gradient(Gradient.Colors(colors, positions, FilterTileMode.CLAMP, null), Gradient.Interpolation()),
            ).use { shader ->
                Paint().use { maskPaint ->
                    maskPaint.blendMode = BlendMode.DST_IN
                    maskPaint.shader = shader
                    ec.drawRect(Rect.makeWH(STAGE_W, STAGE_H), maskPaint)
                }
            }
            ec.restoreToCount(eSave)

            exposureSurface.makeImageSnapshot().use { snap ->
                val srcRect = Rect.makeWH(EXPOSURE_W.toFloat(), EXPOSURE_H.toFloat())
                val dstRect = Rect.makeXYWH(-640f, -360f, STAGE_W, STAGE_H)
                for (k in 7 downTo 0) {
                    val ks = canvas.save()
                    canvas.translate(640f, 360f)
                    canvas.scale(1f + k * 0.065f, 1f + k * 0.03f)
                    val alpha = if (k != 0) 0.105f else if (streak < 3) 0.95f else 0.76f
                    val blur = if (k != 0) 3f else 2f
                    val sigma = blur * 0.5f
                    ImageFilter.makeDropShadow(0f, 0f, sigma, sigma, ink, null, null).use { shadow ->
                        Paint().use { pnt ->
                            pnt.setAlphaf(alpha)
                            pnt.imageFilter = shadow
                            canvas.drawImageRect(snap, srcRect, dstRect, SamplingMode.LINEAR, pnt, false)
                        }
                    }
                    canvas.restoreToCount(ks)
                }
            }
        }

        fun looseLettersSmooth() {
            val targetSize = recordedSize("incurable?", 302f)
            // 连续映射到原片 0..16 帧（8 档散开姿态），用平滑插值取代 2 帧硬跳，消除卡顿感。
            val continuousFrame = p * count.toFloat()
            if (continuousFrame >= 16f) {
                filmed(plain, 640f, 360f, targetSize)
                return
            }
            val posePos = (continuousFrame * 0.5f).coerceIn(0f, 8f)
            val idx0 = floor(posePos).toInt().coerceIn(0, 8)
            val idx1 = min(8, idx0 + 1)
            val blend = ease(posePos - idx0)
            val pose0 = ClaudeFilmData.scatterPoses[idx0]
            val pose1 = ClaudeFilmData.scatterPoses[idx1]
            val settled = ClaudeFilmData.scatterPoses[8]
            val filmFrame = (continuousFrame.toInt() and 1.inv())
            val heldStyle = ClaudeFilmData.filmStyle(filmFrame)
            glyphs(plain, 640f, 360f, targetSize) { c, cx, cy, _, frac, size ->
                val k = (frac * 9f).roundToInt().coerceIn(0, 9)
                val endSample = settled[k] ?: return@glyphs
                val s0 = pose0[k]
                val s1 = pose1[k]
                if (s0 == null && s1 == null) return@glyphs
                val px0: Float
                val py0: Float
                val sc0: Float
                val alpha: Float
                if (s0 != null && s1 != null) {
                    px0 = lerp(s0.x, s1.x, blend)
                    py0 = lerp(s0.y, s1.y, blend)
                    sc0 = lerp(s0.scale, s1.scale, blend)
                    alpha = 1f
                } else {
                    val target = s1 ?: s0!!
                    px0 = target.x
                    py0 = target.y
                    sc0 = target.scale * lerp(0.55f, 1f, blend)
                    alpha = blend
                }
                val xx = (cx + (px0 - endSample.x) * STAGE_W / 288f).coerceIn(48f, 1232f)
                val yy = (cy + (py0 - endSample.y) * STAGE_H / 162f).coerceIn(56f, 664f)
                inkRun(canvas, c, face, 400, size * sc0, xx, yy, ink, heldStyle, alpha = alpha)
            }
        }

        fun typeTail(s: String, age: Int, tailStartX: Float = 710f, tailY: Float = 326f) {
            val g = graphemeClusters(s)
            if (g.isEmpty()) return
            val hidden = if (age < 4) 2 else if (age < 12) 1 else 0
            val fragment = g.subList(0, max(1, g.size - hidden)).joinToString("")
            val size = fit(s, recordedSize("systems?", 287f), 460f)
            val fragWidth = measureWidth(fragment, face, 400, size)
            val maxStart = (1220f - measureWidth(s, face, 400, size)).coerceAtLeast(100f)
            val clampedStart = tailStartX.coerceIn(100f, maxStart)
            inkRun(canvas, fragment, face, 400, size, clampedStart + fragWidth * 0.5f, tailY, ink, ClaudeFilmData.filmStyle(age))
        }

        val variant = ((cue.variant % 4) + 4) % 4

        when (effect) {
            CaptionEffect.Punch -> punchTitle()
            CaptionEffect.Gather -> looseLettersSmooth()
            CaptionEffect.Jitter -> relayEnd(plain, f, anchorX = 648f, anchorY = 356f)
            CaptionEffect.Grow -> {
                val age = floor(p * 20f).toInt().coerceIn(0, 19)
                growEnd(plain, age, ofWord = false)
            }
            CaptionEffect.Relay -> {
                if (timedFracs != null && pieces.size >= 2) {
                    val lastStart = starts.last()
                    if (pieceIdx >= pieces.lastIndex) {
                        val age = floor(((p - lastStart) / max(0.05f, 1f - lastStart)) * 21f).toInt().coerceIn(0, 21)
                        relayEnd(word.trim(), age, anchorX = 885f, anchorY = 356f)
                    } else {
                        val isFirstSlot = pieceIdx == 0
                        filmed(word.trim(), if (isFirstSlot) 400f else 645f, if (isFirstSlot) 476f else 432f, 66f)
                    }
                } else {
                    if (f >= 35) relayEnd(word.trim(), f - 35, anchorX = 885f, anchorY = 356f)
                    else filmed(word.trim(), if (f < 17) 400f else 645f, if (f < 17) 476f else 432f, 66f)
                }
            }
            CaptionEffect.Center, CaptionEffect.Heavy, CaptionEffect.Label -> {
                val size = if (effect == CaptionEffect.Label) 30f else 67f
                val alpha = if (effect == CaptionEffect.Label) {
                    val phase = (p * pieces.size) % 1f
                    0.25f + 0.75f * min(1f, min(phase * 8f, (1f - phase) * 8f))
                } else 1f
                val display = if (effect == CaptionEffect.Label) "\\ ${word.trim()} \\" else word.trim()
                val weight = when (effect) {
                    CaptionEffect.Label -> 650
                    CaptionEffect.Heavy -> 700
                    else -> 400
                }
                drawPlainText(display, 640f, 360f, size, weight, alpha = alpha)
            }
            CaptionEffect.Map, CaptionEffect.Step -> {
                val isMap = effect == CaptionEffect.Map
                val cut = if (isMap) 43 else 37
                val points = if (isMap) {
                    arrayOf(floatArrayOf(320f, 190f), floatArrayOf(928f, 360f), floatArrayOf(828f, 540f))
                } else {
                    arrayOf(floatArrayOf(450f, 278f), floatArrayOf(670f, 385f))
                }
                val revealFrames = if (isMap) intArrayOf(0, 0, 7) else intArrayOf(0, 23)
                val inPreLastPhase = if (timedFracs != null && pieces.size > 1) {
                    p < starts.last()
                } else {
                    f < cut && pieces.size > 1
                }
                if (inPreLastPhase) {
                    for (j in 0 until pieces.size - 1) {
                        val k = min(j, points.lastIndex)
                        if (timedFracs != null) {
                            if (p < starts[j]) continue
                        } else if (f < revealFrames[k]) {
                            continue
                        }
                        val px = points[k][0]
                        val py = points[k][1]
                        val textPiece = pieces[j].trim()
                        if (!isMap && j == 0) {
                            val st = ClaudeFilmData.filmStyle(f, FilmSeries.Secure, min(f, 22))
                                .copy(stroke = lerp(-1f, 2.3f, clamp(f / 15f)))
                            filmed(textPiece, px, py, 74f, st)
                        } else {
                            filmed(textPiece, px, py, if (isMap) 88f else 67f)
                        }
                    }
                } else {
                    val last = pieces.last().trim()
                    val age = if (timedFracs != null && pieces.size > 1) {
                        floor(((p - starts.last()) / max(0.05f, 1f - starts.last())) * 20f).toInt().coerceIn(0, 20)
                    } else {
                        max(0, f - cut)
                    }
                    if (!isMap) {
                        typeTail(last, age, tailStartX = 710f, tailY = 326f)
                    } else {
                        val brainSize = recordedSize("brain?", 250f)
                        if (age >= 8) {
                            filmed(last, 640f, 300f, brainSize)
                        } else {
                            val heldStyle = ClaudeFilmData.filmStyle(age and 3.inv())
                            glyphs(last, 640f, 300f, brainSize) { c, cx, cy, _, frac, size ->
                                val oxOff: Float
                                val oyOff: Float
                                when {
                                    frac >= 0.98f -> { oxOff = 37f; oyOff = 156f }
                                    frac >= 0.77f && age < 4 -> { oxOff = 27f; oyOff = 48f }
                                    else -> { oxOff = 0f; oyOff = 0f }
                                }
                                inkRun(canvas, c, face, 400, size, cx + oxOff, cy + oyOff, ink, heldStyle)
                            }
                        }
                    }
                }
            }
            CaptionEffect.Dots -> {
                if (f < 4) return
                Paint().use { dotPaint ->
                    dotPaint.color = ink
                    dotPaint.isAntiAlias = true
                    val solidStyle = ClaudeFilmData.filmStyle(f and 1.inv())
                    val ghostStyle = ClaudeFilmData.filmStyle(f and 3.inv())
                    glyphs(plain, 640f, 360f, 75f) { c, cx, cy, _, frac, size ->
                        val k = (frac * 3f).roundToInt().coerceIn(0, 3)
                        if (f >= 16 || (f >= 12 && k != 1) || (f >= 8 && k == 0)) {
                            inkRun(canvas, c, face, 400, size, cx, cy, ink, solidStyle)
                            return@glyphs
                        }
                        if (f >= 12) {
                            inkRun(canvas, c, face, 400, size, cx, cy, ink, ghostStyle, alpha = 0.34f)
                            return@glyphs
                        }
                        val radius = size * 0.063f
                        canvas.drawCircle(cx - 0.20f * size, cy, radius, dotPaint)
                        canvas.drawCircle(cx + 0.10f * size, cy - 0.25f * size, radius, dotPaint)
                        if (k == 0) {
                            canvas.drawCircle(cx + 0.10f * size, cy + 0.22f * size, radius, dotPaint)
                        }
                    }
                }
            }
            CaptionEffect.Couplet -> {
                if (timedFracs != null && pieces.size >= 2) {
                    // 带真实 AM 逐词时间轴时：两行按自然中点拆分，但每个词严格按原版 AM 时间戳渐现，绝不提前剧透后半句！
                    val splitIdx = (pieces.size / 2).coerceIn(1, pieces.lastIndex)
                    val line1Tokens = pieces.subList(0, splitIdx)
                    val line2Tokens = pieces.subList(splitIdx, pieces.size)
                    val fullLine1 = line1Tokens.joinToString("").trim()
                    val fullLine2 = line2Tokens.joinToString("").trim()
                    val visibleLine1 = buildString {
                        for (idx in 0 until splitIdx) {
                            if (p >= starts[idx]) append(pieces[idx])
                        }
                    }.trim()
                    val visibleLine2 = buildString {
                        for (idx in splitIdx until pieces.size) {
                            if (p >= starts[idx]) append(pieces[idx])
                        }
                    }.trim()
                    val size1 = fit(fullLine1.ifEmpty { plain }, 60f, 1140f)
                    val size2 = fit(fullLine2.ifEmpty { plain }, 60f, 1140f)
                    if (visibleLine1.isNotEmpty()) {
                        val fullW1 = measureWidth(fullLine1, face, 400, size1)
                        val fragW1 = measureWidth(visibleLine1, face, 400, size1)
                        fillParagraphCentered(canvas, visibleLine1, face, 400, size1, 640f - fullW1 * 0.5f + fragW1 * 0.5f, 322f, ink)
                    }
                    if (visibleLine2.isNotEmpty()) {
                        val fullW2 = measureWidth(fullLine2, face, 400, size2)
                        val fragW2 = measureWidth(visibleLine2, face, 400, size2)
                        fillParagraphCentered(canvas, visibleLine2, face, 400, size2, 640f - fullW2 * 0.5f + fragW2 * 0.5f, 392f, ink)
                    }
                } else {
                    val first = pieces.getOrElse(0) { "" }
                    val second = pieces.getOrElse(1) { "" }
                    val ending = if (pieces.size > 2) pieces.subList(2, pieces.size).joinToString("") else ""
                    val middle = coupletLeadingWordRegex.find(ending)?.value ?: run {
                        val u = tokenizeCaptionUnits(ending)
                        if (u.size > 1) u.subList(0, ceil(u.size / 2.0).toInt()).joinToString("") else ""
                    }
                    val fullSecondLine = second + ending
                    val size = fit(fullSecondLine, 60f, 1140f)
                    val fragment = second + when {
                        f >= 16 -> ending
                        f >= 11 -> middle.trimEnd()
                        else -> ""
                    }
                    drawPlainText(first, 640f, 322f, 60f)
                    if (f >= 9 && fragment.isNotEmpty()) {
                        val fullW = measureWidth(fullSecondLine, face, 400, size)
                        val fragW = measureWidth(fragment, face, 400, size)
                        fillParagraphCentered(canvas, fragment, face, 400, size, 640f - fullW * 0.5f + fragW * 0.5f, 392f, ink)
                    }
                }
            }
            CaptionEffect.Resolve -> {
                val alpha = ease(p / 0.48f)
                val blur = (1f - ease(p / 0.45f)) * 4f
                drawPlainText(plain, 640f, 356f, 62f, alpha = alpha, blur = blur)
            }
            CaptionEffect.WordBuild -> {
                val words = pieces
                if (words.isEmpty()) return
                val fullLine = words.joinToString("").trimEnd()
                val size = fit(fullLine, 62f, 1140f)
                val fullW = measureWidth(fullLine, face, 400, size)
                val lineLeft = 640f - fullW * 0.5f
                val sentinelW = measureWidth("|", face, 400, size)
                val fracs = cue.partStartFracs
                val useTimed = fracs != null && fracs.size == words.size
                val fadeSpan = (0.55f / max(2, words.size)).coerceIn(0.055f, 0.14f)
                val prefixBuilder = StringBuilder()
                var offsetX = 0f
                for (i in words.indices) {
                    val token = words[i]
                    val visible = token.trimEnd()
                    val trigger = if (useTimed) {
                        if (i == 0) 0f else fracs[i]
                    } else {
                        if (words.size <= 1) 0f else (i.toFloat() / words.size.toFloat()) * 0.66f
                    }
                    if (p >= trigger && visible.isNotEmpty()) {
                        val local = if (i == 0 && trigger <= 0f) {
                            ease((p / fadeSpan).coerceIn(0.35f, 1f))
                        } else {
                            ease((p - trigger) / fadeSpan)
                        }
                        val dy = (1f - local) * 6f
                        val charStart = prefixBuilder.length
                        val charEnd = charStart + token.length
                        val rhymeHit = cue.rhymeSpans.firstOrNull { it.startChar < charEnd && it.endChar > charStart }
                        if (rhymeHit != null) {
                            val wordW = measureWidth(visible, face, 700, size)
                            val wx = lineLeft + offsetX
                            val wy = 356f + dy
                            val impact = sin(clamp((p - trigger) / 0.28f) * kotlin.math.PI.toFloat())
                            val (jx, jy, rot) = rhymeTremor(rhymeHit.groupId, i, p, 0.72f + 0.48f * impact)
                            val ts = canvas.save()
                            canvas.translate(jx, jy)
                            canvas.rotate(rot, wx + wordW * 0.5f, wy)
                            fillParagraphLeft(canvas, visible, face, 700, size, wx, wy, ink, alpha = local)
                            canvas.restoreToCount(ts)
                        } else {
                            fillParagraphLeft(canvas, visible, face, 400, size, lineLeft + offsetX, 356f + dy, ink, alpha = local)
                        }
                    }
                    prefixBuilder.append(token)
                    offsetX = (measureWidth(prefixBuilder.toString() + "|", face, 400, size) - sentinelW).coerceAtLeast(offsetX)
                }
            }
            CaptionEffect.AnchorEcho -> {
                // 超长音（>=3s）锚点词单行全曲速切：
                // 1) 始终保持同一水平行 (y = 360)，锚点词钉死在正中 (640, 360) 并施以专属重音特效；
                // 2) 长音期间将全曲含该词句子的左右文本原地极速替换到锚点词两侧，从锚点向外逐词渐糊；
                // 3) 尾音结束平滑恢复本句清晰原文，继续播放本句剩余部分。
                val matches = cue.anchorMatches?.takeIf { it.isNotEmpty() }
                    ?: listOf(AnchorMatchLine("", plain, ""))
                val cueLen = max(1L, cue.end - cue.start).toFloat()
                val accentFrac = ((cue.accentMs - cue.start).toFloat() / cueLen).coerceIn(0f, 0.40f)
                val baseAnchor = matches[0].anchor
                val anchorSize = fit(baseAnchor, 64f, 520f, weight = 700)
                val sideSize = anchorSize * 0.94f
                val anchorW = measureWidth(baseAnchor, face, 700, anchorSize)
                val sentinelW = measureWidth("|", face, 400, sideSize)
                val terracotta = if (light) 0xFFD97757.toInt() else 0xFFE08667.toInt()

                fun spanWithSpaces(text: String): Float {
                    if (text.isEmpty()) return 0f
                    return (measureWidth("|$text|", face, 400, sideSize) - 2f * sentinelW).coerceAtLeast(0f)
                }

                // 同一行内：左侧从靠近锚点词向最左端、右侧从靠近锚点词向最右端逐词渐糊衰减。
                fun drawSingleLineSides(
                    line: AnchorMatchLine,
                    montageMix: Float,
                    baseAlpha: Float,
                ) {
                    val leftUnits = tokenizeCaptionUnits(line.prefix)
                    val leftTrailSpace = line.prefix.takeLastWhile { it.isWhitespace() }
                    var cursorLeft = 640f - anchorW * 0.5f - spanWithSpaces(leftTrailSpace)
                    for (idx in leftUnits.indices.reversed()) {
                        val dist = leftUnits.lastIndex - idx
                        val rawUnit = leftUnits[idx]
                        val visible = rawUnit.trimEnd()
                        val unitSpan = if (idx == leftUnits.lastIndex) {
                            measureWidth(visible, face, 400, sideSize)
                        } else {
                            spanWithSpaces(rawUnit)
                        }
                        cursorLeft -= unitSpan
                        if (visible.isNotEmpty() && cursorLeft + unitSpan > 16f) {
                            val blur = (1.1f + dist * 1.65f).coerceAtMost(8.5f) * montageMix
                            val alpha = baseAlpha * lerp(1f, (0.86f - dist * 0.14f).coerceAtLeast(0.20f), montageMix)
                            fillParagraphLeft(canvas, visible, face, 400, sideSize, cursorLeft, 360f, ink, alpha = alpha, blur = blur)
                        }
                    }

                    val rightLeadSpace = line.suffix.takeWhile { it.isWhitespace() }
                    val rightUnits = tokenizeCaptionUnits(line.suffix.trimStart())
                    var cursorRight = 640f + anchorW * 0.5f + spanWithSpaces(rightLeadSpace)
                    for (idx in rightUnits.indices) {
                        val rawUnit = rightUnits[idx]
                        val visible = rawUnit.trimEnd()
                        val unitSpan = spanWithSpaces(rawUnit)
                        if (visible.isNotEmpty() && cursorRight < 1264f) {
                            val blur = (1.1f + idx * 1.65f).coerceAtMost(8.5f) * montageMix
                            val alpha = baseAlpha * lerp(1f, (0.86f - idx * 0.14f).coerceAtLeast(0.20f), montageMix)
                            fillParagraphLeft(canvas, visible, face, 400, sideSize, cursorRight, 360f, ink, alpha = alpha, blur = blur)
                        }
                        cursorRight += unitSpan
                    }
                }

                val clipSave = canvas.save()
                canvas.clipRect(Rect.makeLTRB(20f, 0f, 1260f, 720f))
                try {
                    if (p < accentFrac && accentFrac > 0.01f) {
                        val leadT = ease(p / accentFrac)
                        drawSingleLineSides(matches[0], montageMix = 0f, baseAlpha = leadT)
                        fillParagraphCentered(canvas, baseAnchor, face, 700, anchorSize, 640f, 360f, ink, alpha = 0.5f + 0.5f * leadT)
                        return
                    }

                    val mp = ((p - accentFrac) / max(0.01f, 1f - accentFrac)).coerceIn(0f, 1f)
                    val holdSec = max(2.5f, (cue.end - cue.accentMs) / 1000f)
                    // 同一行内高速替换（约 10~12 句/秒），中段微加速，尾音结束瞬间恢复本句。
                    val totalCuts = (holdSec * 10.5f).roundToInt().coerceIn(22, 72)
                    val coreT = ((mp - 0.03f) / 0.87f).coerceIn(0f, 1f)
                    val cutFloat = totalCuts * (0.35f * coreT + 0.65f * coreT.pow(1.18f))
                    val cutIdx = floor(cutFloat).toInt()
                    val cutFrac = (cutFloat - cutIdx).coerceIn(0f, 1f)
                    val inMontage = mp in 0.03f..0.90f && matches.size >= 2
                    val activeIdx = if (!inMontage) {
                        0
                    } else if (cutIdx % 7 == 0) {
                        0
                    } else {
                        1 + (cutIdx % (matches.size - 1))
                    }
                    val montageMix = ease((mp - 0.02f) / 0.08f) * (1f - ease((mp - 0.87f) / 0.10f))
                    val cutHit = (1f - cutFrac).pow(2.4f) * montageMix

                    // 同一行：左右文本随切句原地替换，并从锚点词向两侧逐词渐糊。
                    val centerLine = matches[activeIdx]
                    drawSingleLineSides(centerLine, montageMix = montageMix, baseAlpha = 1f)

                    // 中心锚点词专属重音特效（位置钉死在 (640, 360) 纹丝不动）。
                    val heroWord = centerLine.anchor
                    when (variant % 3) {
                        0 -> {
                            // 变体 0：胶片冲压笔划张力 + 陶土橘呼吸光晕
                            if (montageMix > 0.05f) {
                                fillParagraphCentered(
                                    canvas, heroWord, face, 700, anchorSize,
                                    640f, 360f, terracotta, alpha = 0.24f * montageMix, blur = 5.5f + cutHit * 5f,
                                )
                            }
                            val s = 1f + cutHit * 0.042f
                            val hs = canvas.save()
                            canvas.translate(640f, 360f)
                            canvas.scale(s, s)
                            canvas.translate(-640f, -360f)
                            val pulseStyle = ClaudeFilmData.filmStyle(cutIdx % 43, FilmSeries.Heavy).copy(
                                stroke = 0.35f + cutHit * 1.25f,
                            )
                            inkRun(canvas, heroWord, face, 700, anchorSize, 640f, 360f, ink, pulseStyle, alpha = 1f)
                            canvas.restoreToCount(hs)
                        }
                        1 -> {
                            // 变体 1：双色快弹微错位重影（陶土橘 + 墨色）+ 锐利粗衬线主体
                            val shift = (2.4f + cutHit * 5.2f) * montageMix
                            if (shift > 0.2f) {
                                fillParagraphCentered(
                                    canvas, heroWord, face, 700, anchorSize,
                                    640f - shift, 360f - shift * 0.35f, terracotta, alpha = 0.42f * montageMix, blur = 1.2f,
                                )
                                fillParagraphCentered(
                                    canvas, heroWord, face, 700, anchorSize,
                                    640f + shift, 360f + shift * 0.35f, ink, alpha = 0.26f * montageMix, blur = 1.6f,
                                )
                            }
                            fillParagraphCentered(canvas, heroWord, face, 700, anchorSize, 640f, 360f, ink, alpha = 1f)
                        }
                        else -> {
                            // 变体 2：焦外柔光 + 胶片粒子重音主体
                            val bloomRadius = 7f + cutHit * 7f
                            fillParagraphCentered(
                                canvas, heroWord, face, 700, anchorSize * (1.02f + cutHit * 0.03f),
                                640f, 360f, terracotta, alpha = 0.32f * montageMix, blur = bloomRadius,
                            )
                            val bloomStyle = ClaudeFilmData.filmStyle(cutIdx % 43, FilmSeries.Center).copy(
                                stroke = 0.45f + cutHit * 0.65f,
                            )
                            inkRun(
                                canvas, heroWord, face, 700, anchorSize, 640f, 360f,
                                ink, bloomStyle, alpha = 1f, shadowBlur = 3.5f + cutHit * 3.5f,
                            )
                        }
                    }
                } finally {
                    canvas.restoreToCount(clipSave)
                }
            }
            CaptionEffect.HollowSketch -> {
                val hollow = 1f - ease((p - 0.24f) / 0.42f)
                val stroke = lerp(-0.35f, 0.35f, ease((p - 0.20f) / 0.40f))
                val chalkRgb = if (light) 0x807A6E else 0x97A9C1
                val style = ClaudeFilmData.filmStyle(f, FilmSeries.Heavy).copy(
                    stroke = stroke,
                    hollowMix = hollow,
                    chalkRgb = chalkRgb,
                    featherExtra = hollow * 0.16f,
                )
                val fitted = fit(plain, 82f, 1040f, 600)
                inkRun(canvas, plain, face, 600, fitted, 640f, 360f, ink, style, alpha = ease(p / 0.10f))
            }
            CaptionEffect.WetBleed -> {
                val absorb = ease((p - 0.06f) / 0.48f)
                val bloat = lerp(2.9f, 0.08f, absorb)
                val feather = lerp(0.36f, 0.02f, absorb)
                val boilSeed = f / 2
                val fitted = fit(plain, 80f, 1040f, 600)
                if (absorb < 0.85f) {
                    val haloStyle = ClaudeFilmData.filmStyle(f, FilmSeries.Heavy).copy(
                        seed = boilSeed + 3,
                        stroke = 2.1f,
                    )
                    inkRun(
                        canvas, plain, face, 600, fitted * lerp(1.03f, 1.0f, absorb),
                        640f, 361f, ink, haloStyle,
                        alpha = (1f - absorb) * 0.28f,
                        shadowBlur = (1f - absorb) * 10f + 2f,
                    )
                }
                if (p in 0.03f..0.65f) {
                    val span = measureWidth(plain, face, 600, fitted)
                    val dropAlpha = (1f - ease((p - 0.28f) / 0.36f)) * 0.65f
                    Paint().use { dp ->
                        dp.color = ink
                        dp.isAntiAlias = true
                        dp.setAlphaf(dropAlpha)
                        for (d in 0 until 14) {
                            val dx = 640f + (ClaudeFilmData.inkNoise(d, 1, 19) - 0.5f) * (span + 40f) +
                                (ClaudeFilmData.inkNoise(d, boilSeed, 3) - 0.5f) * 1.8f
                            val dy = 360f + (ClaudeFilmData.inkNoise(d, 2, 29) - 0.5f) * (fitted * 1.05f)
                            val r = 1.1f + ClaudeFilmData.inkNoise(d, 5, 11) * 2.3f
                            canvas.drawCircle(dx, dy, r, dp)
                        }
                    }
                }
                val style = ClaudeFilmData.filmStyle(f, FilmSeries.Heavy).copy(
                    stroke = bloat,
                    featherExtra = feather,
                )
                inkRun(canvas, plain, face, 600, fitted, 640f, 360f, ink, style, alpha = ease(p / 0.07f))
            }
            CaptionEffect.RisoTremor -> {
                val boilSeed = f / 2
                val fitted = fit(plain, 80f, 1020f, 400)
                val tremorEnv = if (p in 0.08f..0.68f) {
                    sin(((p - 0.08f) / 0.60f) * Math.PI.toFloat()).coerceAtLeast(0f).pow(0.75f)
                } else 0f
                val cyanTint = if (light) 0xFF4D8F82.toInt() else 0xFFD2F3EA.toInt()
                val roseTint = if (light) 0xFFB96862.toInt() else 0xFFF9DFDE.toInt()
                val baseStyle = ClaudeFilmData.filmStyle(f)
                if (tremorEnv > 0.05f) {
                    val shift1 = (ClaudeFilmData.inkNoise(boilSeed, 3, 11) - 0.42f) * 26f * tremorEnv
                    val shift2 = (ClaudeFilmData.inkNoise(boilSeed, 8, 17) - 0.58f) * 24f * tremorEnv
                    val stretch = 1f + (ClaudeFilmData.inkNoise(boilSeed, 5, 23) - 0.5f) * 0.075f * tremorEnv
                    val s1 = canvas.save()
                    canvas.translate(640f + shift1, 360f - 3.5f * tremorEnv)
                    canvas.scale(stretch, 1f)
                    inkRun(canvas, plain, face, 400, fitted, 0f, 0f, roseTint, baseStyle.copy(seed = boilSeed + 5, stroke = 1.15f), alpha = 0.78f * tremorEnv)
                    canvas.restoreToCount(s1)

                    val s2 = canvas.save()
                    canvas.translate(640f + shift2, 360f + 4.0f * tremorEnv)
                    canvas.scale(2f - stretch, 1f)
                    inkRun(canvas, plain, face, 400, fitted, 0f, 0f, cyanTint, baseStyle.copy(seed = boilSeed + 9, stroke = 1.05f), alpha = 0.74f * tremorEnv)
                    canvas.restoreToCount(s2)
                }
                val jx = (ClaudeFilmData.inkNoise(boilSeed, 1, 41) - 0.5f) * 5.0f * tremorEnv
                val jy = (ClaudeFilmData.inkNoise(boilSeed, 2, 43) - 0.5f) * 4.0f * tremorEnv
                inkRun(canvas, plain, face, 400, fitted, 640f + jx, 360f + jy, ink, baseStyle.copy(stroke = tremorEnv * 0.45f), alpha = ease(p / 0.06f))
            }
            CaptionEffect.DryBrush -> {
                val bristle = 1f - ease((p - 0.26f) / 0.42f)
                val stroke = lerp(-0.2f, 0.45f, 1f - bristle)
                val style = ClaudeFilmData.filmStyle(f, FilmSeries.Heavy).copy(
                    stroke = stroke,
                    bristleGap = bristle,
                    featherExtra = 0.14f + bristle * 0.18f,
                )
                val fitted = fit(plain, 80f, 1040f, 600)
                inkRun(canvas, plain, face, 600, fitted, 640f, 360f, ink, style, alpha = ease(p / 0.10f))
            }
            CaptionEffect.InkCrumble -> {
                val boilSeed = f / 2
                val tailCrumble = clamp((p - 0.66f) / 0.32f)
                Paint().use { dotPaint ->
                    dotPaint.color = ink
                    dotPaint.isAntiAlias = true
                    val baseStyle = ClaudeFilmData.filmStyle(f)
                    glyphs(plain, 640f, 360f, 76f) { c, gx, gy, idx, frac, size ->
                        if (c.isBlank()) return@glyphs
                        val appearStart = frac * 0.24f
                        val localIn = (p - appearStart) / 0.18f
                        if (localIn <= 0f) return@glyphs
                        if (localIn < 0.55f) {
                            val spread = (1f - localIn / 0.55f) * size * 0.36f
                            for (k in 0 until 4) {
                                val ox = (ClaudeFilmData.inkNoise(idx * 7 + k, boilSeed, 13) - 0.5f) * spread * 2f
                                val oy = (ClaudeFilmData.inkNoise(k * 11, idx + boilSeed, 17) - 0.5f) * spread * 2f
                                val r = size * (0.045f + 0.03f * ClaudeFilmData.inkNoise(idx, k, 5))
                                canvas.drawCircle(gx + ox, gy + oy, r, dotPaint)
                            }
                        } else {
                            val charCrumble = clamp((tailCrumble - (1f - frac) * 0.35f) * 1.45f)
                            val driftX = charCrumble * 18f * (0.4f + frac)
                            val driftY = -charCrumble * 9f * sin(idx + 1f)
                            inkRun(
                                canvas, c, face, 400, size,
                                gx + driftX, gy + driftY, ink,
                                baseStyle.copy(seed = boilSeed + idx, stroke = 0.1f, crumble = charCrumble, featherExtra = charCrumble * 0.25f),
                                alpha = 1f - charCrumble * 0.72f,
                            )
                        }
                    }
                }
            }
            CaptionEffect.DancingGlyphs -> {
                val boilSeed = f / 2
                val stepAppear = (f / 2) * 2
                val baseStyle = ClaudeFilmData.filmStyle(f)
                val charTrigger = if (timedFracs != null) {
                    val arr = FloatArray(plain.length) { 0f }
                    var cPos = 0
                    for (pi in pieces.indices) {
                        val tok = pieces[pi]
                        val fr = starts[pi]
                        val found = plain.indexOf(tok, cPos).takeIf { it >= 0 } ?: cPos
                        val endPos = (found + tok.length).coerceAtMost(plain.length)
                        for (k in found until endPos) arr[k] = fr
                        cPos = endPos
                    }
                    arr
                } else null
                var glyphCharPos = 0
                glyphs(plain, 640f, 360f, 76f) { c, gx, gy, idx, frac, size ->
                    val cStart = glyphCharPos
                    glyphCharPos += c.length
                    if (c.isBlank()) return@glyphs
                    if (charTrigger != null) {
                        val tr = charTrigger[cStart.coerceIn(0, charTrigger.lastIndex)]
                        if (p < tr) return@glyphs
                    } else {
                        val triggerFrame = floor(frac * (count * 0.42f)).toInt()
                        if (stepAppear < triggerFrame) return@glyphs
                    }
                    val dy = (ClaudeFilmData.inkNoise(idx * 3, boilSeed, 61) - 0.5f) * 8.5f
                    val dx = (ClaudeFilmData.inkNoise(idx * 5, boilSeed, 67) - 0.5f) * 3.0f
                    val rotDeg = (ClaudeFilmData.inkNoise(idx * 11, boilSeed, 71) - 0.5f) * 4.9f
                    val inkPressure = (ClaudeFilmData.inkNoise(idx, 9, 73) - 0.42f) * 1.45f
                    val gs = canvas.save()
                    canvas.translate(gx + dx, gy + dy)
                    canvas.rotate(rotDeg)
                    inkRun(
                        canvas, c, face, if (idx % 3 == 0) 600 else 400, size,
                        0f, 0f, ink,
                        baseStyle.copy(seed = boilSeed + idx * 3, stroke = inkPressure),
                    )
                    canvas.restoreToCount(gs)
                }
            }
            CaptionEffect.NibCrosshatch -> {
                val hatchMix = 1f - ease((p - 0.34f) / 0.38f)
                val style = ClaudeFilmData.filmStyle(f, FilmSeries.Heavy).copy(
                    stroke = 0.25f,
                    crosshatch = hatchMix,
                    featherExtra = 0.08f + hatchMix * 0.10f,
                )
                val fitted = fit(plain, 84f, 1040f, 700)
                inkRun(canvas, plain, face, 700, fitted, 640f, 360f, ink, style, alpha = ease(p / 0.09f))
            }
            CaptionEffect.RhymeCadence -> {
                val enter = ease(p / 0.12f)
                val rawSpans = cue.rhymeSpans.ifEmpty {
                    val trimmed = plain.trimEnd()
                    val lastSpace = trimmed.lastIndexOf(' ')
                    val s = if (lastSpace >= 0) lastSpace + 1 else max(0, trimmed.length - 2)
                    if (trimmed.length > s) listOf(RhymeSpan(s, trimmed.length, 0, 1f)) else emptyList()
                }
                val spans = ArrayList<RhymeSpan>(rawSpans.size)
                var cursorEnd = 0
                for (sp in rawSpans.sortedBy { it.startChar }) {
                    val s = max(cursorEnd, sp.startChar.coerceIn(0, plain.length))
                    val e = sp.endChar.coerceIn(s, plain.length)
                    if (e > s) {
                        spans += sp.copy(startChar = s, endChar = e)
                        cursorEnd = e
                    }
                }

                // 若歌曲具备逐词时间轴，计算每个字符区间对应的真实出现时刻
                val timedParts = cue.parts
                val timedFracs = cue.partStartFracs
                val useTimed = timedParts != null && timedFracs != null && timedParts.size == timedFracs.size && timedParts.size >= 2
                val charTrigger = if (useTimed) {
                    val arr = FloatArray(plain.length) { 0f }
                    var cPos = 0
                    for (pi in timedParts.indices) {
                        val tok = timedParts[pi]
                        val fr = if (pi == 0) 0f else timedFracs[pi]
                        val found = plain.indexOf(tok, cPos).takeIf { it >= 0 } ?: cPos
                        val endPos = (found + tok.length).coerceAtMost(plain.length)
                        for (k in found until endPos) arr[k] = fr
                        cPos = endPos
                    }
                    arr
                } else null

                // 长句自动按自然断点折为均衡两行
                val visualLines = splitRhymeVisualLines(plain)
                val longestLine = visualLines.maxByOrNull { it.text.length }?.text ?: plain
                val fitted = fit(longestLine, if (visualLines.size > 1) 76f else 82f, 1020f, 600)
                val lineGap = fitted * 1.28f
                val families = if (face == FaceKind.Mono) MONO_FAMILIES else SERIF_FAMILIES

                fun argbWithAlpha(rgb: Int, a: Float): Int =
                    ((a.coerceIn(0f, 1f) * 255f).roundToInt() shl 24) or (rgb and 0x00FFFFFF)

                val lineLen = max(1, plain.length).toFloat()
                for ((lineIdx, vLine) in visualLines.withIndex()) {
                    val lineText = vLine.text
                    if (lineText.isBlank()) continue
                    val lineStart = vLine.startOffset
                    val lineEnd = lineStart + lineText.length
                    val lineSpans = spans.mapNotNull { sp ->
                        val s = max(sp.startChar, lineStart) - lineStart
                        val e = min(sp.endChar, lineEnd) - lineStart
                        if (e > s) sp.copy(startChar = s, endChar = e) else null
                    }
                    val lineCenterY = if (visualLines.size == 1) {
                        360f + (1f - enter) * 8f
                    } else {
                        val baseTop = 360f - lineGap * 0.5f + lineIdx * lineGap
                        baseTop + (1f - enter) * 8f
                    }

                    // 单层统一 Paragraph 排版，再用 ClipMode.DIFFERENCE 仅对押韵词本体施加精准重音抖动（绝无重影与错位）
                    val pStyle = ParagraphStyle()
                    val tempStyles = ArrayList<TextStyle>()
                    val para = ParagraphBuilder(pStyle, fontCollection).use { builder ->
                        var pos = 0
                        while (pos < lineText.length) {
                            val sp = lineSpans.firstOrNull { pos in it.startChar until it.endChar }
                            val segEnd = if (sp != null) {
                                sp.endChar
                            } else {
                                val nextSp = lineSpans.firstOrNull { it.startChar > pos }
                                nextSp?.startChar ?: lineText.length
                            }
                            if (charTrigger != null && sp == null) {
                                var subPos = pos
                                while (subPos < segEnd) {
                                    val tr = charTrigger[(lineStart + subPos).coerceIn(0, charTrigger.lastIndex)]
                                    var subEnd = subPos + 1
                                    while (subEnd < segEnd && abs(charTrigger[(lineStart + subEnd).coerceIn(0, charTrigger.lastIndex)] - tr) < 0.005f) {
                                        subEnd++
                                    }
                                    val vis = if (tr <= 0f) ease((p / 0.10f).coerceIn(0.35f, 1f)) else ease((p - tr) / 0.12f)
                                    val st = TextStyle()
                                        .setFontFamilies(families)
                                        .setFontSize(fitted.coerceAtLeast(1f))
                                        .setFontStyle(FontStyle.NORMAL.withWeight(400))
                                        .setColor(argbWithAlpha(ink, enter * vis * 0.86f))
                                    tempStyles += st
                                    builder.pushStyle(st)
                                    builder.addText(lineText.substring(subPos, subEnd))
                                    builder.popStyle()
                                    subPos = subEnd
                                }
                            } else if (sp != null) {
                                val tr = charTrigger?.get((lineStart + sp.startChar).coerceIn(0, charTrigger.lastIndex))
                                    ?: (0.06f + ((lineStart + sp.startChar) / lineLen) * 0.45f).coerceIn(0.06f, 0.56f)
                                val vis = if (charTrigger != null) ease((p - tr) / 0.11f) else enter
                                val st = TextStyle()
                                    .setFontFamilies(families)
                                    .setFontSize(fitted.coerceAtLeast(1f))
                                    .setFontStyle(FontStyle.NORMAL.withWeight(700))
                                    .setColor(argbWithAlpha(ink, vis))
                                tempStyles += st
                                builder.pushStyle(st)
                                builder.addText(lineText.substring(pos, segEnd))
                                builder.popStyle()
                            } else {
                                val st = TextStyle()
                                    .setFontFamilies(families)
                                    .setFontSize(fitted.coerceAtLeast(1f))
                                    .setFontStyle(FontStyle.NORMAL.withWeight(400))
                                    .setColor(argbWithAlpha(ink, enter * 0.86f))
                                tempStyles += st
                                builder.pushStyle(st)
                                builder.addText(lineText.substring(pos, segEnd))
                                builder.popStyle()
                            }
                            pos = segEnd
                        }
                        builder.build()
                    }
                    for (st in tempStyles) st.close()
                    pStyle.close()

                    para.use { layoutPara ->
                        layoutPara.layout(Float.POSITIVE_INFINITY)
                        val paraX = 640f - layoutPara.maxIntrinsicWidth * 0.5f
                        val paraY = lineCenterY - layoutPara.height * 0.5f
                        paintParagraphWithRhymeTremor(canvas, layoutPara, paraX, paraY, lineSpans, fitted, p, lineStart, lineLen, charTrigger)
                    }
                }
            }
        }
    }

    private fun buildParagraph(
        text: String,
        face: FaceKind,
        weight: Int,
        size: Float,
        color: Int,
    ): Paragraph {
        val style = TextStyle()
            .setFontFamilies(if (face == FaceKind.Mono) MONO_FAMILIES else SERIF_FAMILIES)
            .setFontSize(size.coerceAtLeast(1f))
            .setFontStyle(FontStyle.NORMAL.withWeight(weight))
            .setColor(color)
        val pStyle = ParagraphStyle()
        return ParagraphBuilder(pStyle, fontCollection).use { builder ->
            builder.pushStyle(style)
            builder.addText(text)
            builder.popStyle()
            builder.build()
        }.also {
            style.close()
            pStyle.close()
            it.layout(Float.POSITIVE_INFINITY)
        }
    }

    private fun measureWidth(text: String, face: FaceKind, weight: Int, size: Float): Float {
        if (text.isEmpty() || size <= 0f) return 0f
        val key = MeasureKey(text, face, weight, (size * 100f).roundToInt())
        widthCache[key]?.let { return it }
        val w = buildParagraph(text, face, weight, size, 0xFFFFFFFF.toInt()).use { it.maxIntrinsicWidth }
        widthCache[key] = w
        return w
    }

    private fun fillParagraphCentered(
        canvas: Canvas,
        text: String,
        face: FaceKind,
        weight: Int,
        size: Float,
        x: Float,
        y: Float,
        color: Int,
        alpha: Float = 1f,
        blur: Float = 0f,
    ) {
        if (text.isBlank() || size <= 0f || alpha <= 0.001f) return
        val localSpans = if (color == frameInk) resolveLocalRhymeSpans(text) else emptyList()
        val effectiveAlpha = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        val argb = (effectiveAlpha shl 24) or (color and 0x00FFFFFF)
        val needLayer = blur > 0.05f
        val layerSave = if (needLayer) {
            ImageFilter.makeBlur(blur, blur, FilterTileMode.DECAL).use { filter ->
                Paint().use { lp ->
                    lp.imageFilter = filter
                    canvas.saveLayer(null, lp)
                }
            }
        } else -1
        try {
            if (localSpans.isEmpty()) {
                buildParagraph(text, face, weight, size, argb).use { para ->
                    para.paint(canvas, x - para.maxIntrinsicWidth * 0.5f, y - para.height * 0.5f)
                }
            } else {
                paintSingleLayerRhymeParagraph(canvas, text, localSpans, face, weight, size, x, y, color, alpha)
            }
        } finally {
            if (layerSave >= 0) canvas.restoreToCount(layerSave)
        }
    }

    private fun fillParagraphLeft(
        canvas: Canvas,
        text: String,
        face: FaceKind,
        weight: Int,
        size: Float,
        leftX: Float,
        centerY: Float,
        color: Int,
        alpha: Float = 1f,
        blur: Float = 0f,
    ) {
        if (text.isBlank() || size <= 0f || alpha <= 0.001f) return
        val effectiveAlpha = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        val argb = (effectiveAlpha shl 24) or (color and 0x00FFFFFF)
        val needLayer = blur > 0.05f
        val layerSave = if (needLayer) {
            ImageFilter.makeBlur(blur, blur, FilterTileMode.DECAL).use { filter ->
                Paint().use { lp ->
                    lp.imageFilter = filter
                    canvas.saveLayer(null, lp)
                }
            }
        } else -1
        try {
            buildParagraph(text, face, weight, size, argb).use { para ->
                para.paint(canvas, leftX, centerY - para.height * 0.5f)
            }
        } finally {
            if (layerSave >= 0) canvas.restoreToCount(layerSave)
        }
    }

    private fun stamp(text: String, face: FaceKind, weight: Int, detail: Int): GlyphStamp {
        val key = StampKey(text, face, weight, detail)
        stampCache[key]?.let { return it }
        val nominal = measureWidth(text, face, weight, detail.toFloat())
        val pad = 12
        val ratio = min(1f, 1500f / max(1f, nominal))
        val px = detail * ratio
        val w = max(1, ceil(nominal * ratio).toInt() + 2 * pad)
        val h = max(1, ceil(px * 1.7f).toInt() + 2 * pad)

        val info = ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL)
        val raw = ByteArray(w * h * 4)
        Surface.makeRaster(info).use { surface ->
            val c = surface.canvas
            c.clear(0)
            buildParagraph(text, face, weight, px, 0xFFFFFFFF.toInt()).use { para ->
                para.paint(c, w * 0.5f - para.maxIntrinsicWidth * 0.5f, h * 0.5f - para.height * 0.5f)
            }
            surface.makeImageSnapshot().use { img ->
                org.jetbrains.skia.Bitmap().use { bmp ->
                    bmp.allocPixels(info)
                    img.readPixels(bmp, 0, 0)
                    val bytes = bmp.readPixels(info, w * 4, 0, 0)
                    if (bytes != null) {
                        System.arraycopy(bytes, 0, raw, 0, min(bytes.size, raw.size))
                    }
                }
            }
        }

        val alpha = ByteArray(w * h)
        var top = h
        var bottom = 0
        for (i in alpha.indices) {
            val a = raw[i * 4 + 3].toInt() and 0xFF
            alpha[i] = a.toByte()
            if (a > 127) {
                val y = i / w
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        return GlyphStamp(alpha, w, h, px, pad, top, bottom).also { stampCache[key] = it }
    }

    private fun inkRun(
        canvas: Canvas,
        text: String,
        face: FaceKind,
        weight: Int,
        size: Float,
        x: Float,
        y: Float,
        color: Int,
        style: FilmStyle,
        alpha: Float = 1f,
        shadowBlur: Float = 0f,
    ) {
        if (text.isBlank() || size <= 0f || alpha <= 0.001f) return
        val localSpans = if (color == frameInk) resolveLocalRhymeSpans(text) else emptyList()
        val wholeRhyme = localSpans.size == 1 && localSpans[0].startChar == 0 && localSpans[0].endChar == text.length
        val effectiveWeight = if (wholeRhyme) max(weight, 700) else weight

        val detail = if (style.punch != null || style.scan != null || style.hollowMix > 0.01f || style.crosshatch > 0.01f) 108 else 84
        val glyph = stamp(text, face, effectiveWeight, detail)
        val w = glyph.w
        val h = glyph.h
        val px = glyph.px
        val factor = size / px
        val sw = w * factor
        val sh = h * factor

        val maskKey = MaskKey(text, face, effectiveWeight, detail, color, style)
        val image = if (previousMaskKey == maskKey && previousImage != null) {
            previousImage!!
        } else {
            val built = buildInkImage(glyph, color, style)
            previousImage?.close()
            previousImage = built
            previousMaskKey = maskKey
            built
        }

        val src = Rect.makeWH(w.toFloat(), h.toFloat())
        val dst = Rect.makeXYWH(x - sw * 0.5f, y - sh * 0.5f, sw, sh)

        fun drawImageOnce() {
            if (shadowBlur > 0.05f) {
                val sigma = shadowBlur * 0.5f
                ImageFilter.makeDropShadow(0f, 0f, sigma, sigma, color, null, null).use { shadow ->
                    Paint().use { pnt ->
                        pnt.setAlphaf(alpha.coerceIn(0f, 1f))
                        pnt.imageFilter = shadow
                        canvas.drawImageRect(image, src, dst, SamplingMode.LINEAR, pnt, false)
                    }
                }
            } else {
                Paint().use { pnt ->
                    pnt.setAlphaf(alpha.coerceIn(0f, 1f))
                    canvas.drawImageRect(image, src, dst, SamplingMode.LINEAR, pnt, false)
                }
            }
        }

        if (localSpans.isEmpty()) {
            drawImageOnce()
            return
        }

        if (wholeRhyme) {
            // 整个词/单字本身是押韵重音词：单层原地胶片重音抖动，零重影零错位
            val sp = localSpans[0]
            val (jx, jy, rot) = rhymeTremor(sp.groupId, sp.startChar, frameProgress, 0.85f * sp.strength)
            val ts = canvas.save()
            canvas.translate(jx, jy)
            canvas.rotate(rot, x, y)
            drawImageOnce()
            canvas.restoreToCount(ts)
            return
        }

        // 整句中包含押韵词：用 ClipMode.DIFFERENCE 精确镂空切分同一张 inkRun 图层
        // 1) 非押韵部分静止留在原位；2) 押韵词区间独立微抖动 —— 严格单层像素，完整保留原手绘特效！
        val spanRects = ArrayList<Pair<RhymeSpan, Rect>>(localSpans.size)
        buildParagraph(text, face, effectiveWeight, size, 0xFFFFFFFF.toInt()).use { para ->
            val paraX = x - para.maxIntrinsicWidth * 0.5f
            val paraY = y - para.height * 0.5f
            for (sp in localSpans) {
                val boxes = para.getRectsForRange(sp.startChar, sp.endChar, RectHeightMode.TIGHT, RectWidthMode.TIGHT)
                if (boxes.isEmpty()) continue
                var minL = Float.POSITIVE_INFINITY
                var maxR = Float.NEGATIVE_INFINITY
                for (tb in boxes) {
                    if (tb.rect.left < minL) minL = tb.rect.left
                    if (tb.rect.right > maxR) maxR = tb.rect.right
                }
                if (minL.isFinite() && maxR > minL) {
                    spanRects += sp to Rect.makeLTRB(
                        paraX + minL - 1.5f,
                        dst.top - 8f,
                        paraX + maxR + 1.5f,
                        dst.bottom + 8f,
                    )
                }
            }
        }
        if (spanRects.isEmpty()) {
            drawImageOnce()
            return
        }

        // 1) 镂空押韵词后，绘制静止的非押韵正文
        val baseSave = canvas.save()
        for ((_, r) in spanRects) {
            canvas.clipRect(r, ClipMode.DIFFERENCE, false)
        }
        drawImageOnce()
        canvas.restoreToCount(baseSave)

        // 2) 为每个押韵词施加单层重音微抖动
        for ((idx, pair) in spanRects.withIndex()) {
            val (sp, r) = pair
            val cx = (r.left + r.right) * 0.5f
            val cy = y
            val (jx, jy, rot) = rhymeTremor(sp.groupId, idx, frameProgress, 0.85f * sp.strength)
            val ts = canvas.save()
            canvas.translate(jx, jy)
            canvas.rotate(rot, cx, cy)
            canvas.clipRect(r, ClipMode.INTERSECT, false)
            drawImageOnce()
            canvas.restoreToCount(ts)
        }
    }

    /** 将当前 cue 的押韵区间精准映射到任意子文本（整句、分句、单词或单字）。 */
    private fun resolveLocalRhymeSpans(text: String): List<RhymeSpan> {
        if (frameRhymeSpans.isEmpty() || text.isBlank()) return emptyList()
        activeGlyphRhyme?.let { gr ->
            return listOf(gr.copy(startChar = 0, endChar = text.length))
        }
        if (text == frameCueText) return frameRhymeSpans

        val out = ArrayList<RhymeSpan>(frameRhymeSpans.size)
        val trimmed = text.trim()
        val trimmedLower = trimmed.lowercase()
        for (sp in frameRhymeSpans) {
            if (sp.startChar < 0 || sp.endChar > frameCueText.length || sp.endChar <= sp.startChar) continue
            val phrase = frameCueText.substring(sp.startChar, sp.endChar)
            val idx = text.indexOf(phrase)
            if (idx >= 0) {
                out += sp.copy(startChar = idx, endChar = idx + phrase.length)
            } else if (trimmed.isNotEmpty() && phrase.length > trimmed.length) {
                // 当多词押韵（如 "cold to me"）被 Center/Step/Heavy 拆成单个词渲染时，命中该词本身
                val phraseLower = phrase.lowercase()
                val subIdx = phraseLower.indexOf(trimmedLower)
                val wordBoundaryOk = subIdx >= 0 &&
                    (subIdx == 0 || !phraseLower[subIdx - 1].isLetterOrDigit()) &&
                    (subIdx + trimmedLower.length == phraseLower.length || !phraseLower[subIdx + trimmedLower.length].isLetterOrDigit())
                if (wordBoundaryOk) {
                    val startInText = text.indexOf(trimmed).coerceAtLeast(0)
                    out += sp.copy(startChar = startInText, endChar = (startInText + trimmed.length).coerceAtMost(text.length))
                }
            }
        }
        if (out.size <= 1) return out
        out.sortBy { it.startChar }
        val dedup = ArrayList<RhymeSpan>(out.size)
        var cursor = 0
        for (sp in out) {
            val s = max(cursor, sp.startChar)
            val e = sp.endChar.coerceIn(s, text.length)
            if (e > s) {
                dedup += sp.copy(startChar = s, endChar = e)
                cursor = e
            }
        }
        return dedup
    }

    /**
     * 胶片级重音微抖动：按约 18~20fps 阶梯采样有机噪声，返回 (dx, dy, rotateDeg)。
     * 既有说唱重音的打击节奏感，又克制不晃眼。
     */
    private fun rhymeTremor(groupId: Int, salt: Int, progress: Float, amplitude: Float): Triple<Float, Float, Float> {
        val tick = floor(progress * 26f).toInt()
        val seedBase = groupId * 17 + salt * 31
        val nx = ClaudeFilmData.inkNoise(seedBase + 3, tick, 19) - 0.5f
        val ny = ClaudeFilmData.inkNoise(seedBase + 7, tick, 23) - 0.5f
        val nr = ClaudeFilmData.inkNoise(seedBase + 11, tick, 29) - 0.5f
        val amp = amplitude.coerceIn(0.25f, 1.35f)
        return Triple(nx * 8.2f * amp, ny * 6.4f * amp, nr * 3.4f * amp)
    }

    /**
     * 单层 Skia Paragraph + ClipMode.DIFFERENCE 精确切分抖动：
     * - 非押韵词完全静止在同一基线与字距上；
     * - 押韵词在精确原位按重音节奏微抖动；
     * - 严格单层绘制，绝不可能出现两层重影或位置错位。
     */
    private fun paintParagraphWithRhymeTremor(
        canvas: Canvas,
        layoutPara: Paragraph,
        paraX: Float,
        paraY: Float,
        spans: List<RhymeSpan>,
        fontSize: Float,
        progress: Float,
        lineStartOffset: Int = 0,
        totalLen: Float = 1f,
        charTrigger: FloatArray? = null,
    ) {
        if (spans.isEmpty()) {
            layoutPara.paint(canvas, paraX, paraY)
            return
        }
        val spanRects = ArrayList<Triple<RhymeSpan, Rect, Float>>(spans.size)
        for (sp in spans) {
            val boxes = layoutPara.getRectsForRange(sp.startChar, sp.endChar, RectHeightMode.TIGHT, RectWidthMode.TIGHT)
            if (boxes.isEmpty()) continue
            var minL = Float.POSITIVE_INFINITY
            var minT = Float.POSITIVE_INFINITY
            var maxR = Float.NEGATIVE_INFINITY
            var maxB = Float.NEGATIVE_INFINITY
            for (tb in boxes) {
                val r = tb.rect
                if (r.left < minL) minL = r.left
                if (r.top < minT) minT = r.top
                if (r.right > maxR) maxR = r.right
                if (r.bottom > maxB) maxB = r.bottom
            }
            if (!minL.isFinite() || maxR <= minL) continue
            val tr = charTrigger?.get((lineStartOffset + sp.startChar).coerceIn(0, charTrigger.lastIndex))
                ?: (0.06f + ((lineStartOffset + sp.startChar) / max(1f, totalLen)) * 0.45f).coerceIn(0.06f, 0.56f)
            val rect = Rect.makeLTRB(
                paraX + minL - 1.5f,
                paraY + minT - fontSize * 0.18f,
                paraX + maxR + 1.5f,
                paraY + maxB + fontSize * 0.18f,
            )
            spanRects += Triple(sp, rect, tr)
        }
        if (spanRects.isEmpty()) {
            layoutPara.paint(canvas, paraX, paraY)
            return
        }

        // 1) 镂空押韵词后，静止绘制非押韵文字
        val baseSave = canvas.save()
        for ((_, r, _) in spanRects) {
            canvas.clipRect(r, ClipMode.DIFFERENCE, false)
        }
        layoutPara.paint(canvas, paraX, paraY)
        canvas.restoreToCount(baseSave)

        // 2) 独立绘制每个押韵词并施加精准重音抖动
        for ((idx, item) in spanRects.withIndex()) {
            val (sp, r, tr) = item
            val impact = sin(clamp((progress - tr) / 0.28f) * kotlin.math.PI.toFloat())
            val amp = (0.72f + 0.48f * impact) * sp.strength
            val (jx, jy, rot) = rhymeTremor(sp.groupId, idx, progress, amp)
            val cx = (r.left + r.right) * 0.5f
            val cy = (r.top + r.bottom) * 0.5f
            val ts = canvas.save()
            canvas.translate(jx, jy)
            canvas.rotate(rot, cx, cy)
            canvas.clipRect(r, ClipMode.INTERSECT, false)
            layoutPara.paint(canvas, paraX, paraY)
            canvas.restoreToCount(ts)
        }
    }

    private fun paintSingleLayerRhymeParagraph(
        canvas: Canvas,
        text: String,
        spans: List<RhymeSpan>,
        face: FaceKind,
        weight: Int,
        size: Float,
        x: Float,
        y: Float,
        color: Int,
        alpha: Float,
    ) {
        val families = if (face == FaceKind.Mono) MONO_FAMILIES else SERIF_FAMILIES
        val pStyle = ParagraphStyle()
        val normalArgb = ((alpha.coerceIn(0f, 1f) * 255f).roundToInt() shl 24) or (color and 0x00FFFFFF)
        val normalStyle = TextStyle()
            .setFontFamilies(families)
            .setFontSize(size.coerceAtLeast(1f))
            .setFontStyle(FontStyle.NORMAL.withWeight(weight))
            .setColor(normalArgb)
        val boldStyle = TextStyle()
            .setFontFamilies(families)
            .setFontSize(size.coerceAtLeast(1f))
            .setFontStyle(FontStyle.NORMAL.withWeight(max(weight, 700)))
            .setColor(normalArgb)

        val para = ParagraphBuilder(pStyle, fontCollection).use { builder ->
            var pos = 0
            for (sp in spans) {
                val s = sp.startChar.coerceIn(pos, text.length)
                val e = sp.endChar.coerceIn(s, text.length)
                if (s > pos) {
                    builder.pushStyle(normalStyle)
                    builder.addText(text.substring(pos, s))
                    builder.popStyle()
                }
                if (e > s) {
                    builder.pushStyle(boldStyle)
                    builder.addText(text.substring(s, e))
                    builder.popStyle()
                }
                pos = e
            }
            if (pos < text.length) {
                builder.pushStyle(normalStyle)
                builder.addText(text.substring(pos))
                builder.popStyle()
            }
            builder.build()
        }
        normalStyle.close()
        boldStyle.close()
        pStyle.close()

        para.use { layoutPara ->
            layoutPara.layout(Float.POSITIVE_INFINITY)
            val paraX = x - layoutPara.maxIntrinsicWidth * 0.5f
            val paraY = y - layoutPara.height * 0.5f
            paintParagraphWithRhymeTremor(canvas, layoutPara, paraX, paraY, spans, size, frameProgress, 0, text.length.toFloat())
        }
    }

    private fun buildInkImage(glyph: GlyphStamp, color: Int, style: FilmStyle): Image {
        val alpha = glyph.alpha
        val w = glyph.w
        val h = glyph.h
        val px = glyph.px
        val pad = glyph.pad
        val top = glyph.top
        val bottom = glyph.bottom
        val totalBytes = w * h * 4
        if (rgbaScratch.size < totalBytes) rgbaScratch = ByteArray(totalBytes)
        val rgba = rgbaScratch
        java.util.Arrays.fill(rgba, 0, totalBytes, 0.toByte())

        val baseR = ((color ushr 16) and 0xFF).toFloat()
        val baseG = ((color ushr 8) and 0xFF).toFloat()
        val baseB = (color and 0xFF).toFloat()

        val trace = style.trace
        val seed = style.seed
        val punch = style.punch
        val scan = style.scan
        val hollowMix = style.hollowMix
        val bristleGap = style.bristleGap
        val crumble = style.crumble
        val crosshatch = style.crosshatch
        val featherExtra = style.featherExtra
        val chalkR = ((style.chalkRgb ushr 16) and 0xFF).toFloat()
        val chalkG = ((style.chalkRgb ushr 8) and 0xFF).toFloat()
        val chalkB = (style.chalkRgb and 0xFF).toFloat()
        if ((punch != null || hollowMix > 0.01f || crumble > 0.01f || crosshatch > 0.01f) && glyph.distance == null) {
            glyph.distance = ClaudeFilmData.signedInkDistance(alpha, w, h)
        }
        val distField = glyph.distance
        val punchField = punch?.let { ClaudeFilmData.punchFields[it.index.coerceIn(0, 19)] }
        val diffField = punch?.let { ClaudeFilmData.diffFields[it.index.coerceIn(0, 19)] }
        val scanField = scan?.let { ClaudeFilmData.scanFields[it.index.coerceIn(0, 19)] }

        fun sample(xx: Float, yy: Float): Float {
            if (xx < 0f || yy < 0f || xx >= w - 1 || yy >= h - 1) return 0f
            val ix = xx.toInt()
            val iy = yy.toInt()
            val fx = xx - ix
            val fy = yy - iy
            val j = iy * w + ix
            val a00 = (alpha[j].toInt() and 0xFF).toFloat()
            val a10 = (alpha[j + 1].toInt() and 0xFF).toFloat()
            val a01 = (alpha[j + w].toInt() and 0xFF).toFloat()
            val a11 = (alpha[j + w + 1].toInt() and 0xFF).toFloat()
            val t0 = a00 + (a10 - a00) * fx
            val t1 = a01 + (a11 - a01) * fx
            return (t0 + (t1 - t0) * fy) / 255f
        }

        val noiseA = ClaudeFilmData.inkNoise(seed, 1, 4) * 6.28f
        val noiseB = ClaudeFilmData.inkNoise(seed, 2, 4) * 6.28f
        val scale = px / 68f
        if (colXScratch.size < w) colXScratch = FloatArray(w)
        if (colYScratch.size < w) colYScratch = FloatArray(w)
        val colX = colXScratch
        val colY = colYScratch
        val innerW = max(1, w - pad * 2).toFloat()
        for (xx in 0 until w) {
            val u = clamp((xx - pad) / innerW)
            val fu = u * 6f
            val k = min(5, fu.toInt())
            colX[xx] = scale * (lerp(trace[k], trace[k + 1], fu - k) * 0.82f + 0.68f * sin(xx / (px * 0.21f) + noiseA))
            colY[xx] = scale * (trace[8] * 0.58f + 1.0f * sin(xx / (px * 0.31f) + noiseB))
        }

        val body = punch?.damage ?: 0f
        val direction = punch?.direction ?: 0f
        val severe = body > 0.9f
        val cosDir = cos(direction)
        val sinDir = sin(direction)
        val strength = clamp(trace[10] * 3.5f + style.stroke, -1.4f, 3f) * scale
        val dxStrength = abs(strength)
        val grain = punch?.grain ?: 0f
        val spanY = max(1, bottom - top).toFloat()

        for (yy in 2 until h - 2) {
            val v = (yy - h * 0.5f) / px
            val sway = sin(v * 11f + noiseA) * 0.57f * scale
            val tilt = if (severe) (if (direction > 2f) 0.52f else 0.17f) * v * px else 0f
            val vv = 0.132f + 0.736f * (yy - top) / spanY
            val rowOffset = yy * w
            for (xx in 2 until w - 2) {
                val u = clamp((xx - pad) / innerW)
                val ribbon = body * sin(u * 14f + v * 4f + direction) * px * 0.038f
                val windPush = if (crumble > 0.01f) u.pow(1.4f) * crumble * px * 0.18f * (ClaudeFilmData.inkNoise(xx ushr 1, yy ushr 1, seed + 9) - 0.22f) else 0f
                val windY = if (crumble > 0.01f) u.pow(1.5f) * crumble * px * 0.09f * sin(yy * 0.3f + seed) else 0f
                val sx = xx - colX[xx] - sway - ribbon - tilt - windPush
                val sy = yy - colY[xx] - body * sin(u * 17f + direction) * px * 0.032f - windY
                var a = sample(sx, sy)
                if (body > 0f && !severe) {
                    val bridge = body * px * 0.049f
                    a = max(a, max(0.94f * sample(sx + bridge, sy + bridge * 0.26f), 0.88f * sample(sx - bridge, sy)))
                }
                if (strength > 0.05f) {
                    a = max(a, max(sample(sx + dxStrength, sy), max(sample(sx - dxStrength, sy), sample(sx, sy + dxStrength))))
                } else if (strength < -0.05f) {
                    a = min(a, min(sample(sx + dxStrength, sy), sample(sx - dxStrength, sy)))
                }
                if (punch != null && body > 0f && distField != null && diffField != null) {
                    val xx0 = sx.roundToInt().coerceIn(0, w - 1)
                    val yy0 = sy.roundToInt().coerceIn(0, h - 1)
                    val dist = distField[yy0 * w + xx0]
                    if (abs(dist) < px * 0.14f) {
                        val delta = (ClaudeFilmData.sampleField(diffField, 144, 36, 0.033f + 0.934f * u, vv) * 255f - 128f) / 9f
                        val altered = clamp(0.5f + dist + delta * px * 0.026f)
                        a = lerp(a, altered, min(0.85f, body))
                    }
                }
                if (a < 0.003f) continue
                val noise = ClaudeFilmData.inkNoise(xx, yy, seed)
                var r = baseR
                var g = baseG
                var b = baseB
                if (punch != null && body > 0f && punchField != null) {
                    val d = body * px * if (severe) 0.12f else 0.068f
                    val along = sample(sx + d * cosDir, sy + d * sinDir)
                    val opposite = sample(sx - d * cosDir * 0.58f, sy - d * sinDir * 0.58f)
                    val coverage = ClaudeFilmData.sampleField(punchField, 48, 16, u, clamp(v + 0.51f))
                    val loss = clamp((1.04f - coverage) * 1.8f)
                    if (severe) {
                        val survive = clamp((along * 0.63f + opposite * 0.53f + coverage * 0.43f - 0.41f) * 2.8f)
                        a *= survive
                    } else {
                        a *= lerp(1f, clamp(along * 0.72f + opposite * 0.6f + noise * 0.12f), clamp(body * loss))
                    }
                }
                if (scan != null && scanField != null) {
                    val exposed = ClaudeFilmData.sampleField(
                        scanField, 32, 12,
                        lerp(0.5f - 0.40f * scan.width, 0.5f + 0.40f * scan.width, u),
                        0.52f + v * 0.47f,
                    )
                    val inside = min(
                        min(sample(sx - 2f, sy), sample(sx + 2f, sy)),
                        min(sample(sx, sy - 2f), sample(sx, sy + 2f)),
                    )
                    val t = clamp((exposed - 0.16f) * 2.5f + scan.bias)
                    a *= 1f - inside * (1f - t) * 0.85f
                    r = lerp(151f, r, t)
                    g = lerp(169f, g, t)
                    b = lerp(193f, b, t)
                }
                if (hollowMix > 0.01f && distField != null) {
                    val xx0 = sx.roundToInt().coerceIn(0, w - 1)
                    val yy0 = sy.roundToInt().coerceIn(0, h - 1)
                    val depth = distField[yy0 * w + xx0]
                    val rimWidth = max(1.7f, px * 0.036f)
                    if (depth > rimWidth) {
                        val fillWave = (1f - hollowMix) * (px * 0.16f)
                        if (depth > rimWidth + fillWave) {
                            val chGrain = ClaudeFilmData.inkNoise(xx ushr 1, yy ushr 1, seed + 5)
                            a *= lerp(1f, 0.11f + 0.14f * chGrain, hollowMix)
                            r = lerp(r, chalkR, hollowMix * 0.75f)
                            g = lerp(g, chalkG, hollowMix * 0.75f)
                            b = lerp(b, chalkB, hollowMix * 0.75f)
                        }
                    }
                }
                if (bristleGap > 0.01f) {
                    val streakY = floor((sy + sin(sx * 0.045f + noiseA) * 2.2f) * 0.85f).toInt()
                    val bristle = ClaudeFilmData.inkNoise(floor(sx * 0.08f).toInt(), streakY, seed + 17)
                    val threshold = bristleGap * (0.35f + 0.45f * u)
                    if (bristle < threshold && a < 0.96f) {
                        a *= 0.08f
                    } else if (bristle < threshold * 0.82f) {
                        a *= 0.16f
                    }
                }
                if (crumble > 0.01f) {
                    val localBreak = clamp((u - (1f - crumble * 1.25f)) * 2.4f)
                    if (localBreak > 0.01f) {
                        val cellN = ClaudeFilmData.inkNoise(xx ushr 1, yy ushr 1, seed + 31)
                        if (cellN < localBreak * 0.82f) a *= 0.05f
                    }
                }
                if (crosshatch > 0.01f && distField != null) {
                    val xx0 = sx.roundToInt().coerceIn(0, w - 1)
                    val yy0 = sy.roundToInt().coerceIn(0, h - 1)
                    val depth = distField[yy0 * w + xx0]
                    val spacing = max(4.2f, px * 0.085f)
                    val wobble = sin(sx * 0.11f + sy * 0.07f + noiseB) * 1.35f
                    val m1 = (((sx + sy + wobble) % spacing) + spacing) % spacing
                    val d1 = abs(m1 - spacing * 0.5f)
                    val sp2 = spacing * 1.25f
                    val m2 = (((sx - sy * 0.82f - wobble) % sp2) + sp2) % sp2
                    val d2 = abs(m2 - sp2 * 0.5f)
                    val onOutline = depth < max(1.5f, px * 0.028f)
                    val onHatch1 = d1 < 1.15f
                    val onHatch2 = crosshatch < 0.65f && d2 < 0.95f
                    val hatchMask = if (onOutline || onHatch1 || onHatch2) 1f else 0.06f
                    a *= lerp(1f, hatchMask, crosshatch)
                }
                val feather = (1f - a) * (0.11f + featherExtra) + 0.055f + grain + featherExtra * 0.25f
                a = clamp(a + (noise - 0.55f) * feather)
                val j = (rowOffset + xx) * 4
                rgba[j] = r.roundToInt().coerceIn(0, 255).toByte()
                rgba[j + 1] = g.roundToInt().coerceIn(0, 255).toByte()
                rgba[j + 2] = b.roundToInt().coerceIn(0, 255).toByte()
                rgba[j + 3] = (a * 255f).roundToInt().coerceIn(0, 255).toByte()
            }
        }

        val info = ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL)
        return Image.makeRaster(info, rgba.copyOf(totalBytes), w * 4)
    }

    override fun close() {
        previousImage?.close()
        previousImage = null
        previousMaskKey = null
        exposureSurface.close()
        fontCollection.close()
    }
}

private fun clamp(x: Float, lo: Float = 0f, hi: Float = 1f): Float = x.coerceIn(lo, hi)
private fun ease(v: Float): Float {
    val u = clamp(v)
    return u * u * (3f - 2f * u)
}
private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private data class RhymeVisualLine(val text: String, val startOffset: Int)

private fun rhymeAccentColor(groupId: Int, light: Boolean): Int {
    val palette = if (light) {
        intArrayOf(
            0xFFC65A38.toInt(),
            0xFFB87D28.toInt(),
            0xFF3D7D63.toInt(),
            0xFF3E6F9E.toInt(),
            0xFFA84B6E.toInt(),
            0xFFBC6539.toInt(),
        )
    } else {
        intArrayOf(
            0xFFEE8A67.toInt(),
            0xFFF2C272.toInt(),
            0xFF7ED8B2.toInt(),
            0xFF82BDF0.toInt(),
            0xFFE890B2.toInt(),
            0xFFF2A87A.toInt(),
        )
    }
    return palette[Math.floorMod(groupId, palette.size)]
}

/** 长押韵句按逗号/空格/中点拆成均衡两行，保留原始字符偏移以精准映射 rhymeSpans 与逐词时间。 */
private fun splitRhymeVisualLines(plain: String): List<RhymeVisualLine> {
    val hasCjk = plain.any { it.code in 0x4E00..0x9FFF }
    val threshold = if (hasCjk) 14 else 28
    if (plain.length <= threshold) return listOf(RhymeVisualLine(plain, 0))
    val mid = plain.length / 2
    // 优先在逗号/分号处拆分，其次在最接近中点的空格处拆分
    val punctIdx = plain.indices
        .filter { plain[it] in ",，;；、" && it in (plain.length / 4)..(plain.length * 3 / 4) }
        .minByOrNull { abs(it - mid) }
    val splitAt = when {
        punctIdx != null -> punctIdx + 1
        !hasCjk -> plain.indices
            .filter { plain[it] == ' ' && it in (plain.length / 4)..(plain.length * 3 / 4) }
            .minByOrNull { abs(it - mid) }
            ?.plus(1)
        else -> mid
    }
    if (splitAt == null || splitAt <= 1 || splitAt >= plain.length - 1) {
        return listOf(RhymeVisualLine(plain, 0))
    }
    val leftRaw = plain.substring(0, splitAt).trimEnd()
    var rightStart = splitAt
    while (rightStart < plain.length && plain[rightStart] == ' ') rightStart++
    val rightRaw = plain.substring(rightStart)
    if (leftRaw.isBlank() || rightRaw.isBlank()) return listOf(RhymeVisualLine(plain, 0))
    return listOf(
        RhymeVisualLine(leftRaw, 0),
        RhymeVisualLine(rightRaw, rightStart),
    )
}

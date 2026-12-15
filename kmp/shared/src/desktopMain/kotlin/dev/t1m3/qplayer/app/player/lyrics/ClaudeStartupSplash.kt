package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle
import org.jetbrains.skia.paragraph.TextStyle
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val CLAUDE_STARTUP_DURATION_MS = 2450L
internal const val CLAUDE_STARTUP_PHASE1_FRAC = 0.60f

private const val SPLASH_WORD = "QPlayer"
private const val APERTURE_CHAR_INDEX = 5 // 'e' in "QPlayer"

// 复刻参考包 render/renderer.js 中 Anthropic 原版 glyph 特效的单色矢量符号序列。
private val SPLASH_SYMBOLS = arrayOf("∕", "✤", "⚘", "✣", "✿", "∖", "❮")

// 对应参考包 glyph 特效的逐位揭示与落定时序。
private val GLYPH_REVEAL = floatArrayOf(0.00f, 0.13f, 0.24f, 0.35f, 0.46f, 0.56f, 0.65f)
private val GLYPH_SETTLE = floatArrayOf(0.18f, 0.33f, 0.45f, 0.55f, 0.65f, 0.74f, 0.82f)

private val SPLASH_SERIF_FAMILIES = arrayOf(
    "Georgia", "Times New Roman", "Noto Serif SC", "Noto Serif CJK SC",
    "Source Han Serif SC", "Source Han Serif CN", "serif",
)
// 单色矢量符号优先命中 Segoe UI Symbol / Cambria Math，避免被系统回退为彩色 emoji。
private val SPLASH_SYMBOL_FAMILIES = arrayOf(
    "Segoe UI Symbol", "Cambria Math", "Georgia", "DejaVu Serif", "Noto Serif SC", "serif",
)

/** 根据启动动画总进度（0..1）计算底层应用界面的高斯模糊半径。 */
fun claudeStartupBlurDp(progress: Float): Dp {
    val p = progress.coerceIn(0f, 1f)
    if (p <= CLAUDE_STARTUP_PHASE1_FRAC) return 24.dp
    val open = splashEaseInOutCubic((p - CLAUDE_STARTUP_PHASE1_FRAC) / (1f - CLAUDE_STARTUP_PHASE1_FRAC))
    val clear = splashSmoothstep(0.06f, 0.90f, open)
    val radius = 24f * (1f - clear).pow(1.4f)
    return if (radius < 0.25f) 0.dp else radius.dp
}

@Stable
class ClaudeStartupSplashState(initialActive: Boolean) {
    var active by mutableStateOf(initialActive)
        internal set
    var progress by mutableFloatStateOf(if (initialActive) 0f else 1f)
        internal set

    val blurDp: Dp
        get() = if (active) claudeStartupBlurDp(progress) else 0.dp

    fun skip() {
        progress = 1f
        active = false
    }
}

/** 仅在 Claude 模式冷启动时播放一次启动动画，完成后自动卸载。 */
@Composable
fun rememberClaudeStartupSplash(enabled: Boolean): ClaudeStartupSplashState {
    val state = remember { ClaudeStartupSplashState(enabled) }
    LaunchedEffect(state) {
        if (!state.active) return@LaunchedEffect
        // 让底层真实应用界面先完成首帧排版绘制，再启动时钟。
        withFrameNanos {}
        withFrameNanos {}
        val startNanos = withFrameNanos { it }
        val durationNanos = CLAUDE_STARTUP_DURATION_MS * 1_000_000f
        while (state.active) {
            val now = withFrameNanos { it }
            val next = ((now - startNanos) / durationNanos).coerceIn(0f, 1f)
            state.progress = next
            if (next >= 1f) {
                state.active = false
                break
            }
        }
    }
    return state
}

internal data class SplashApertureGeometry(
    val open: Float,
    val zoom: Float,
    val pivotX: Float,
    val pivotY: Float,
    val targetX: Float,
    val targetY: Float,
    val textAlpha: Float,
    val veilAlpha: Float,
    val borderAlpha: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerRadius: Float,
)

internal fun computeSplashAperture(
    width: Float,
    height: Float,
    progress: Float,
    eCenterX0: Float,
    eCenterY0: Float,
    eWidth: Float,
    eHeight: Float,
    dark: Boolean,
): SplashApertureGeometry {
    val p = progress.coerceIn(0f, 1f)
    val baseVeil = if (dark) 0.64f else 0.60f
    if (p <= CLAUDE_STARTUP_PHASE1_FRAC) {
        return SplashApertureGeometry(
            open = 0f,
            zoom = 1f,
            pivotX = eCenterX0,
            pivotY = eCenterY0,
            targetX = eCenterX0,
            targetY = eCenterY0,
            textAlpha = 1f,
            veilAlpha = baseVeil,
            borderAlpha = 0f,
            left = eCenterX0,
            top = eCenterY0,
            right = eCenterX0,
            bottom = eCenterY0,
            cornerRadius = 0f,
        )
    }

    val phase2 = ((p - CLAUDE_STARTUP_PHASE1_FRAC) / (1f - CLAUDE_STARTUP_PHASE1_FRAC)).coerceIn(0f, 1f)
    val open = splashEaseInOutCubic(phase2)
    val cx = width * 0.5f
    val cy = height * 0.5f

    // 以字母 'e' 的真实光学中心为镜头锚点，向屏幕正中平滑牵引并加速穿透放大。
    val pull = splashSmoothstep(0f, 0.55f, open)
    val targetX = splashLerp(eCenterX0, cx, pull)
    val targetY = splashLerp(eCenterY0, cy, pull)
    val zoom = 1f + open * 1.8f + open.pow(2.55f) * 26f

    // 抠窗从 'e' 内部中心出生，先完整吞没 'e' 本体轮廓，随后在 open=0.84 前彻底覆盖全屏四角（留足余量）。
    val coverProgress = splashSmoothstep(0f, 0.84f, open)
    val expand = coverProgress.pow(1.9f)
    val fullHalfSpan = hypot(width, height) * 0.72f
    val birthHalfW = eWidth * 0.44f * zoom * splashSmoothstep(0f, 0.22f, open)
    val birthHalfH = eHeight * 0.44f * zoom * splashSmoothstep(0f, 0.22f, open)
    val halfW = max(birthHalfW, splashLerp(0f, fullHalfSpan, expand))
    val halfH = max(birthHalfH, splashLerp(0f, fullHalfSpan, expand))

    // 初期呈贴合小写 'e' 轮廓的椭圆/圆角窗，撑开至屏幕外缘时平滑过渡为直角，确保四角零残留。
    val roundness = (1f - splashSmoothstep(0.32f, 0.78f, open)).coerceIn(0f, 1f)
    val cornerRadius = min(halfW, halfH) * roundness

    val textAlpha = (1f - splashSmoothstep(0.42f, 0.78f, open)).coerceIn(0f, 1f)
    val veilAlpha = baseVeil * (1f - splashSmoothstep(0.76f, 0.94f, open))
    val borderAlpha = (sin(open * PI).toFloat() * 0.28f * splashSmoothstep(0.02f, 0.14f, open)).coerceIn(0f, 1f)

    return SplashApertureGeometry(
        open = open,
        zoom = zoom,
        pivotX = eCenterX0,
        pivotY = eCenterY0,
        targetX = targetX,
        targetY = targetY,
        textAlpha = textAlpha,
        veilAlpha = veilAlpha,
        borderAlpha = borderAlpha,
        left = targetX - halfW,
        top = targetY - halfH,
        right = targetX + halfW,
        bottom = targetY + halfH,
        cornerRadius = cornerRadius,
    )
}

internal class ClaudeStartupGlyphPainter : AutoCloseable {
    private val fontCollection = FontCollection().apply {
        setDefaultFontManager(FontMgr.default)
    }

    private var cachedFontSizeMilli = -1
    private var cachedWordWidth = 0f
    private var cachedWordHeight = 0f
    private var cachedBaseline = 0f
    private var cachedCharCenters = FloatArray(SPLASH_WORD.length)
    private var cachedEWidth = 0f

    private fun ensureLayout(fontSize: Float) {
        val key = (fontSize * 100f).roundToInt()
        if (key == cachedFontSizeMilli) return
        cachedFontSizeMilli = key

        buildWordParagraph(SPLASH_WORD, fontSize, 0xFF000000.toInt()).use { full ->
            cachedWordWidth = full.maxIntrinsicWidth
            cachedWordHeight = full.height
            cachedBaseline = full.alphabeticBaseline
        }

        val prefixes = FloatArray(SPLASH_WORD.length)
        for (i in SPLASH_WORD.indices) {
            buildWordParagraph(SPLASH_WORD.substring(0, i + 1), fontSize, 0xFF000000.toInt()).use { p ->
                prefixes[i] = p.maxIntrinsicWidth
            }
        }
        val centers = FloatArray(SPLASH_WORD.length)
        for (i in SPLASH_WORD.indices) {
            val left = if (i == 0) 0f else prefixes[i - 1]
            val right = prefixes[i]
            centers[i] = (left + right) * 0.5f
        }
        cachedCharCenters = centers
        val eLeft = prefixes[APERTURE_CHAR_INDEX - 1]
        val eRight = prefixes[APERTURE_CHAR_INDEX]
        cachedEWidth = max(fontSize * 0.36f, eRight - eLeft)
    }

    fun fontSizeFor(width: Float, height: Float): Float =
        min(width * 0.095f, height * 0.145f).coerceIn(52f, 118f)

    fun eCenterX(width: Float, fontSize: Float): Float {
        ensureLayout(fontSize)
        val wordLeft = width * 0.5f - cachedWordWidth * 0.5f
        return wordLeft + cachedCharCenters[APERTURE_CHAR_INDEX]
    }

    /** 小写字母 'e' 在屏幕上的真实视觉垂直中心（位于基线上方约 0.25 * fontSize）。 */
    fun eCenterY(height: Float, fontSize: Float): Float {
        ensureLayout(fontSize)
        val wordTop = height * 0.5f - cachedWordHeight * 0.5f
        val baselineY = wordTop + cachedBaseline
        return baselineY - fontSize * 0.25f
    }

    fun eWidth(fontSize: Float): Float {
        ensureLayout(fontSize)
        return cachedEWidth
    }

    fun eHeight(fontSize: Float): Float = fontSize * 0.52f

    fun drawStageText(
        canvas: SkiaCanvas,
        width: Float,
        height: Float,
        progress: Float,
        inkArgb: Int,
        geometry: SplashApertureGeometry,
    ) {
        val fontSize = fontSizeFor(width, height)
        ensureLayout(fontSize)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val wordLeft = cx - cachedWordWidth * 0.5f
        val wordTop = cy - cachedWordHeight * 0.5f
        val baselineY = wordTop + cachedBaseline

        val p = progress.coerceIn(0f, 1f)
        if (p <= CLAUDE_STARTUP_PHASE1_FRAC) {
            val p1 = (p / CLAUDE_STARTUP_PHASE1_FRAC).coerceIn(0f, 1f)
            val allSettled = p1 >= GLYPH_SETTLE.last()
            if (allSettled) {
                buildWordParagraph(SPLASH_WORD, fontSize, inkArgb).use { full ->
                    full.paint(canvas, wordLeft, wordTop)
                }
            } else {
                val capMidY = baselineY - fontSize * 0.34f
                for (i in SPLASH_WORD.indices) {
                    if (p1 < GLYPH_REVEAL[i]) continue
                    val slotX = wordLeft + cachedCharCenters[i]
                    if (p1 >= GLYPH_SETTLE[i]) {
                        buildWordParagraph(SPLASH_WORD[i].toString(), fontSize, inkArgb).use { glyph ->
                            val gx = slotX - glyph.maxIntrinsicWidth * 0.5f
                            val gy = baselineY - glyph.alphabeticBaseline
                            glyph.paint(canvas, gx, gy)
                        }
                    } else {
                        buildSymbolParagraph(SPLASH_SYMBOLS[i], fontSize * 0.90f, inkArgb).use { sym ->
                            val sx = slotX - sym.maxIntrinsicWidth * 0.5f
                            val sy = capMidY - sym.height * 0.5f
                            sym.paint(canvas, sx, sy)
                        }
                    }
                }
                if (p1 < 0.76f) {
                    val exposed = GLYPH_REVEAL.count { it <= p1 }.toFloat() / SPLASH_WORD.length.toFloat()
                    val cursorX = wordLeft + cachedWordWidth * exposed + fontSize * 0.24f
                    buildSymbolParagraph("∖", fontSize * 0.96f, inkArgb).use { slash ->
                        slash.paint(canvas, cursorX - slash.maxIntrinsicWidth * 0.5f, capMidY - slash.height * 0.5f)
                    }
                }
            }
            return
        }

        if (geometry.textAlpha <= 0.005f) return
        val alphaByte = (geometry.textAlpha.coerceIn(0f, 1f) * 255f).roundToInt()
        val effectiveInk = (alphaByte shl 24) or (inkArgb and 0x00FFFFFF)
        canvas.save()
        canvas.translate(geometry.targetX, geometry.targetY)
        canvas.scale(geometry.zoom, geometry.zoom)
        canvas.translate(-geometry.pivotX, -geometry.pivotY)
        buildWordParagraph(SPLASH_WORD, fontSize, effectiveInk).use { full ->
            full.paint(canvas, wordLeft, wordTop)
        }
        canvas.restore()
    }

    private fun buildWordParagraph(text: String, size: Float, argb: Int): Paragraph {
        val pStyle = ParagraphStyle()
        val tStyle = TextStyle().apply {
            this.fontFamilies = SPLASH_SERIF_FAMILIES
            this.fontSize = size
            this.fontStyle = FontStyle.NORMAL.withWeight(750)
            this.color = argb
        }
        return ParagraphBuilder(pStyle, fontCollection).use { builder ->
            builder.pushStyle(tStyle)
            builder.addText(text)
            builder.build().also { it.layout(Float.POSITIVE_INFINITY) }
        }
    }

    private fun buildSymbolParagraph(symbol: String, size: Float, argb: Int): Paragraph {
        val pStyle = ParagraphStyle()
        val tStyle = TextStyle().apply {
            this.fontFamilies = SPLASH_SYMBOL_FAMILIES
            this.fontSize = size
            this.fontStyle = FontStyle.NORMAL.withWeight(700)
            this.color = argb
        }
        return ParagraphBuilder(pStyle, fontCollection).use { builder ->
            builder.pushStyle(tStyle)
            builder.addText(symbol)
            builder.build().also { it.layout(Float.POSITIVE_INFINITY) }
        }
    }

    override fun close() {
        fontCollection.close()
    }
}

/**
 * Claude 模式专属启动遮罩：
 * 1) 阶段一：在实时高斯模糊的应用界面之上，QPlayer 从 Anthropic 原版单色符号逐位展开落定；
 * 2) 阶段二：以字母 e 的光学中心为镜头锚点深推放大并完整开窗穿入清晰的应用界面。
 */
@Composable
fun ClaudeStartupOverlay(
    progress: Float,
    dark: Boolean,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val painter = remember { ClaudeStartupGlyphPainter() }
    DisposableEffect(painter) {
        onDispose { painter.close() }
    }
    val veilColor = if (dark) Color(0xFF192722) else Color(0xFFF3F4EF)
    val inkColor = if (dark) Color(0xFFFFFAF3) else Color(0xFF141413)
    val rimColor = if (dark) Color(0xFFE08667) else Color(0xFFD97757)
    val aperturePath = remember { Path() }

    Canvas(
        modifier
            .fillMaxSize()
            .pointerInput(onSkip) { detectTapGestures { onSkip() } }
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
    ) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val fontSize = painter.fontSizeFor(w, h)
        val eCenterX = painter.eCenterX(w, fontSize)
        val eCenterY = painter.eCenterY(h, fontSize)
        val eW = painter.eWidth(fontSize)
        val eH = painter.eHeight(fontSize)
        val geom = computeSplashAperture(w, h, progress, eCenterX, eCenterY, eW, eH, dark)

        if (geom.veilAlpha > 0.004f) {
            drawRect(veilColor.copy(alpha = geom.veilAlpha))
        }

        painter.drawStageText(
            canvas = drawContext.canvas.skiaCanvas,
            width = w,
            height = h,
            progress = progress,
            inkArgb = inkColor.toArgb(),
            geometry = geom,
        )

        if (geom.open > 0.001f) {
            aperturePath.reset()
            aperturePath.addRoundRect(
                RoundRect(
                    rect = Rect(geom.left, geom.top, geom.right, geom.bottom),
                    cornerRadius = CornerRadius(geom.cornerRadius, geom.cornerRadius),
                ),
            )
            drawPath(
                path = aperturePath,
                color = Color.Black,
                blendMode = BlendMode.DstOut,
            )
            if (geom.borderAlpha > 0.005f) {
                drawPath(
                    path = aperturePath,
                    color = rimColor.copy(alpha = geom.borderAlpha),
                    style = Stroke(width = 2f),
                )
            }
        }
    }
}

private fun splashLerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun splashSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun splashEaseInOutCubic(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3f) * 0.5f
}

package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.LocalClaudeSerif
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.lyrics.LyricFluidBackdrop
import dev.t1m3.qplayer.app.player.LocalMotionArtwork
import dev.t1m3.qplayer.app.player.LyricCreditBand
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.player.LyricScene
import dev.t1m3.qplayer.app.player.lyricBackdropTransition
import dev.t1m3.qplayer.settings.SettingsCatalog
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import kotlin.math.max
import kotlin.math.roundToInt

val ClaudeLyricScene = LyricScene(
    captionStage = true,
    backdrop = { playback, bridge, active, frozen ->
        if (active) {
            val settings by bridge.settings.state.collectAsState()
            val theme = ClaudePaperTheme.fromIndex(settings.int(CLAUDE_BG_SETTING_KEY, 0))
            when (theme) {
                ClaudePaperTheme.MirrorCover -> {
                    MirroredCoverImmersiveBackdrop(
                        playback = playback,
                        active = active && !frozen,
                        modifier = Modifier.fillMaxSize().lyricBackdropTransition(),
                    )
                }
                ClaudePaperTheme.Fluid -> {
                    val trackKey = remember(playback.title, playback.coverUrl) {
                        "${playback.title}|${playback.coverUrl}"
                    }
                    LyricFluidBackdrop(
                        cover = playback.cover,
                        coverLoading = playback.coverLoading,
                        trackKey = trackKey,
                        style = settings.int(SettingsCatalog.BG_STYLE_KEY, SettingsCatalog.BG_STYLE_MESH_GRADIENT),
                        staticMode = settings.int(SettingsCatalog.BG_MODE_KEY) == 1,
                        saturation = settings.int(SettingsCatalog.BG_SATURATION_KEY, 100),
                        modifier = Modifier.fillMaxSize().lyricBackdropTransition(),
                        active = active,
                        frozen = frozen,
                    )
                }
                else -> {
                    Box(Modifier.fillMaxSize().lyricBackdropTransition().background(Color(theme.paperArgb)))
                }
            }
        }
    },
    content = { playback, lyrics, bridge, motion ->
        ClaudeStage(bridge as ControllerBridge, playback, lyrics, motion)
    },
)

/**
 * 沉浸式镜像封面背景：
 * - 中央为占满上下高度的 1:1 放大动态/静态封面（居中放置）；
 * - 左右两侧空余区域通过同一张 GPU 录制图层水平镜像无缝延展（单解码器零额外开销），
 *   并在拼接边缘叠加薄渐进模糊自然过渡；
 * - 整体页面覆以轻柔全局模糊与暗部压暗层，确保前景手绘动态歌词清晰通透。
 */
@Composable
private fun MirroredCoverImmersiveBackdrop(
    playback: PlaybackState,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val coverSource = playback.coverPath.ifEmpty { playback.coverUrl }
    val motionArtwork = if (active) LocalMotionArtwork.current else null
    val coverLayer = rememberGraphicsLayer()

    BoxWithConstraints(modifier.background(Color(0xFF111113)).clipToBounds()) {
        val wide = maxWidth > maxHeight
        val centerSize = if (wide) maxHeight else maxWidth

        // 单源 GPU 录制当前静态/动态封面（仅运行一份动态封面解码器，左右镜像与中央完全同步）
        Box(
            Modifier
                .align(Alignment.Center)
                .size(centerSize)
                .drawWithContent {
                    coverLayer.record {
                        this@drawWithContent.drawContent()
                    }
                },
        ) {
            CoverImage(
                source = coverSource,
                modifier = Modifier.fillMaxSize(),
                radius = 0.dp,
                icon = "music_note",
                iconSize = 72.dp,
                crop = true,
            )
            motionArtwork?.invoke(playback, Modifier.fillMaxSize())
        }

        // 整体柔焦画布（包含左右镜像模糊翼 + 边缘羽化融合的中央封面）
        Box(
            Modifier
                .fillMaxSize()
                .blur(16.dp, BlurredEdgeTreatment.Unbounded),
        ) {
            if (wide) {
                // 底层：左右无缝水平镜像翼 + 较厚渐进模糊，同时垫底平滑承接中央边缘羽化
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .blur(26.dp, BlurredEdgeTreatment.Unbounded),
                ) {
                    val c = size.height
                    val leftEdge = (size.width - c) * 0.5f
                    val rightEdge = leftEdge + c
                    val sideW = leftEdge.coerceAtLeast(0f)

                    // 中央柔焦底（避免羽化区透黑）
                    withTransform({ translate(left = leftEdge, top = 0f) }) {
                        drawLayer(coverLayer)
                    }

                    if (sideW > 0.5f) {
                        val wingScaleX = (sideW / c).coerceAtLeast(1f)
                        // 左侧水平镜像：原图左边缘(x=0)经 scaleX=-1 映射到右侧，恰好在 leftEdge 与中央左缘无缝对接
                        withTransform({
                            translate(left = leftEdge, top = 0f)
                            scale(scaleX = -wingScaleX, scaleY = 1f, pivot = Offset.Zero)
                        }) {
                            drawLayer(coverLayer)
                        }
                        // 右侧水平镜像：原图右边缘(x=c)经 scaleX=-1 映射到左侧，恰好在 rightEdge 与中央右缘无缝对接
                        withTransform({
                            translate(left = rightEdge + c * wingScaleX, top = 0f)
                            scale(scaleX = -wingScaleX, scaleY = 1f, pivot = Offset.Zero)
                        }) {
                            drawLayer(coverLayer)
                        }
                    }
                }

                // 顶层：中央清晰主体（左右边缘 14% 柔和渐变羽化，自然融入两侧镜像渐进模糊）
                Canvas(
                    Modifier
                        .align(Alignment.Center)
                        .size(centerSize)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
                ) {
                    drawLayer(coverLayer)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0.00f to Color.Transparent,
                            0.14f to Color.Black,
                            0.86f to Color.Black,
                            1.00f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            } else {
                // 竖屏回退：放大封面等比铺满
                Canvas(Modifier.fillMaxSize()) {
                    val scale = maxOf(size.width / size.height, size.height / size.width).coerceAtLeast(1f)
                    val s = minOf(size.width, size.height)
                    val dx = (size.width - s * scale) * 0.5f
                    val dy = (size.height - s * scale) * 0.5f
                    withTransform({
                        translate(left = dx, top = dy)
                        scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
                    }) {
                        drawLayer(coverLayer)
                    }
                }
            }
        }

        // 轻柔暗幕 + 径向暗角，保证浅色手绘歌词在任意亮暗封面上都具备极高可读性
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x52101012))
                .background(
                    Brush.radialGradient(
                        0.0f to Color(0x14000000),
                        0.72f to Color(0x36000000),
                        1.0f to Color(0x66000000),
                    ),
                ),
        )
    }
}

@Composable
private fun ClaudeStage(
    bridge: ControllerBridge,
    playback: PlaybackState,
    lyrics: LyricsState,
    motion: LyricMotion,
) {
    val settings by bridge.settings.state.collectAsState()
    val theme = ClaudePaperTheme.fromIndex(settings.int(CLAUDE_BG_SETTING_KEY, 0))
    val timeline by bridge.lyricRenderTimeline.collectAsState()
    val rows = timeline?.rows.orEmpty()
    val track = playback.currentMediaId.ifEmpty { playback.title + "|" + playback.artist }
    val breakLabel = bridge.text("lyric.caption.interlude")
    val captionTimeline = remember(rows, track, playback.durationMs, breakLabel) {
        planClaudeTimeline(rows, playback.durationMs, track.hashCode(), breakLabel)
    }
    val cues = captionTimeline.main
    val playbackMs = remember(bridge) {
        mutableLongStateOf(bridge.lyricRenderClock.value.positionAt(System.nanoTime()))
    }
    val ms = rememberCaptionPosition(playbackMs, lyrics.lyricOffsetMs)
    LaunchedEffect(bridge, captionTimeline) {
        bridge.lyricRenderClock.collectLatest { clock ->
            playbackMs.longValue = clock.positionAt(System.nanoTime())
            if (!clock.running || (cues.isEmpty() && captionTimeline.backing.isEmpty())) return@collectLatest
            while (true) {
                withFrameNanos { now -> playbackMs.longValue = clock.positionAt(now) }
            }
        }
    }
    val cue by remember(cues) { derivedStateOf { cues.captionAt(ms.longValue) } }
    val activeBacking by remember(captionTimeline) { derivedStateOf { captionTimeline.backingAt(ms.longValue) } }
    SideEffect {
        motion.lightChrome = theme.light
    }
    DisposableEffect(motion) {
        onDispose { motion.lightChrome = false }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .then(
                if (theme.transparentPaper) Modifier
                else Modifier.background(Color(theme.paperArgb)),
            ),
    ) {
        val wide = maxWidth >= 620.dp && maxWidth > maxHeight
        // 所有动效严格收束在屏幕中央安全框内（宽屏居中 75% 宽，避开顶栏与底部居中悬浮胶囊）。
        val horizontalPad = if (wide) maxWidth * 0.125f else maxOf(20.dp, maxWidth * 0.08f)
        val topPad = if (wide) maxOf(56.dp, maxHeight * 0.13f) else 116.dp
        val creditBand = if (lyrics.attribution == null) 0.dp else LyricCreditBand
        val bottomPad = (if (wide) maxOf(88.dp, maxHeight * 0.12f) else 96.dp) + creditBand
        val bounds = Modifier
            .fillMaxSize()
            .padding(start = horizontalPad, end = horizontalPad, top = topPad, bottom = bottomPad)
        val sideTopInset = if (wide) maxOf(54.dp, maxHeight * 0.11f) else 28.dp
        val sideHorizInset = if (wide) maxOf(64.dp, maxWidth * 0.08f) else 18.dp
        Box(bounds) {
            cue?.let { activeCue ->
                CaptionFrame(activeCue, ms, Modifier.fillMaxSize(), theme)
                val preBreak = activeCue.preBreakText
                if (activeCue.kind == CaptionKind.Break && !preBreak.isNullOrBlank()) {
                    PreBreakCaptionOverlay(
                        text = preBreak,
                        cue = activeCue,
                        ms = ms,
                        theme = theme,
                        wide = wide,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = sideTopInset, start = sideHorizInset),
                    )
                }
            }
            if (activeBacking.isNotEmpty()) {
                BackingCaptionOverlay(
                    items = activeBacking,
                    ms = ms,
                    theme = theme,
                    wide = wide,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = sideTopInset, end = sideHorizInset),
                )
            }
        }
    }
}

@Composable
internal fun rememberCaptionPosition(playbackMs: LongState, offsetMs: Int): LongState {
    val offset by rememberUpdatedState(offsetMs)
    return remember(playbackMs) {
        object : LongState {
            override val longValue: Long get() = playbackMs.longValue - offset
        }
    }
}

@Composable
private fun PreBreakCaptionOverlay(
    text: String,
    cue: CaptionCue,
    ms: LongState,
    theme: ClaudePaperTheme,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val serif = LocalClaudeSerif.current
    val ink = Color(theme.inkArgb)
    val now = ms.longValue
    val fadeIn = ((now - cue.start).toFloat() / 260f).coerceIn(0f, 1f)
    val fadeOut = ((cue.end - now).toFloat() / 260f).coerceIn(0f, 1f)
    val alpha = minOf(fadeIn, fadeOut) * 0.64f
    val risePx = (1f - fadeIn) * 6f
    BasicText(
        text = text,
        style = uiText(if (wide) 18.sp else 14.sp, color = ink).copy(
            fontFamily = serif,
            textAlign = TextAlign.Start,
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .widthIn(max = if (wide) 420.dp else 260.dp)
            .graphicsLayer {
                this.alpha = alpha
                translationY = risePx
            },
    )
}

@Composable
private fun BackingCaptionOverlay(
    items: List<BackingCaptionCue>,
    ms: LongState,
    theme: ClaudePaperTheme,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val serif = LocalClaudeSerif.current
    val ink = Color(theme.inkArgb)
    val now = ms.longValue
    Column(
        modifier = modifier.widthIn(max = if (wide) 420.dp else 260.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (item in items.takeLast(2)) {
            val fadeIn = ((now - item.start).toFloat() / 180f).coerceIn(0f, 1f)
            val fadeOut = ((item.end - now).toFloat() / 180f).coerceIn(0f, 1f)
            val alpha = minOf(fadeIn, fadeOut) * 0.72f
            val risePx = (1f - fadeIn) * 8f
            BasicText(
                text = item.text,
                style = uiText(if (wide) 18.sp else 14.sp, color = ink).copy(
                    fontFamily = serif,
                    fontStyle = FontStyle.Italic,
                    textAlign = TextAlign.End,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    this.alpha = alpha
                    translationY = risePx
                },
            )
        }
    }
}

private class CachedFrameSurface : AutoCloseable {
    private var surface: Surface? = null
    private var snapshot: Image? = null
    private var surfaceW = 0
    private var surfaceH = 0
    private var cachedCue: CaptionCue? = null
    private var cachedStep = -1
    private var cachedTheme: ClaudePaperTheme? = null

    fun frameImage(
        renderer: ClaudeFilmRenderer,
        cue: CaptionCue,
        step: Int,
        width: Int,
        height: Int,
        theme: ClaudePaperTheme,
    ): Image {
        val existing = snapshot
        if (existing != null &&
            cachedCue == cue &&
            cachedStep == step &&
            cachedTheme == theme &&
            surfaceW == width &&
            surfaceH == height
        ) {
            return existing
        }
        if (surface == null || surfaceW != width || surfaceH != height) {
            surface?.close()
            surface = Surface.makeRaster(
                ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL),
            )
            surfaceW = width
            surfaceH = height
        }
        val target = surface!!
        renderer.renderFrame(target.canvas, cue, step, width.toFloat(), height.toFloat(), theme)
        snapshot?.close()
        return target.makeImageSnapshot().also {
            snapshot = it
            cachedCue = cue
            cachedStep = step
            cachedTheme = theme
        }
    }

    override fun close() {
        snapshot?.close()
        snapshot = null
        surface?.close()
        surface = null
        cachedCue = null
        cachedStep = -1
        cachedTheme = null
    }
}

@Composable
internal fun CaptionFrame(
    cue: CaptionCue,
    ms: LongState,
    modifier: Modifier,
    theme: ClaudePaperTheme = ClaudePaperTheme.Green,
) {
    val renderer = remember { ClaudeFilmRenderer() }
    val frameCache = remember { CachedFrameSurface() }
    DisposableEffect(renderer, frameCache) {
        onDispose {
            frameCache.close()
            renderer.close()
        }
    }
    Canvas(
        modifier
            .clipToBounds()
            .semantics { text = AnnotatedString(cue.text) },
    ) {
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        if (w < 1 || h < 1) return@Canvas
        val span = max(1L, cue.end - cue.start).toFloat()
        val progress = ((ms.longValue - cue.start).toFloat() / span).coerceIn(0f, 1f)
        val step = renderer.frameStep(cue, progress)
        val image = frameCache.frameImage(renderer, cue, step, w, h, theme)
        drawContext.canvas.skiaCanvas.drawImageRect(
            image,
            Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
            Rect.makeWH(size.width, size.height),
            SamplingMode.LINEAR,
            null,
            false,
        )
    }
}

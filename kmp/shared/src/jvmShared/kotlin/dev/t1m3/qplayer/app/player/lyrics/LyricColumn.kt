package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import dev.t1m3.qplayer.app.LyricRenderTimeline
import dev.t1m3.qplayer.app.LocalLyricFontFamily
import dev.t1m3.qplayer.app.lyricFontWeight
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.lyric.LyricConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.exp

@Composable
internal fun LyricColumn(
    timeline: LyricRenderTimeline?,
    settings: SettingsState,
    width: Dp,
    height: Dp,
    left: Dp,
    top: Dp,
    centered: Boolean,
    frame: LyricVisualFrame,
    motion: LyricMotion,
    visible: Boolean,
    interactive: Boolean,
    lyricOffsetMs: Int,
    landscapeHalf: Dp,
    seek: (Long) -> Unit,
    onLongPressLine: ((Long, Long) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val ink = remember(measurer) { LyricInk(measurer) }
    DisposableEffect(ink) { onDispose { ink.close() } }
    LaunchedEffect(ink) { ink.prepareShader() }
    val family = LocalLyricFontFamily.current
    val weight = lyricFontWeight(settings.int("lyricFontWeight", 2))
    val zoom = !settings.has("lyricScale") || settings.bool("lyricScale")
    val pointSize = settings.int("lyricFontSize", 28)
    val spacing = settings.int("lyricLineSpacing", 200) / 100f
    val showTranslation = LyricConfig.instance.showTranslation.value == true
    val showRomaji = LyricConfig.instance.showRomaji.value == true
    val padding = with(density) { 28.dp.toPx() }
    val textWidth = with(density) { (width - 56.dp).roundToPx() }
    val prepared by produceState<PreparedColumn?>(null, timeline, textWidth, density, family, weight,
        zoom, pointSize, spacing, showTranslation, showRomaji, centered) {
        if (timeline == null || textWidth <= 0) {
            value = null
        } else {
            value = withContext(Dispatchers.Default) {
                val layouts = timeline.rows.map { row ->
                    ensureActive()
                    ink.layout(row, textWidth, pointSize * density.density, family, weight, density,
                        showTranslation, showRomaji, timeline.prepared.animatablePerToken, spacing, zoom, centered)
                }
                PreparedColumn(timeline, textWidth, LyricColumnPlayback(timeline, layouts, density.density, centered))
            }
        }
    }
    val reveal = remember { LyricColumnReveal() }
    val current = prepared ?: return
    if (!visible || current.timeline !== timeline || current.width != textWidth || height <= 0.dp) return
    LaunchedEffect(reveal, current.timeline) {
        reveal.step(current.timeline, System.nanoTime(), motion.slide)
        while (reveal.opacity < 1f) {
            withFrameNanos { reveal.step(current.timeline, System.nanoTime(), motion.slide) }
        }
    }
    val player = current.playback
    DisposableEffect(player) {
        onDispose { player.resetViewport() }
    }
    val offset by rememberUpdatedState(lyricOffsetMs)
    val onSeek by rememberUpdatedState(seek)
    val onLongPress by rememberUpdatedState(onLongPressLine)
    val enabled by rememberUpdatedState(interactive)
    val spring = !settings.has("lyricSpring") || settings.bool("lyricSpring")
    val glow = !settings.has("lyricGlow") || settings.bool("lyricGlow")
    val shadow = !settings.has("lyricShadow") || settings.bool("lyricShadow")
    LaunchedEffect(ink, player, glow, shadow) {
        snapshotFlow { frame.warmPositionMs - offset }.collectLatest { time ->
            for (row in player.upcomingInk(time)) ink.prewarm(row, shadow, glow)
        }
    }
    val edgeBlur = settings.bool("lyricEdgeBlur")
    val blurRadius = with(density) { (pointSize * .11f).dp.toPx() }
    val blurEffect = remember(blurRadius, edgeBlur) {
        if (edgeBlur) BlurEffect(blurRadius * 0.5f, blurRadius * 0.5f, TileMode.Decal).takeIf { it.isSupported() } else null
    }
    val recorded = if (blurEffect != null) rememberGraphicsLayer() else null
    val blurred = if (blurEffect != null) rememberGraphicsLayer().apply { renderEffect = blurEffect } else null
    val bands = remember { EdgeBands() }
    val layerCache = remember { LyricLayerCache() }

    Canvas(
        Modifier.offset(left, top).width(width).height(height)
            .graphicsLayer {
                val scale = .95f + .05f * frame.show
                scaleX = scale
                scaleY = scale
                alpha = frame.show * widthSwapAlpha(motion.fullWidth) * reveal.opacity
                translationX = landscapeHalf.toPx() * ((if (centered) 1f else 0f) - motion.fullWidth)
                translationY = 14.dp.toPx() * (1f - reveal.opacity)
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .pointerInput(player) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (!enabled || motion.slide < .99f || event.type != PointerEventType.Scroll) continue
                        val change = event.changes.firstOrNull() ?: continue
                        if (change.isConsumed || abs(change.scrollDelta.x) > abs(change.scrollDelta.y)) continue
                        player.queueWheel(change.scrollDelta.y)
                        change.consume()
                    }
                }
            }
            .pointerInput(player) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    if (!enabled || motion.slide < .99f) return@awaitEachGesture
                    val downY = down.position.y / density.density
                    val downTime = System.nanoTime()
                    player.scroll.pointerCancel()
                    player.stopWheel()
                    player.pressing = true
                    var dragged = false
                    var released = false
                    var longPressed = false
                    val longPressTimeoutMs = 450L
                    try {
                        while (true) {
                            val event = if (!dragged && !longPressed && onLongPress != null) {
                                val elapsedMs = (System.nanoTime() - downTime) / 1_000_000L
                                val remainingMs = (longPressTimeoutMs - elapsedMs).coerceAtLeast(1L)
                                withTimeoutOrNull(remainingMs) { awaitPointerEvent() }
                            } else {
                                awaitPointerEvent()
                            }
                            if (event == null) {
                                if (!enabled) break
                                val hitStart = player.timeAt(downY)
                                if (hitStart >= 0L) {
                                    val rows = current.timeline.rows
                                    val idx = rows.indexOfFirst { it.startMs == hitStart }
                                    if (idx >= 0) {
                                        val row = rows[idx]
                                        val rawEnd = when {
                                            row.endMs > row.startMs + 300L -> row.endMs
                                            idx + 1 < rows.size && rows[idx + 1].startMs > row.startMs + 300L -> rows[idx + 1].startMs
                                            else -> row.startMs + 4000L
                                        }
                                        val loopStart = (row.startMs + offset).coerceAtLeast(0L)
                                        val loopEnd = (rawEnd + offset).coerceAtLeast(loopStart + 300L)
                                        onLongPress?.invoke(loopStart, loopEnd)
                                        longPressed = true
                                    }
                                }
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed || !enabled) break
                            val y = change.position.y / density.density
                            if (!dragged && !longPressed) {
                                val dx = abs(change.position.x - down.position.x) / density.density
                                val dy = abs(y - downY)
                                if (dx > 12f && dx > dy) break
                                if (dy > 12f) {
                                    dragged = true
                                    player.scroll.pointerDown(downY, downTime)
                                }
                            }
                            if (!change.pressed) {
                                released = true
                                change.consume()
                                break
                            }
                            if (dragged) {
                                player.scroll.pointerMove(y, System.nanoTime())
                                change.consume()
                            }
                        }
                    } finally {
                        player.pressing = false
                        if (dragged) {
                            if (released) player.scroll.pointerUp(System.nanoTime()) else player.scroll.pointerCancel()
                        }
                    }
                    if (released && !dragged && !longPressed) {
                        val time = player.timeAt(downY)
                        if (time >= 0L) {
                            player.seekFromTap()
                            onSeek(time + offset)
                        }
                    }
                }
            }
            .drawWithCache {
                val fade = (40.dp.toPx() / size.height).coerceAtMost(.4f)
                val mask = Brush.verticalGradient(0f to Color.Transparent, fade to Color.White,
                    1f - fade to Color.White, 1f to Color.Transparent, endY = size.height)
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            },
    ) {
        val now = frame.now
        val yScale = density.density
        if (now == 0L || size.height <= 0f) return@Canvas
        player.step(now, frame.positionMs - lyricOffsetMs, frame.seekRevision, size.height / yScale, spring, edgeBlur)
        if (recorded == null || blurred == null) {
            layerCache.timeline = null
            val fallbackBlur = if (edgeBlur) blurRadius else 0f
            player.draw(this, ink, spring, zoom, glow, shadow, textWidth, padding, fallbackBlur)
        } else {
            val layerSize = size.toIntSize()
            val inTransition = motion.slide > 0.001f && motion.slide < 0.999f
            val canFreeze = inTransition && layerCache.timeline === current.timeline && layerCache.size == layerSize
            if (!canFreeze) {
                recorded.record(density, direction, layerSize) {
                    player.draw(this, ink, spring, zoom, glow, shadow, textWidth, padding, 0f)
                }
                val blurSize = IntSize((layerSize.width / 2).coerceAtLeast(1), (layerSize.height / 2).coerceAtLeast(1))
                blurred.record(density, direction, blurSize) {
                    scale(
                        scaleX = blurSize.width.toFloat() / layerSize.width,
                        scaleY = blurSize.height.toFloat() / layerSize.height,
                        pivot = Offset.Zero,
                    ) {
                        drawLayer(recorded)
                    }
                }
                layerCache.timeline = current.timeline
                layerCache.size = layerSize
            }
            bands.update(player.sharpTop, player.sharpBottom, size.height)
            bands.draw(this, recorded, blurred)
        }
    }
}

private class LyricLayerCache {
    var timeline: LyricRenderTimeline? = null
    var size = IntSize.Zero
}

private class PreparedColumn(val timeline: LyricRenderTimeline, val width: Int, val playback: LyricColumnPlayback)

private class LyricColumnReveal {
    private var timeline: LyricRenderTimeline? = null
    private var started = 0L
    var opacity by androidx.compose.runtime.mutableFloatStateOf(1f)
        private set

    fun step(next: LyricRenderTimeline, now: Long, slide: Float) {
        if (timeline !== next) {
            started = if (timeline != null && slide > .99f) now else 0L
            timeline = next
        }
        if (started == 0L) {
            opacity = 1f
            return
        }
        val elapsed = (now - started) / 1_000_000_000f
        val nextAlpha = 1f - exp(-elapsed / .085f)
        if (nextAlpha >= .999f) started = 0L
        opacity = if (started == 0L) 1f else nextAlpha
    }
}

/** Complementary alpha ramps blend a single glyph recording into the blurred edges. */
private class EdgeBands {
    private var top = Float.NaN
    private var bottom = Float.NaN
    private var height = 0f
    private lateinit var sharpMask: Brush
    private lateinit var blurMask: Brush
    private val paint = androidx.compose.ui.graphics.Paint()

    fun update(top: Float, bottom: Float, height: Float) {
        if (height == this.height && abs(top - this.top) < .004f && abs(bottom - this.bottom) < .004f) return
        this.top = top
        this.bottom = bottom
        this.height = height
        val t = top.coerceIn(.0001f, .9997f)
        val b = bottom.coerceIn(t + .0001f, .9999f)
        val a = (t - .24f).coerceAtLeast(0f)
        val d = (b + .24f).coerceAtMost(1f)
        sharpMask = Brush.verticalGradient(a to Color.Transparent, t to Color.White,
            b to Color.White, d to Color.Transparent, endY = height)
        blurMask = Brush.verticalGradient(a to Color.White, t to Color.Transparent,
            b to Color.Transparent, d to Color.White, endY = height)
    }

    fun draw(scope: DrawScope, sharp: androidx.compose.ui.graphics.layer.GraphicsLayer,
             blur: androidx.compose.ui.graphics.layer.GraphicsLayer) = with(scope) {
        val bounds = androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size)
        val canvas = drawContext.canvas
        canvas.saveLayer(bounds, paint)
        if (blur.size.width > 0 && blur.size.height > 0 &&
            (blur.size.width != size.width.toInt() || blur.size.height != size.height.toInt())
        ) {
            scale(size.width / blur.size.width, size.height / blur.size.height, Offset.Zero) {
                drawLayer(blur)
            }
        } else {
            drawLayer(blur)
        }
        drawRect(blurMask, blendMode = BlendMode.DstIn)
        canvas.restore()
        canvas.saveLayer(bounds, paint)
        drawLayer(sharp)
        drawRect(sharpMask, blendMode = BlendMode.DstIn)
        canvas.restore()
    }
}

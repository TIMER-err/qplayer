package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.components.CoverImage
import kotlinx.coroutines.launch
import kotlin.math.abs

/** AMLL pause curve: CSS cubic-bezier(0.4, 0.2, 0.1, 1.0). */
private val PauseEasing = CubicBezierEasing(0.4f, 0.2f, 0.1f, 1.0f)

/** AMLL resume curve with overshoot: CSS cubic-bezier(0.3, 0.2, 0.2, 1.4). */
private val ResumeEasing = CubicBezierEasing(0.3f, 0.2f, 0.2f, 1.4f)

/** Cover drop shadow of the lyric page (the QML MultiEffect: #CC000000, blur 0.65 of 48, y 8, opacity 0.46). */
private val CoverShadow = Shadow(
    radius = 31.dp,
    color = Color(0xCC000000),
    offset = DpOffset(0.dp, 8.dp),
    alpha = 0.46f,
)

/**
 * CoverImage with playback motion (`PlaybackCoverImage.qml`).
 *
 * Normal style: pause shrinks the art to 75 % over 600 ms, resume restores it over
 * 500 ms with a small overshoot (AMLL curves). Vinyl style
 * (`lyricCoverStyle == 1`): a black disc with grooves around a circular label that
 * spins 0.6° per 32 ms while [playing] and [animationActive]; no scale change.
 *
 * @param baseScale extra scale from the caller (the lyric page's zoom on the lyrics↔cover switch)
 * @param shadowAlpha opacity of the soft drop shadow; vinyl draws its own
 */
@Composable
internal fun PlaybackCoverImage(
    source: String?,
    playing: Boolean,
    vinyl: Boolean,
    modifier: Modifier = Modifier,
    lyricMotion: LyricMotion,
    radius: Dp = 8.dp,
    icon: String = "music_note",
    iconSize: Dp = 26.dp,
    fadeIn: Boolean = false,
    animationActive: Boolean = true,
    baseScale: Float = 1f,
    swipeEnabled: Boolean = false,
    onSwipeNext: (() -> Unit)? = null,
    onSwipePrev: (() -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    shadowAlpha: () -> Float,
) {
    val playbackScale = remember { Animatable(if (vinyl || playing) 1f else 0.75f) }
    LaunchedEffect(playing, vinyl) {
        if (vinyl) {
            playbackScale.snapTo(1f)
        } else {
            playbackScale.animateTo(
                targetValue = if (playing) 1f else 0.75f,
                animationSpec = tween(if (playing) 500 else 600, easing = if (playing) ResumeEasing else PauseEasing),
            )
        }
    }
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(vinyl) { if (!vinyl) rotation = 0f }
    LaunchedEffect(animationActive, vinyl, playing) {
        if (!(animationActive && vinyl && playing)) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            rotation = (rotation + 0.6f * ((now - last) / 32_000_000f)) % 360f
            last = now
        }
    }

    val latestBaseScale by rememberUpdatedState(baseScale)
    val scale = remember(playbackScale) { { latestBaseScale * playbackScale.value } }
    var ready by remember(source) { mutableStateOf(source.isNullOrEmpty()) }
    val readyAlpha = animateFloatAsState(if (ready) 1f else 0f, tween(150, easing = Ui.easeEnter))
    val blend = remember(readyAlpha) { { readyAlpha.value } }
    val onReady: (Boolean) -> Unit = { ready = it }

    val scope = rememberCoroutineScope()
    val swipeDragPx = remember { mutableFloatStateOf(0f) }
    val swipeDragging = remember { mutableStateOf(false) }
    val swipeSettle = remember { Animatable(0f) }
    val latestSwipeEnabled by rememberUpdatedState(swipeEnabled)
    val latestOnSwipeNext by rememberUpdatedState(onSwipeNext)
    val latestOnSwipePrev by rememberUpdatedState(onSwipePrev)
    val latestOnTap by rememberUpdatedState(onTap)
    val latestOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val swipeSlopPx = maxOf(viewConfig.touchSlop, with(density) { 10.dp.toPx() })
    val swipeMinFlingVelPx = with(density) { 600.dp.toPx() }
    val swipeMinFlingDistPx = with(density) { 18.dp.toPx() }
    val swipeMaxTriggerPx = with(density) { 96.dp.toPx() }
    val swipeMinDragCapPx = with(density) { 120.dp.toPx() }

    val swipeInput = if (onSwipeNext == null && onSwipePrev == null) {
        Modifier
    } else {
        Modifier.pointerInput(lyricMotion, swipeSlopPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                if (!latestSwipeEnabled || lyricMotion.slide < 0.99f) return@awaitEachGesture
                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(down.uptimeMillis, down.position)
                var dragStarted = false
                var baseTx = 0f
                var lastTx = 0f
                var triggered = 0 // -1 = next (left), +1 = prev (right)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!latestSwipeEnabled) break
                        if (!dragStarted && change.isConsumed) break
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        if (!change.pressed) {
                            if (dragStarted) {
                                change.consume()
                                val vx = velocityTracker.calculateVelocity().x
                                val triggerDist = minOf(size.width * 0.28f, swipeMaxTriggerPx)
                                val byDist = abs(lastTx) >= triggerDist
                                val byVel = abs(lastTx) >= swipeMinFlingDistPx &&
                                    ((vx < -swipeMinFlingVelPx && lastTx < 0f) ||
                                        (vx > swipeMinFlingVelPx && lastTx > 0f))
                                if (byDist || byVel) {
                                    triggered = if (lastTx < 0f) -1 else 1
                                }
                            }
                            break
                        }
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!dragStarted) {
                            if (abs(dy) > swipeSlopPx && abs(dy) > abs(dx)) break
                            if (abs(dx) > swipeSlopPx && abs(dx) > abs(dy)) {
                                if ((dx < 0f && latestOnSwipeNext == null) ||
                                    (dx > 0f && latestOnSwipePrev == null)
                                ) {
                                    break
                                }
                                dragStarted = true
                                baseTx = if (swipeSettle.isRunning) swipeSettle.value else 0f
                                lastTx = baseTx
                                swipeDragPx.floatValue = baseTx
                                swipeDragging.value = true
                                scope.launch { swipeSettle.stop() }
                                change.consume()
                            }
                        } else {
                            val maxDrag = (size.width * 0.65f).coerceAtLeast(swipeMinDragCapPx)
                            lastTx = (baseTx + dx).coerceIn(-maxDrag, maxDrag)
                            swipeDragPx.floatValue = lastTx
                            change.consume()
                        }
                    }
                } finally {
                    if (dragStarted) {
                        val releaseX = swipeDragPx.floatValue
                        val widthPx = size.width.toFloat().coerceAtLeast(swipeMinDragCapPx)
                        val action = triggered
                        scope.launch {
                            swipeSettle.snapTo(releaseX)
                            swipeDragging.value = false
                            if (action != 0) {
                                val exitX = if (action < 0) -widthPx * 0.45f else widthPx * 0.45f
                                val enterX = -exitX * 0.7f
                                swipeSettle.animateTo(exitX, tween(110, easing = Ui.easeLeave))
                                if (action < 0) latestOnSwipeNext?.invoke() else latestOnSwipePrev?.invoke()
                                swipeSettle.snapTo(enterX)
                                swipeSettle.animateTo(0f, tween(240, easing = Ui.easeEnter))
                            } else {
                                swipeSettle.animateTo(0f, tween(220, easing = Ui.easePop))
                            }
                        }
                    }
                }
            }
        }
    }

    val hasTap = onTap != null
    val hasDoubleTap = onDoubleTap != null
    val tapInput = if (!hasTap && !hasDoubleTap) {
        Modifier
    } else {
        Modifier.pointerInput(lyricMotion, hasTap, hasDoubleTap) {
            detectTapGestures(
                onTap = if (hasTap) {
                    { if (lyricMotion.slide >= 0.99f) latestOnTap?.invoke() }
                } else null,
                onDoubleTap = if (hasDoubleTap) {
                    { if (lyricMotion.slide >= 0.99f) latestOnDoubleTap?.invoke() }
                } else null,
            )
        }
    }

    BoxWithConstraints(
        modifier
            .lyricCoverTarget(lyricMotion, scale, vinyl, blend)
            .then(swipeInput)
            .then(tapInput)
            .graphicsLayer {
                translationX = if (swipeDragging.value) swipeDragPx.floatValue else swipeSettle.value
            }
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            }
            .then(if (vinyl) Modifier else Modifier.lyricCoverClip()),
        contentAlignment = Alignment.Center,
    ) {
        val w = maxWidth
        val maxShiftPx = with(density) { (w * 0.45f).toPx() }.coerceAtLeast(1f)
        val swipeAlpha: () -> Float = {
            val tx = if (swipeDragging.value) swipeDragPx.floatValue else swipeSettle.value
            if (tx == 0f) 1f else 1f - 0.35f * (abs(tx) / maxShiftPx).coerceIn(0f, 1f)
        }
        if (!vinyl) {
            val shape = RoundedCornerShape(radius)
            Box(Modifier.requiredSize(w + 96.dp)
                .graphicsLayer { alpha = shadowAlpha() * swipeAlpha() }
                .padding(48.dp)
                .dropShadow(shape, CoverShadow))
            CoverImage(
                source = source,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = swipeAlpha() },
                radius = radius,
                icon = icon,
                iconSize = iconSize,
                fadeIn = fadeIn,
                onReady = onReady,
            )
            return@BoxWithConstraints
        }
        // Soft circular drop under the disc.
        Box(
            Modifier.offset(y = 4.dp)
                .requiredSize(w + 10.dp)
                .graphicsLayer { alpha = swipeAlpha() }
                .background(Color(0x66000000), CircleShape),
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                rotationZ = rotation
                alpha = swipeAlpha()
            },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF111111), CircleShape)
                    .border(maxOf(2.dp, w * 0.018f), Color(0xFF2A2A2A), CircleShape),
            )
            for (ring in floatArrayOf(0.92f, 0.84f, 0.76f)) {
                Box(Modifier.size(w * ring).border(1.dp, Color(0xFF1A1A1A), CircleShape))
            }
            val label = w * 0.64f
            CoverImage(
                source = source,
                modifier = Modifier.size(label),
                radius = label / 2,
                icon = icon,
                iconSize = iconSize,
                crop = true,
                fadeIn = fadeIn,
                onReady = onReady,
            )
            Box(Modifier.size(label + 2.dp).border(1.dp, Color(0x33FFFFFF), CircleShape))
            Box(
                Modifier
                    .size(maxOf(8.dp, w * 0.055f))
                    .background(Color(0xFF0A0A0A), CircleShape)
                    .border(1.dp, Color(0xFF3A3A3A), CircleShape),
            )
        }
    }
}

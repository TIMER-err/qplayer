package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.shell.NoticeStackState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.pow
import kotlin.coroutines.coroutineContext

@Composable
internal fun LyricBackdrop(bridge: PlayerBridge, scene: LyricScene, motion: LyricMotion) {
    val playback by bridge.playback.state.collectDerived { it.copy(positionMs = 0L) }
    val lyrics by bridge.lyrics.state.collectAsState()
    val shown by remember(motion) { derivedStateOf { motion.slide > 0.001f } }
    val frozen by remember(motion, lyrics.temperaOpen) {
        derivedStateOf { (motion.slide > 0.001f && motion.slide < 0.999f) || lyrics.temperaOpen }
    }
    val viewport = remember { LyricAnchor() }
    Box(Modifier.fillMaxSize().lyricContainer(motion, viewport)) {
        scene.backdrop(playback, bridge, lyrics.lyricsOpen || shown, frozen)
    }
}

/**
 * The lyric (now-playing) foreground: lyric column and the [LyricOverlay]
 * chrome, expanding from the placed MiniPlayer over its separate backdrop.
 * The same progress drives the reverse when the shell closes the lyric route.
 *
 * The motion follows the existing exponential response, scaled by the platform.
 * While open, the page blocks pointer input to the UI below without consuming events.
 * It also holds the screen awake on
 * Android while the lyric or Tempera page is open, a track plays and
 * `keepScreenOnPlayerPage` is on, so keep it composed at all times.
 *
 * @param motion the shell's per-frame lyric values; it gates its own chrome on `slide`
 * @param toasts the lyric page's own notice stack (the QML `lyricSnack`); the shell
 *   fans player toasts out to it
 * @param onCloseRequested the back button; the shell pops the lyric route
 */
@Composable
fun LyricPage(
    bridge: PlayerBridge,
    scene: LyricScene,
    motion: LyricMotion,
    toasts: NoticeStackState,
    onCloseRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playback by bridge.playback.state.collectDerived { it.copy(positionMs = 0L) }
    val lyrics by bridge.lyrics.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()

    KeepScreenOn(
        (lyrics.lyricsOpen || lyrics.temperaOpen) && playback.playing && settings.bool(KeepAwakeKey),
    )

    val dragState = remember { mutableStateOf(false) }
    var overlayPanelOpen by remember { mutableStateOf(false) }
    LaunchedEffect(lyrics.lyricsOpen) {
        if (!lyrics.lyricsOpen) {
            dragState.value = false
            overlayPanelOpen = false
        }
    }
    LaunchedEffect(lyrics.lyricsOpen, motion) {
        val target = if (lyrics.lyricsOpen) 1f else 0f
        val durationScale = coroutineContext[MotionDurationScale]
        while (true) {
            if (dragState.value && lyrics.lyricsOpen) {
                snapshotFlow { dragState.value }.first { !it }
                continue
            }
            if (motion.slide == target) {
                if (!lyrics.lyricsOpen) break
                snapshotFlow { dragState.value }.first { it }
                continue
            }
            if (durationScale?.scaleFactor == 0f) {
                motion.slide = target
                continue
            }
            var previous = 0L
            while (motion.slide != target && !(dragState.value && lyrics.lyricsOpen)) {
                withFrameNanos { now ->
                    if (dragState.value && lyrics.lyricsOpen) return@withFrameNanos
                    val scale = durationScale?.scaleFactor ?: 1f
                    val frames = if (previous == 0L) 0.5f else ((now - previous) / 16_666_667f).coerceIn(0f, 2f)
                    val next = if (scale == 0f) target else target + (motion.slide - target) * 0.82f.pow(frames / scale)
                    motion.slide = if (abs(next - target) < 0.002f) target else next
                    previous = now
                }
            }
        }
    }
    if (!scene.interpolatesProgress) {
        val positionMs by bridge.playback.state.collectDerived { it.positionMs }
        SideEffect {
            motion.progress = if (playback.durationMs > 0) {
                (positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
            } else 0f
        }
    }
    val shown by remember(motion) { derivedStateOf { motion.slide > 0.001f } }
    val overlayVisible = shown || lyrics.lyricsOpen
    val viewport = remember { LyricAnchor() }
    var overlayWarm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Defer overlay prewarm past splash and first-screen settle so launch stays jank-free;
        // opening the lyric page early still mounts immediately via overlayVisible.
        delay(2400L)
        overlayWarm = true
    }

    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val canDismissDrag by rememberUpdatedState(lyrics.lyricsOpen && !overlayPanelOpen)
    val latestClose by rememberUpdatedState(onCloseRequested)
    // Safe-zone margins keep swipe-down out of system pull-down / edge-back / nav-bar regions
    // even when immersive mode drops system.insets.top to 0.
    val insets = system.insets
    val topSafePx by rememberUpdatedState(with(density) { (insets.top.dp + 24.dp).coerceAtLeast(56.dp).toPx() })
    val bottomSafePx by rememberUpdatedState(with(density) { (insets.bottom.dp + 16.dp).coerceAtLeast(36.dp).toPx() })
    val leftSafePx by rememberUpdatedState(with(density) { (insets.left.dp + 16.dp).coerceAtLeast(28.dp).toPx() })
    val rightSafePx by rememberUpdatedState(with(density) { (insets.right.dp + 16.dp).coerceAtLeast(28.dp).toPx() })
    // Exceed LyricColumn's 12 dp drag threshold so unconsumed Main-pass events never steal lyric scrolling.
    val dismissSlopPx = maxOf(viewConfig.touchSlop, with(density) { 16.dp.toPx() })
    val minFlingVelPx = with(density) { 650.dp.toPx() }
    val minFlingDistPx = with(density) { 24.dp.toPx() }

    val dismissGesture = if (lyrics.lyricsOpen && !overlayPanelOpen) {
        Modifier.pointerInput(motion, dismissSlopPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                if (
                    down.position.y < topSafePx ||
                    down.position.y > size.height - bottomSafePx ||
                    down.position.x < leftSafePx ||
                    down.position.x > size.width - rightSafePx
                ) {
                    return@awaitEachGesture
                }
                if (!canDismissDrag || motion.slide <= 0.1f) return@awaitEachGesture
                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(down.uptimeMillis, down.position)
                var dragStarted = false
                var startP = lyricEase(motion.slide)
                var totalDy = 0f
                var dismissed = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!canDismissDrag) break
                        if (!dragStarted && change.isConsumed) break
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        if (!change.pressed) {
                            if (dragStarted) {
                                change.consume()
                                val vy = velocityTracker.calculateVelocity().y
                                val byDistance = motion.slide <= 0.72f
                                val byVelocity = vy > minFlingVelPx && totalDy > minFlingDistPx
                                if (byDistance || byVelocity) dismissed = true
                            }
                            break
                        }
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!dragStarted) {
                            if (abs(dx) > dismissSlopPx && abs(dx) > abs(dy)) break
                            if (dy < -dismissSlopPx) break
                            if (dy > dismissSlopPx && dy > abs(dx)) {
                                dragStarted = true
                                startP = lyricEase(motion.slide)
                                dragState.value = true
                                change.consume()
                            }
                        } else {
                            totalDy = (dy - dismissSlopPx).coerceAtLeast(0f)
                            val dismissDistance = (size.height * 0.55f).coerceAtLeast(minFlingDistPx * 10f)
                            val targetP = (startP - totalDy / dismissDistance).coerceIn(0.01f, 1f)
                            motion.slide = inverseLyricEase(targetP)
                            change.consume()
                        }
                    }
                } finally {
                    dragState.value = false
                    if (dismissed) latestClose()
                }
            }
        }
    } else {
        Modifier
    }

    val input = when {
        lyrics.lyricsOpen -> Modifier.blockPointerInputBelow()
        shown -> LyricExitInput
        else -> Modifier
    }
    Box(modifier.fillMaxSize().then(input)) {
        Box(
            Modifier
                .fillMaxSize()
                .lyricContainer(motion, viewport)
                .then(dismissGesture),
        ) {
            // Keep the shared scene composed so it can prepare cover/text before opening.
            if (scene.interpolatesProgress || shown || lyrics.lyricsOpen) {
                scene.content(playback, lyrics, bridge, motion)
            }
            if (shown) LyricCoverFlight(viewport, Modifier.matchParentSize())
            if (overlayWarm || overlayVisible) {
                CompositionLocalProvider(LocalLyricInteractive provides lyrics.lyricsOpen) {
                    LyricOverlay(
                        bridge = bridge,
                        motion = motion,
                        toasts = toasts,
                        topPad = if (system.hostWindow.available) 6.dp else (insets.top.dp + 6.dp).coerceAtLeast(12.dp),
                        onCloseRequested = onCloseRequested,
                        onPanelOpenChanged = { overlayPanelOpen = it },
                        modifier = Modifier
                            .padding(start = insets.left.dp, end = insets.right.dp)
                            .layout { measurable, constraints ->
                                if (!overlayVisible) {
                                    layout(0, 0) {}
                                } else {
                                    val placeable = measurable.measure(constraints)
                                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                                }
                            },
                    )
                }
            }
        }
    }
}

// The exiting player remains visible but no longer owns input. In particular,
// a hit on a disabled exit control must not mask the MiniPlayer behind it.
private data object LyricExitInput : ModifierNodeElement<LyricExitInputNode>() {
    override fun create() = LyricExitInputNode()
    override fun update(node: LyricExitInputNode) = Unit
}

private class LyricExitInputNode : Modifier.Node(), PointerInputModifierNode {
    override fun sharePointerInputWithSiblings() = true
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) = Unit
    override fun onCancelPointerInput() = Unit
}

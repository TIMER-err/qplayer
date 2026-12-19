package dev.t1m3.qplayer.app.player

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.LocalClaudeDesign
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.LocalClaudeSerif
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import dev.t1m3.qplayer.app.shell.NoticeStackState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import kotlin.math.abs
import kotlin.math.pow
import kotlin.coroutines.coroutineContext

/** Host-provided toggle between the standard playback page and the immersive kinetic lyric stage. */
data class ImmersiveLyricsController(
    val active: Boolean,
    val onToggle: () -> Unit,
)

val LocalImmersiveLyrics = staticCompositionLocalOf<ImmersiveLyricsController?> { null }

@Composable
internal fun LyricBackdrop(bridge: PlayerBridge, scene: LyricScene, motion: LyricMotion) {
    val playback by bridge.playback.state.collectAsState()
    val lyrics by bridge.lyrics.state.collectAsState()
    val shown by remember(motion) { derivedStateOf { motion.slide > 0.001f } }
    val frozen by remember(motion) { derivedStateOf { motion.slide > 0.001f && motion.slide < 0.999f } }
    val viewport = remember { LyricAnchor() }
    Box(Modifier.fillMaxSize().lyricContainer(motion, viewport, paintShell = true)) {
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
    onSleepTimerRequested: () -> Unit = {},
) {
    val playback by bridge.playback.state.collectAsState()
    val lyrics by bridge.lyrics.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()

    KeepScreenOn(
        (lyrics.lyricsOpen || lyrics.temperaOpen) && playback.playing && settings.bool(KeepAwakeKey),
    )

    LaunchedEffect(scene.captionStage) {
        if (!scene.captionStage) motion.lightChrome = false
    }

    LaunchedEffect(lyrics.lyricsOpen, motion) {
        val target = if (lyrics.lyricsOpen) 1f else 0f
        val durationScale = coroutineContext[MotionDurationScale]
        if (durationScale?.scaleFactor == 0f) {
            motion.slide = target
            return@LaunchedEffect
        }
        var previous = 0L
        while (motion.slide != target) {
            withFrameNanos { now ->
                val scale = durationScale?.scaleFactor ?: 1f
                val frames = if (previous == 0L) 1f else ((now - previous) / 16_666_667f).coerceIn(0f, 3f)
                val next = if (scale == 0f) target else target + (motion.slide - target) * 0.82f.pow(frames / scale)
                motion.slide = if (abs(next - target) < 0.002f) target else next
                previous = now
            }
        }
    }
    if (!scene.interpolatesProgress) {
        SideEffect {
            motion.progress = if (playback.durationMs > 0) {
                (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
            } else 0f
        }
    }
    val shown by remember(motion) { derivedStateOf { motion.slide > 0.001f } }
    val viewport = remember { LyricAnchor() }

    val input = when {
        lyrics.lyricsOpen -> Modifier.blockPointerInputBelow()
        shown -> LyricExitInput
        else -> Modifier
    }
    Box(modifier.fillMaxSize().then(input)) {
        Box(Modifier.fillMaxSize().lyricContainer(motion, viewport)) {
            val stageBackdrop = if (scene.captionStage) rememberLayerBackdrop() else null
            // Keep the shared scene composed so it can prepare cover/text before opening.
            if (scene.interpolatesProgress || shown || lyrics.lyricsOpen) {
                Box(if (stageBackdrop != null) Modifier.fillMaxSize().layerBackdrop(stageBackdrop) else Modifier.fillMaxSize()) {
                    scene.content(playback, lyrics, bridge, motion)
                }
            }
            if (shown && !scene.captionStage) LyricCoverFlight(viewport, Modifier.matchParentSize())
            if (shown || lyrics.lyricsOpen) {
                val insets = system.insets
                val claudePlaybackSans = !scene.captionStage && LocalClaudeDesign.current
                val overlaySerif = if (claudePlaybackSans) LocalUiFontFamily.current else LocalClaudeSerif.current
                CompositionLocalProvider(
                    LocalLyricInteractive provides lyrics.lyricsOpen,
                    LocalClaudeSerif provides overlaySerif,
                ) {
                    LyricOverlay(
                        bridge = bridge,
                        motion = motion,
                        toasts = toasts,
                        captionStage = scene.captionStage,
                        stageBackdrop = stageBackdrop,
                        topPad = if (system.hostWindow.available) 6.dp else (insets.top.dp + 6.dp).coerceAtLeast(12.dp),
                        onCloseRequested = onCloseRequested,
                        onSleepTimerRequested = onSleepTimerRequested,
                        modifier = Modifier.padding(start = insets.left.dp, end = insets.right.dp),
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

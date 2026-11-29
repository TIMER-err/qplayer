package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.player.LyricScene
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.lyric.LyricConfig
import dev.t1m3.qplayer.lyric.skia.LyricCompositor
import dev.t1m3.qplayer.settings.SettingsCore
import kotlin.math.abs
import kotlin.math.exp

/**
 * The desktop lyric page body: the Skia [LyricCompositor] (fluid backdrop, word-timed
 * lyric column, Tempera) drawn straight into Compose's Skia canvas. The compositor
 * animates the page slide itself and publishes it, with the playback fraction, to
 * the shared chrome through [LyricMotion].
 *
 * One compositor lives for the process, so reopening the page keeps its laid-out
 * lines and font caches. It is driven from the UI thread only.
 */
class SkiaLyricScene(private val controller: PlayerController, private val settings: SettingsCore) {

    private val compositor = LyricCompositor()

    val scene = LyricScene(drivesMotion = true) { _, lyrics, bridge, motion ->
        Layer(lyrics.lyricsOpen, lyrics.temperaOpen, bridge, motion)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Layer(open: Boolean, temperaOpen: Boolean, bridge: PlayerBridge, motion: LyricMotion) {
        var frameNanos by remember { mutableLongStateOf(0L) }
        // Keep ticking through either page's exit, even without playback or input.
        LaunchedEffect(open, temperaOpen) {
            do {
                withFrameNanos { frameNanos = it }
            } while (open || temperaOpen || compositor.lyricSlide() > 0f || compositor.temperaOpacity() > 0f)
        }
        val input = if (!open) Modifier else Modifier
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val change = event.changes.first()
                wheelX = change.position.x / density
                wheelY = change.position.y / density
                if (!pressed && scrollable(wheelX, wheelY)) {
                    // Compose reports wheel-down as positive; the renderer takes
                    // notches toward earlier lines as positive.
                    pendingWheel -= change.scrollDelta.y * WHEEL_GAIN
                    change.consume()
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val downY = down.position.y / density
                    if (!scrollable(down.position.x / density, downY)) return@awaitEachGesture
                    // The lyric band has no controls: a drag scrolls, a tap seeks. The
                    // scroll engages only past the slop, so a tap stays a tap.
                    val renderer = compositor.lyricRenderer()
                    val downNanos = System.nanoTime()
                    renderer.scrollCancel()
                    clearWheelTail()
                    pressed = true
                    var moved = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val y = change.position.y / density
                            if (!moved && abs(y - downY) > TAP_SLOP) {
                                moved = true
                                renderer.scrollDown(downY, downNanos)
                            }
                            if (moved) renderer.scrollMove(y, System.nanoTime())
                            change.consume()
                        }
                    } finally {
                        pressed = false
                    }
                    if (moved) {
                        renderer.scrollUp(System.nanoTime())
                        return@awaitEachGesture
                    }
                    val timeMs = renderer.timeAtScreenY(downY)
                    if (timeMs >= 0L) {
                        // A wheel tail left running would re-enter manual scroll after the seek.
                        clearWheelTail()
                        renderer.cancelUserScrollForSeek()
                        bridge.playback.seek(timeMs + LyricConfig.instance.offsetMs.value)
                    }
                }
            }
        Canvas(Modifier.fillMaxSize().then(input)) {
            frameNanos // read so every frame tick invalidates this draw
            surfaceWidth = size.width / density
            surfaceHeight = size.height / density
            tickWheel()
            drawIntoCanvas { canvas ->
                synchronized(ControllerLock.MONITOR) {
                    compositor.composite(
                        canvas.nativeCanvas, controller, settings, null, density,
                        size.width.toInt(), size.height.toInt(), System.nanoTime(),
                    )
                }
            }
            motion.slide = compositor.lyricSlide()
            motion.progress = (controller.lyricProgress.peek() ?: 0.0).toFloat()
            motion.fullWidth = (controller.lyricFullWidth.peek() ?: 0.0).toFloat()
            motion.temperaOpacity = compositor.temperaOpacity()
        }
    }

    // Last drawn surface size in logical px; gestures hit-test against it.
    private var surfaceWidth = 0f
    private var surfaceHeight = 0f

    // Wheel notches not yet applied, eased out a little every frame so a detent
    // glides instead of jumping. UI thread only.
    private var pendingWheel = 0f
    private var lastWheelNanos = 0L
    private var wheelX = 0f
    private var wheelY = 0f
    private var pressed = false

    private fun clearWheelTail() {
        pendingWheel = 0f
        lastWheelNanos = 0L
    }

    private fun tickWheel() {
        if (pressed || abs(pendingWheel) < 0.001f) {
            clearWheelTail()
            return
        }
        val now = System.nanoTime()
        if (lastWheelNanos == 0L) {
            lastWheelNanos = now
            return
        }
        val dt = ((now - lastWheelNanos) / 1_000_000_000f).coerceAtMost(0.05f)
        lastWheelNanos = now
        if (dt <= 0f) return
        if (!scrollable(wheelX, wheelY)) {
            clearWheelTail()
            return
        }
        var step = pendingWheel * (1f - exp(-WHEEL_EASE * dt))
        // Snap the tail so it settles instead of crawling asymptotically.
        if (abs(pendingWheel - step) < 0.002f) step = pendingWheel
        pendingWheel -= step
        compositor.lyricRenderer().scrollByWheel(step)
    }

    private fun scrollable(x: Float, y: Float): Boolean =
        compositor.lyricsScrollable(x, y, surfaceWidth, surfaceHeight, settings.topInset())

    fun dispose() = compositor.dispose()

    private companion object {
        /** Logical px a press may travel before it becomes a drag rather than a tap. */
        const val TAP_SLOP = 12f
        /** Renderer notches per wheel detent. */
        const val WHEEL_GAIN = 1.8f
        /** Decay rate of the wheel glide, per second. */
        const val WHEEL_EASE = 7f
    }
}

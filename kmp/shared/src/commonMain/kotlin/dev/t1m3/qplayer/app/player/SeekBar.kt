package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import kotlin.math.PI
import kotlin.math.cos

/**
 * Playback progress with click and drag scrubbing (`SeekBar.qml`). While the pointer
 * is down the bar previews the pointer position; the seek is committed once, on
 * release. A loading sweep can replace the fill while a track resolves.
 *
 * @param value 0..1 playback position
 * @param sweepPhase 0..1 loading clock, driven by the caller
 * @param onScrub the previewed ratio while scrubbing, null once the gesture ends
 * @param onSeek the ratio chosen by a completed gesture (`seekRequested` + `pendingRatio`)
 */
@Composable
fun SeekBar(
    value: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    sweeping: Boolean = false,
    sweepPhase: Float = 0f,
    interactive: Boolean = true,
    trackHeight: Dp = 4.dp,
    onScrub: (Float?) -> Unit = {},
) {
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    var pressed by remember { mutableStateOf(false) }
    var preview by remember { mutableFloatStateOf(0f) }
    val scrubbing = pressed && interactive
    val shown = if (scrubbing) preview else value
    val focus by animateFloatAsState(
        if ((hovered || scrubbing) && interactive && !sweeping) 1f else 0f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
    )
    val grip by animateFloatAsState(if (scrubbing) 1f else 0f, tween(Ui.motionFast, easing = Ui.easeEnter))
    val trackColor = if (Ui.colors.dark) Color(0x26FFFFFF) else Color(0x17000000)
    val accent = Ui.colors.accent
    val latestSeek by rememberUpdatedState(onSeek)
    val latestScrub by rememberUpdatedState(onScrub)

    val input = if (!interactive) Modifier else Modifier
        .hoverable(hoverSource)
        .pointerHoverIcon(PointerIcon.Hand)
        .pointerInput(Unit) {
            fun ratioAt(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                pressed = true
                preview = ratioAt(down.position.x)
                latestScrub(preview)
                var lastX = down.position.x
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        lastX = change.position.x
                        change.consume()
                        if (!change.pressed) break
                        preview = ratioAt(lastX)
                        latestScrub(preview)
                    }
                    latestSeek(ratioAt(lastX))
                } finally {
                    pressed = false
                    latestScrub(null)
                }
            }
        }

    Canvas(modifier.height(16.dp).then(input)) {
        val h = trackHeight.toPx() + 2 * focus * 1.dp.toPx()
        val top = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        val trackPath = Path().apply { addRoundRect(RoundRect(0f, top, size.width, top + h, r)) }
        drawRoundRect(trackColor, Offset(0f, top), Size(size.width, h), r)
        clipPath(trackPath) {
            if (!sweeping) {
                drawRoundRect(accent, Offset(0f, top), Size(size.width * shown, h), r)
            } else {
                val bw = size.width * 0.3f
                val x = -bw + (size.width + bw) * (1f - cos(sweepPhase * PI.toFloat())) / 2f
                drawRoundRect(accent, Offset(x, top), Size(bw, h), r)
            }
        }
        if (focus > 0.01f) {
            val knob = 12.dp.toPx()
            val cx = (size.width * shown - knob / 2).coerceIn(0f, (size.width - knob).coerceAtLeast(0f)) + knob / 2
            drawCircle(accent, radius = knob / 2 * focus * (1f + 0.2f * grip), center = Offset(cx, size.height / 2))
        }
    }
}

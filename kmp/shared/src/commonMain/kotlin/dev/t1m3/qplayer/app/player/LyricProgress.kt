package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

private val TrackColor = Color(0x33FFFFFF)
private val ActiveColor = Color(0xF2FFFFFF)
private const val TwoPi = (2 * PI).toFloat()

/** One indeterminate bar of the straight style, as fractions of the track width. */
@Stable
private class SweepBar {
    var x by mutableFloatStateOf(-1f)
    var width by mutableFloatStateOf(0f)

    fun reset() {
        x = -1f
        width = 0f
    }
}

/**
 * Lyric-page playback progress (`LyricProgress.qml`, MD3 linear progress), white on
 * the dark backdrop: track #33FFFFFF, active #F2FFFFFF.
 *
 * Straight (4 dp): a rounded fill; indeterminate runs two bars (the second delayed
 * 1000 ms) across the track over 2000 ms. Wavy (16 dp): a sine wave flowing at 1 Hz;
 * indeterminate is a half-width segment sweeping with the phase. Leaving
 * indeterminate lets the running sweep finish, then the value grows from zero over
 * 450 ms OutCubic.
 *
 * @param seekSlop extra touch height above and below the bar; the composable is
 *   that much taller on each side, with the bar centred
 * @param onSeek press and drag seek continuously to the ratio under the pointer
 */
@Composable
fun LyricProgress(
    progress: () -> Float,
    indeterminate: Boolean,
    wavy: Boolean,
    modifier: Modifier = Modifier,
    seekSlop: Dp = 0.dp,
    active: Boolean = true,
    onSeek: ((Float) -> Unit)? = null,
) {
    val progressNow by rememberUpdatedState(progress)
    val indeterminateNow by rememberUpdatedState(indeterminate)

    // Shown instead of the value while the post-loading catch-up runs.
    var catchUp by remember { mutableStateOf<Float?>(null) }
    var straightIndet by remember { mutableStateOf(false) }
    var wavyIndet by remember { mutableStateOf(indeterminate) }
    var phase by remember { mutableFloatStateOf(0f) }
    val bar1 = remember { SweepBar() }
    val bar2 = remember { SweepBar() }

    suspend fun beginDeterminateTransition() {
        val to = progressNow().coerceIn(0f, 1f)
        if (to <= 0f) {
            catchUp = null
            return
        }
        catchUp = 0f
        val begin = withFrameNanos { it }
        while (!indeterminateNow) {
            val now = withFrameNanos { it }
            val f = ((now - begin) / 450_000_000f).coerceIn(0f, 1f)
            catchUp = to * Ui.easeEnter.transform(f)
            if (f >= 1f) break
        }
        catchUp = null
    }

    suspend fun runBar(bar: SweepBar, delayMs: Long) {
        do {
            val start = withFrameNanos { it }
            while (true) {
                val t = (withFrameNanos { it } - start) / 1_000_000f - delayMs
                if (t < 0f) continue
                val f = (t / 2000f).coerceIn(0f, 1f)
                bar.x = -1f + 2f * Ui.easeMove.transform(f)
                bar.width = if (t < 1000f) {
                    0.5f * Ui.easeEnter.transform(t / 1000f)
                } else {
                    0.5f * (1f - Ui.easeLeave.transform(((t - 1000f) / 1000f).coerceIn(0f, 1f)))
                }
                if (f >= 1f) break
            }
        } while (indeterminateNow)
    }

    if (!wavy) {
        LaunchedEffect(wavy, active) {
            wavyIndet = false
            if (!active) {
                straightIndet = false
                catchUp = null
                return@LaunchedEffect
            }
            while (true) {
                snapshotFlow { indeterminateNow }.first { it }
                catchUp = null
                bar1.reset()
                bar2.reset()
                straightIndet = true
                coroutineScope {
                    launch { runBar(bar1, 0L) }
                    launch { runBar(bar2, 1000L) }
                }
                straightIndet = false
                beginDeterminateTransition()
            }
        }
    } else {
        LaunchedEffect(wavy, active) {
            straightIndet = false
            if (!active) {
                wavyIndet = indeterminateNow
                catchUp = null
                return@LaunchedEffect
            }
            wavyIndet = indeterminateNow
            var catchJob: Job? = null
            val start = withFrameNanos { it }
            var lastPhase = 0f
            while (true) {
                val now = withFrameNanos { it }
                val p = (((now - start) / 1_000_000L) % 1000L) / 1000f * TwoPi
                phase = p
                if (indeterminateNow && !wavyIndet) {
                    catchJob?.cancel()
                    catchUp = null
                    wavyIndet = true
                }
                // At the wave's loop boundary the latched sweep returns to determinate.
                if (p < lastPhase) {
                    val was = wavyIndet
                    wavyIndet = indeterminateNow
                    if (was && !wavyIndet) catchJob = launch { beginDeterminateTransition() }
                }
                lastPhase = p
            }
        }
    }

    val trackPath = remember { Path() }
    val activePath = remember { Path() }
    val seek by rememberUpdatedState(onSeek)
    val input = if (onSeek == null) Modifier else Modifier.pointerInput(Unit) {
        fun ratio(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            seek?.invoke(ratio(down.position.x))
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    change.consume()
                    break
                }
                if (change.position != change.previousPosition) seek?.invoke(ratio(change.position.x))
                change.consume()
            }
        }
    }
    Box(modifier.then(input).padding(vertical = seekSlop)) {
        Canvas(Modifier.fillMaxWidth().height(if (wavy) 16.dp else 4.dp)) {
            val display = catchUp ?: progress().coerceIn(0f, 1f)
            if (wavy) {
                drawWavy(display, wavyIndet, phase, trackPath, activePath)
            } else {
                drawStraight(display, straightIndet, bar1, bar2, trackPath)
            }
        }
    }
}

private fun DrawScope.drawStraight(
    display: Float,
    indet: Boolean,
    bar1: SweepBar,
    bar2: SweepBar,
    trackPath: Path,
) {
    val w = size.width
    val h = size.height
    val r = CornerRadius(h / 2)
    drawRoundRect(TrackColor, cornerRadius = r)
    trackPath.rewind()
    trackPath.addRoundRect(RoundRect(0f, 0f, w, h, r))
    clipPath(trackPath) {
        if (!indet) {
            drawRoundRect(ActiveColor, size = Size(w * display, h), cornerRadius = r)
        } else {
            if (bar1.width > 0f) {
                drawRoundRect(ActiveColor, Offset(bar1.x * w, 0f), Size(bar1.width * w, h), r)
            }
            if (bar2.width > 0f) {
                drawRoundRect(ActiveColor, Offset(bar2.x * w, 0f), Size(bar2.width * w, h), r)
            }
        }
    }
}

private fun DrawScope.drawWavy(
    display: Float,
    indet: Boolean,
    phase: Float,
    trackPath: Path,
    activePath: Path,
) {
    val dp = 1.dp.toPx()
    val lw = 4 * dp
    val cy = size.height / 2
    // Inset by half the stroke so the round caps stay inside the canvas.
    val m = lw / 2 + dp
    val x0 = m
    val x1 = size.width - m
    val amplitude = minOf(size.height / 4, size.height / 2 - lw / 2)
    val frequency = 0.1f / dp
    val step = 2 * dp
    val stroke = Stroke(width = lw, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun fillWave(path: Path, from: Float, to: Float, exactEnd: Boolean, inclusive: Boolean): Path {
        path.rewind()
        var x = from
        var started = false
        while (if (inclusive) x <= to else x < to) {
            val y = cy + amplitude * sin(x * frequency + phase)
            if (!started) path.moveTo(x, y) else path.lineTo(x, y)
            started = true
            x += step
        }
        if (exactEnd && started) path.lineTo(to, cy + amplitude * sin(to * frequency + phase))
        return path
    }

    drawPath(fillWave(trackPath, x0, x1, exactEnd = false, inclusive = true), TrackColor, style = stroke)
    if (indet) {
        val progress = (phase % TwoPi) / TwoPi
        val span = x1 - x0
        val barWidth = span * 0.5f
        val startX = x0 + (span + barWidth) * progress - barWidth
        val endX = startX + barWidth
        val firstX = x0 + maxOf(0f, ceil((startX - x0) / step)) * step
        drawPath(fillWave(activePath, firstX, minOf(x1, endX), exactEnd = false, inclusive = true), ActiveColor, style = stroke)
    } else {
        val endX = x0 + (x1 - x0) * display.coerceIn(0f, 1f)
        drawPath(fillWave(activePath, x0, endX, exactEnd = true, inclusive = false), ActiveColor, style = stroke)
    }
}

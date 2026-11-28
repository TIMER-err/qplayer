package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

/** Content travel per wheel detent: the QML Flickable's 48-unit wheel step times the old host's gain of 1.8. */
private val WheelStep = 48.dp
private const val WHEEL_GAIN = 1.8f

/** Decay rate of the glide, per second: each frame applies `1 - e^(-rate * dt)` of what is left. */
private const val WHEEL_EASE = 18f

/**
 * Which smooth-wheel scroller receives the wheel event being dispatched. The Initial
 * pass visits ancestors before descendants, so the last scroller to claim an event is
 * the innermost one under the pointer; that one handles it in the Final pass.
 * UI thread only.
 */
private object WheelArbiter {
    var token = Long.MIN_VALUE
    var target: Any? = null
}

/**
 * The old desktop host's wheel scrolling for a vertical scroller: every detent is
 * accumulated and eased out frame by frame, so a flick glides and settles instead of
 * stopping the moment the wheel stops (Compose's own wheel animation is a linear
 * 100 ms per event). Place it before the scroller's own modifiers, e.g.
 * `LazyColumn(modifier = Modifier.smoothWheel(listState))` or
 * `Modifier.smoothWheel(scroll).verticalScroll(scroll)`.
 *
 * Horizontal wheel/shift-scroll events pass through to the default handling.
 */
fun Modifier.smoothWheel(state: ScrollableState): Modifier = pointerInput(state) {
    val owner = Any()
    val stepPx = WheelStep.toPx() * WHEEL_GAIN
    var pending = 0f
    var glide: Job? = null
    coroutineScope {
        awaitPointerEventScope {
            while (true) {
                val initial = awaitPointerEvent(PointerEventPass.Initial)
                if (initial.type != PointerEventType.Scroll) continue
                val change = initial.changes.firstOrNull() ?: continue
                val delta = change.scrollDelta
                if (delta.y == 0f || abs(delta.x) > abs(delta.y)) continue
                // Claim it, and keep Compose's built-in wheel logic off it.
                val token = change.uptimeMillis * 31 + change.id.value
                WheelArbiter.token = token
                WheelArbiter.target = owner
                change.consume()

                awaitPointerEvent(PointerEventPass.Final)
                if (WheelArbiter.token != token || WheelArbiter.target !== owner) continue
                pending += delta.y * stepPx
                if (glide?.isActive == true) continue
                glide = launch {
                    try {
                        state.scroll(MutatePriority.UserInput) {
                            var last = withFrameNanos { it }
                            while (abs(pending) >= 0.5f) {
                                val now = withFrameNanos { it }
                                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                                last = now
                                var step = pending * (1f - exp(-WHEEL_EASE * dt))
                                // Snap the tail so it settles instead of crawling asymptotically.
                                if (abs(pending - step) < 0.5f) step = pending
                                pending -= step
                                val used = scrollBy(step)
                                // At an edge: drop the rest rather than pressing into it.
                                if (abs(step) >= 0.5f && abs(used) < abs(step) * 0.5f) pending = 0f
                            }
                        }
                    } catch (e: CancellationException) {
                        // A drag or another scroll took over.
                        pending = 0f
                        throw e
                    }
                    pending = 0f
                }
            }
        }
    }
}

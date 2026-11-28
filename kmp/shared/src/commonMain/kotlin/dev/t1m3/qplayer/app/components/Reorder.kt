package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.delay
import kotlin.time.TimeSource

/**
 * Drag-to-reorder state shared by [VirtualSongList], [VirtualPlaylistList] and
 * [PlaylistGrid], following their QML: the model is not touched while the pointer is
 * down; the carried item lifts out (drawn once, as a floating copy), the items it passes
 * slide aside to preview the gap, and exactly one move fires on release.
 *
 * All positions are px in content coordinates, except [pointerViewport].
 */
@Stable
internal class ReorderController {
    var dragFrom by mutableIntStateOf(-1)
    var dropIndex by mutableIntStateOf(-1)
    var identity: String = ""
    var floatX by mutableFloatStateOf(0f)
    var floatY by mutableFloatStateOf(0f)
    var grab: Offset = Offset.Zero
    var pointerViewport: Offset = Offset.Zero
    /** Pixels per 16 ms tick the edge auto-scroll applies; 0 = idle. */
    var autoScrollStep by mutableFloatStateOf(0f)
    private var lastActivity = TimeSource.Monotonic.markNow()

    val active: Boolean get() = dragFrom >= 0

    fun touch() {
        lastActivity = TimeSource.Monotonic.markNow()
    }

    val idleMs: Long get() = lastActivity.elapsedNow().inWholeMilliseconds

    fun cancel() {
        dragFrom = -1
        dropIndex = -1
        identity = ""
        autoScrollStep = 0f
    }

    /** QML `_updateAutoScroll`: 2..16 px per tick, ramping with depth into an edge band of [edge] px. */
    fun updateAutoScroll(viewportPos: Float, viewportHeight: Float, edge: Float) {
        autoScrollStep = when {
            edge <= 0f -> 0f
            viewportPos < edge -> -speed(edge - viewportPos, edge)
            viewportPos > viewportHeight - edge -> speed(viewportPos - (viewportHeight - edge), edge)
            else -> 0f
        }
    }

    private fun speed(depth: Float, edge: Float): Float = 2f + (depth / edge).coerceIn(0f, 1f) * 14f

    /**
     * The gap preview: where item [index] renders while a drag is live, one slot closer to
     * the lifted item's origin when it lies between the origin and the drop target.
     */
    fun effectiveIndex(index: Int): Int {
        val from = dragFrom
        val to = dropIndex
        if (from < 0 || to < 0 || index == from) return index
        return when {
            from < to && index > from && index <= to -> index - 1
            from > to && index >= to && index < from -> index + 1
            else -> index
        }
    }
}

@Composable
internal fun rememberReorderController(): ReorderController = remember { ReorderController() }

/**
 * Container side of a reorder gesture. While [controller] is active it takes every pointer
 * event on the initial pass (so neither the list's scrolling nor the item underneath sees
 * them), reports moves as viewport positions to [onMove] and the release to [onRelease].
 * Rows and cards only start the drag; this keeps it alive even when the item that started
 * it scrolls out of the window.
 */
@Composable
internal fun Modifier.reorderTracking(
    controller: ReorderController,
    onMove: (Offset) -> Unit,
    onRelease: () -> Unit,
): Modifier {
    val move by rememberUpdatedState(onMove)
    val release by rememberUpdatedState(onRelease)
    return pointerInput(controller) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!controller.active) continue
                val change = event.changes.firstOrNull() ?: continue
                event.changes.forEach { it.consume() }
                if (!change.pressed) release() else move(change.position)
            }
        }
    }
}

/**
 * The 16 ms auto-scroll tick and the 15 s watchdog (a lost mouse-up must not leave the
 * carried item stuck). [scrollBy] returns the distance actually scrolled; [onScrolled]
 * re-derives the drop target from the unchanged pointer.
 */
@Composable
internal fun ReorderEffects(
    controller: ReorderController,
    enabled: Boolean,
    scrollBy: (Float) -> Float,
    onScrolled: () -> Unit,
) {
    val scroll by rememberUpdatedState(scrollBy)
    val scrolled by rememberUpdatedState(onScrolled)
    val running = enabled && controller.active && controller.autoScrollStep != 0f
    LaunchedEffect(running) {
        while (running) {
            delay(16)
            val step = controller.autoScrollStep
            if (step == 0f || !controller.active) break
            if (scroll(step) != 0f) scrolled()
        }
    }
    LaunchedEffect(controller.active) {
        while (controller.active) {
            delay(1000)
            if (controller.idleMs > 15_000) controller.cancel()
        }
    }
}

/**
 * The 140 ms InOutCubic glide of an item opening the gap, in px. Snaps back to 0 the
 * moment the drag ends, so a settled item never glides in from the gap.
 */
@Composable
internal fun reorderShift(target: Float, dragging: Boolean): Animatable<Float, AnimationVector1D> {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target, dragging) {
        if (!dragging) anim.snapTo(0f) else anim.animateTo(target, tween(Ui.motionFast, easing = Ui.easeMove))
    }
    return anim
}

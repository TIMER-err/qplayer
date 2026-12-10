package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The root-page transition state machine (`PageMotion.qml`), shared by the root
 * destinations, the root header and the route pages' hidden endpoints.
 *
 * Timing is asymmetric: the outgoing page leaves in [exitDuration] (0.72 of
 * [duration]) and the incoming one settles in [duration].
 *
 * @param scope where the animations run (the shell's composition scope)
 */
@Stable
class PageMotion(private val scope: CoroutineScope) {
    /** `SettingsCatalog.PAGE_TRANSITION_*`: 0 zoom, 1 fade, 2 horizontal, 3 vertical, 4 instant. */
    var preset: Int by mutableIntStateOf(0)

    val duration: Int get() = if (preset == 4) 0 else Ui.motionSlow
    val exitDuration: Int get() = (duration * 0.72f).roundToInt()
    val hiddenOpacity: Float get() = 0f
    val hiddenScale: Float get() = if (preset == 0) 0.94f else 1f

    /** Hidden translation in dp. */
    val hiddenX: Float get() = if (preset == 2) 44f else 0f
    val hiddenY: Float get() = when (preset) {
        0 -> 16f
        3 -> 40f
        else -> 0f
    }

    /** +1 moves to a destination on the right, -1 to one on the left. */
    var direction: Int = 1
    private val exitX: Float get() = -direction * hiddenX
    private val exitY: Float get() = -direction * hiddenY
    private val entryX: Float get() = direction * hiddenX
    private val entryY: Float get() = direction * hiddenY

    private val opacityAnim = Animatable(1f)
    private val scaleAnim = Animatable(1f)
    private val xAnim = Animatable(0f)
    private val yAnim = Animatable(0f)

    val contentOpacity: Float get() = opacityAnim.value
    val contentScale: Float get() = scaleAnim.value

    /** Content translation in dp. */
    val contentX: Float get() = xAnim.value
    val contentY: Float get() = yAnim.value

    /** Called mid-transition, once the outgoing page is fully hidden (`swapRequested`). */
    var onSwapRequested: () -> Unit = {}

    private var job: Job? = null

    /** A function, not derived state: callers ask in the same tick an animation starts. */
    fun isRunning(): Boolean = job?.isActive == true

    fun stopAnimations() {
        job?.cancel()
        job = null
    }

    fun prepareHidden() {
        stopAnimations()
        snap(hiddenOpacity, hiddenScale, hiddenX, hiddenY)
    }

    fun showImmediately() {
        stopAnimations()
        snap(1f, 1f, 0f, 0f)
    }

    /** Entry animation from the current values. */
    fun restore() {
        run { enterToIdentity() }
    }

    /** Root tab switch: exit away from [direction], swap, enter from the far side. */
    fun transition() {
        run {
            animateTo(hiddenOpacity, hiddenScale, exitX, exitY, exitDuration, Ui.easeLeave)
            onSwapRequested()
            opacityAnim.snapTo(hiddenOpacity)
            scaleAnim.snapTo(hiddenScale)
            xAnim.snapTo(entryX)
            yAnim.snapTo(entryY)
            enterToIdentity()
        }
    }

    /** Snap to the (non-directional) hidden endpoint, then settle at identity. */
    fun enter() {
        stopAnimations()
        snap(hiddenOpacity, hiddenScale, hiddenX, hiddenY)
        run { enterToIdentity() }
    }

    fun exit() {
        run { animateTo(hiddenOpacity, hiddenScale, hiddenX, hiddenY, exitDuration, Ui.easeLeave) }
    }

    private fun run(block: suspend CoroutineScope.() -> Unit) {
        job?.cancel()
        val next = scope.launch(block = block)
        job = next
        next.invokeOnCompletion { if (job === next) job = null }
    }

    private fun snap(opacity: Float, scale: Float, x: Float, y: Float) {
        scope.launch {
            opacityAnim.snapTo(opacity)
            scaleAnim.snapTo(scale)
            xAnim.snapTo(x)
            yAnim.snapTo(y)
        }
    }

    private suspend fun enterToIdentity() {
        if (preset == 4) {
            animateTo(1f, 1f, 0f, 0f, 0, Ui.easeEnter)
            return
        }
        coroutineScope {
            val spatial = Ui.springSpatial<Float>(visibilityThreshold = 0.001f)
            launch { opacityAnim.animateTo(1f, tween(180, easing = Ui.easeEnter)) }
            launch { scaleAnim.animateTo(1f, spatial) }
            launch { xAnim.animateTo(0f, spatial) }
            launch { yAnim.animateTo(0f, spatial) }
        }
    }

    private suspend fun animateTo(opacity: Float, scale: Float, x: Float, y: Float, ms: Int, easing: Easing) {
        coroutineScope {
            val spec = tween<Float>(ms, easing = easing)
            launch { opacityAnim.animateTo(opacity, spec) }
            launch { scaleAnim.animateTo(scale, spec) }
            launch { xAnim.animateTo(x, spec) }
            launch { yAnim.animateTo(y, spec) }
        }
    }
}

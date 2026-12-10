package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The QML `Pop`: a short scale pulse on a control the user just acted on. [play] scales
 * out to `peak` in 90 ms and back to 1 in 200 ms (both OutCubic); playing again restarts.
 * Like buttons use peak 1.3, play buttons 0.86 (mini) / 0.88 (lyric).
 */
@Stable
class PopState internal constructor(private val scope: CoroutineScope) {
    internal val scale = Animatable(1f)

    fun play(peak: Float = 1.2f) {
        scope.launch {
            scale.animateTo(peak, tween(Ui.motionInstant, easing = Ui.easeEnter))
            scale.animateTo(1f, Ui.springBouncy(visibilityThreshold = 0.001f))
        }
    }
}

@Composable
fun rememberPop(): PopState {
    val scope = rememberCoroutineScope()
    return remember(scope) { PopState(scope) }
}

/** Applies [state]'s pulse as a centred scale (read in the draw phase). */
fun Modifier.pop(state: PopState): Modifier = graphicsLayer {
    val s = state.scale.value
    scaleX = s
    scaleY = s
}

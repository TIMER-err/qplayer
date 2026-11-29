// Adapted from miuix v0.9.4's example/shared/src/commonMain/kotlin/component/animation/DampedDragAnimation.kt.
// Copyright 2026, compose-miuix-ui contributors
// Based on Kyant0/AndroidLiquidGlass. SPDX-License-Identifier: Apache-2.0

package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

private val PositionSpring = spring(1f, 1000f, 0.001f)
private val ScaleXSpring = spring(0.6f, 250f, 0.001f)
private val ScaleYSpring = spring(0.7f, 250f, 0.001f)
private val LightSpring = spring(0.5f, 300f, 0.001f)
private val PanelSpring = spring(1f, 300f, 0.5f)
private const val PressedScale = 78f / 56f

internal class GlassTabMotion(
    private val scope: CoroutineScope,
    initialIndex: Int,
    private val lastIndex: Int,
) {
    private val position = Animatable(initialIndex.toFloat(), 0.001f)
    private val press = Animatable(0f, 0.001f)
    private val stretchX = Animatable(1f, 0.001f)
    private val stretchY = Animatable(1f, 0.001f)
    private val light = Animatable(0f, 0.001f)
    private var pressJob: Job? = null
    private var releaseJob: Job? = null
    private var panelJob: Job? = null
    private var displacement by mutableFloatStateOf(0f)
    private var selection = initialIndex
    private var target = initialIndex.toFloat()

    val slot get() = position.value
    val progress get() = press.value.coerceIn(0f, 1f)
    val brightness get() = light.value.coerceIn(0f, 1f)
    private val speed get() = position.velocity / (lastIndex.coerceAtLeast(1) * 10f)
    val scaleX get() = stretchX.value / (1f - (speed * 0.75f).coerceIn(-0.2f, 0.2f))
    val scaleY get() = stretchY.value * (1f - (speed * 0.25f).coerceIn(-0.2f, 0.2f))

    fun panelOffset(width: Float, limit: Float): Float {
        val fraction = (displacement / width.coerceAtLeast(1f)).coerceIn(-1f, 1f)
        return limit * fraction.sign * EaseOut.transform(abs(fraction))
    }

    fun panelScale(width: Float, expansion: Float): Float =
        lerp(1f, 1f + expansion / width.coerceAtLeast(1f), progress)

    fun begin(index: Int) {
        panelJob?.cancel()
        press(true)
        retarget(index.toFloat())
    }

    fun drag(deltaX: Float, tabWidth: Float, rtl: Boolean) {
        if (deltaX == 0f || tabWidth <= 0f) return
        retarget(target + (if (rtl) -deltaX else deltaX) / tabWidth)
        displacement += deltaX
    }

    fun finish(commit: Boolean): Int {
        if (commit) selection = target.roundToInt()
        retarget(selection.toFloat())
        release()
        panelJob?.cancel()
        if (displacement != 0f) {
            panelJob = scope.launch {
                animate(displacement, 0f, animationSpec = PanelSpring) { value, _ -> displacement = value }
            }
        }
        return selection
    }

    fun activate(index: Int) {
        selection = index
        press(false)
        retarget(index.toFloat())
        release()
    }

    fun sync(index: Int) {
        if (index != selection) activate(index)
    }

    private fun retarget(value: Float) {
        val next = value.coerceIn(0f, lastIndex.toFloat())
        if (next == target) return
        target = next
        scope.launch(start = CoroutineStart.UNDISPATCHED) { position.animateTo(next, PositionSpring) }
    }

    private fun press(pointer: Boolean) {
        releaseJob?.cancel()
        pressJob?.cancel()
        pressJob = scope.launch {
            launch { press.animateTo(1f, PositionSpring) }
            launch { stretchX.animateTo(PressedScale, ScaleXSpring) }
            launch { stretchY.animateTo(PressedScale, ScaleYSpring) }
            if (pointer || light.value != 0f) {
                launch { light.animateTo(if (pointer) 1f else 0f, LightSpring) }
            }
        }
    }

    private fun release() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            launch { light.animateTo(0f, LightSpring) }
            withFrameNanos { }
            val threshold = (lastIndex * 0.025f).coerceAtLeast(0.001f)
            snapshotFlow { abs(position.value - position.targetValue) }.first { it <= threshold }
            launch { press.animateTo(0f, PositionSpring) }
            launch { stretchX.animateTo(1f, ScaleXSpring) }
            launch { stretchY.animateTo(1f, ScaleYSpring) }
        }
    }
}

internal fun Modifier.glassTabGestures(motion: GlassTabMotion, tabs: Int, rtl: Boolean, commit: (Int) -> Unit): Modifier =
    pointerInput(motion, tabs, rtl) {
        awaitEachGesture {
            // The pill moves on down, not after touch slop or after a separate click handler fires.
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val width = size.width.toFloat()
            val inset = 4.dp.toPx()
            val tabWidth = (width - inset * 2f) / tabs
            if (tabWidth <= 0f) return@awaitEachGesture
            val logicalX = if (rtl) width - down.position.x else down.position.x
            motion.begin(((logicalX - inset) / tabWidth).toInt().coerceIn(0, tabs - 1))
            down.consume()
            var released = false
            var pointer = down.id
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.fastFirstOrNull { it.id == pointer } ?: break
                    if (change.isConsumed) break
                    if (change.changedToUpIgnoreConsumed()) {
                        change.consume()
                        val replacement = event.changes.fastFirstOrNull { it.pressed }
                        if (replacement == null) {
                            released = true
                            break
                        }
                        pointer = replacement.id
                    } else if (change.pressed) {
                        val x = change.position.x
                        val previousX = change.previousPosition.x
                        if (x in 0f..width && previousX in 0f..width) motion.drag(x - previousX, tabWidth, rtl)
                        change.consume()
                    } else break
                }
            } finally {
                val index = motion.finish(released)
                if (released) commit(index)
            }
        }
    }

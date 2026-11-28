package dev.t1m3.qplayer.app.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.Slider
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * `SettingSliderRow.qml`: an integer slider under the title with a value pill top-right
 * and min/max captions below. `dots` snaps to `step` and shows one key point per step;
 * without it the thumb moves continuously. The value is written only when the drag ends;
 * while dragging the pill previews the pending value (accent while pressed).
 */
@Composable
fun SettingSliderRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val stored = settings.int(spec.key)
    var value by remember { mutableFloatStateOf(stored.toFloat()) }
    LaunchedEffect(stored) { value = stored.toFloat() }
    var pressed by remember { mutableStateOf(false) }
    val min = spec.min.toFloat()
    val max = max(spec.max, spec.min + 1).toFloat()
    val step = max(1, spec.step)
    val keyPoints = remember(spec.min, spec.max, step, spec.dots) {
        if (spec.dots) (spec.min..spec.max step step).map { it.toFloat() } else emptyList()
    }
    val label = displaySettingValue(value.roundToInt(), spec.scale, spec.unit)
    val labelStyle = uiText(Ui.textCallout, bold = true)
    val pillWidth = max(56f, (measuredWidth(label, labelStyle) + Ui.space5).value).dp
    val pillColor by animateColorAsState(if (pressed) colors.accent else colors.accentSoft, tween(140, easing = Ui.easeEnter))
    val pillText by animateColorAsState(if (pressed) colors.onAccent else colors.accent, tween(140, easing = Ui.easeEnter))

    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            SettingRowFrame(
                title = bridge.tr(spec.title),
                summary = bridge.tr(spec.desc),
                separator = separator,
                clickable = false,
                minHeight = 0.dp,
                bottomPadding = 0.dp,
                controlWidth = pillWidth,
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 14.dp, end = Ui.space4)
                    .width(pillWidth)
                    .height(28.dp)
                    .background(pillColor, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(label, style = labelStyle.copy(color = pillText), maxLines = 1, softWrap = false)
            }
        }
        Spacer(Modifier.height(Ui.space2))
        Slider(
            value = value,
            onValueChange = { raw ->
                value = if (spec.dots) {
                    (min + ((raw - min) / step).roundToInt() * step).coerceIn(min, max)
                } else raw
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Ui.space4)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pressed = true
                        waitForUpOrCancellation(PointerEventPass.Initial)
                        pressed = false
                    }
                },
            valueRange = min..max,
            onValueChangeFinished = {
                val committed = value.roundToInt()
                bridge.settings.setValue(spec.key, committed)
                value = committed.toFloat()
            },
            showKeyPoints = spec.dots,
            keyPoints = keyPoints,
        )
        Spacer(Modifier.height(Ui.space2))
        Box(Modifier.fillMaxWidth().padding(horizontal = Ui.space4)) {
            val caption = uiText(Ui.textCaption, color = colors.textTertiary)
            BasicText(displaySettingValue(spec.min, spec.scale, spec.unit), Modifier.align(Alignment.CenterStart), style = caption)
            BasicText(displaySettingValue(spec.max, spec.scale, spec.unit), Modifier.align(Alignment.CenterEnd), style = caption)
        }
        Spacer(Modifier.height(Ui.space4))
    }
}

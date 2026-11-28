package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlin.math.max

/**
 * `SettingStepperRow.qml`: an int with filledTonal 36×36 −/+ buttons around a bold value
 * column (at least 52 wide). Clamping lives in the core (`bump`); the buttons disable at
 * the range ends. Not clickable.
 */
@Composable
fun SettingStepperRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val value = settings.int(spec.key)
    val display = displaySettingValue(value, spec.scale, spec.unit)
    val style = uiText(Ui.textBody, bold = true, color = Ui.colors.textPrimary)
    val valueWidth = max(52f, (measuredWidth(display, style) + Ui.space3).value).dp
    val button = 36.dp
    Box(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = bridge.tr(spec.title),
            summary = bridge.tr(spec.desc),
            separator = separator,
            clickable = false,
            controlWidth = button * 2 + valueWidth,
        )
        Row(Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4), verticalAlignment = Alignment.CenterVertically) {
            GlyphIconButton(
                "remove",
                onClick = { bridge.settings.bump(spec.key, -1) },
                type = IconButtonType.FilledTonal,
                enabled = value > spec.min,
                width = button,
                height = button,
            )
            BasicText(
                display,
                Modifier.width(valueWidth),
                style = style.copy(textAlign = TextAlign.Center),
                maxLines = 1,
                softWrap = false,
            )
            GlyphIconButton(
                "add",
                onClick = { bridge.settings.bump(spec.key, 1) },
                type = IconButtonType.FilledTonal,
                enabled = value < spec.max,
                width = button,
                height = button,
            )
        }
    }
}

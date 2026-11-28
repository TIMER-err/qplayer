package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.design.Ui
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * `SettingColorRow.qml`: a 24 dp swatch that opens the shared colour picker dialog. An
 * empty value means the automatic colour, which the swatch previews (primary for the
 * desktop-lyric sung colour, the secondary on-surface colour otherwise).
 */
@Composable
fun SettingColorRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val auto = if (spec.key == "desktopLyricSungColor") scheme.primary else scheme.onSurfaceContainerVariant
    val shown = parseColor(settings.string(spec.key)) ?: auto
    Box(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = bridge.tr(spec.title),
            summary = bridge.tr(spec.desc),
            separator = separator,
            indicator = "chevron_right",
            controlWidth = 24.dp,
            onClick = { bridge.settings.openColorPicker(spec.key) },
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = Ui.space4 + 20.dp + Ui.space2)
                .size(24.dp)
                .background(shown, CircleShape)
                .border(1.dp, Ui.colors.hairline, CircleShape),
        )
    }
}

package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.design.Ui
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** miuix Switch track width (QML 49×28). */
internal val SwitchWidth = 49.dp

/**
 * `SettingSwitchRow.qml`: the whole row toggles; the miuix Switch mirrors it. The host
 * value stays separate from the local `checked`, so later host writes still land.
 * `accessory == "swatch"` previews the Monet seed colour 12 dp left of the switch.
 */
@Composable
fun SettingSwitchRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val stored = settings.bool(spec.key)
    var checked by remember(stored) { mutableStateOf(stored) }
    val hasSwatch = spec.accessory == "swatch"
    val toggle = {
        checked = !checked
        bridge.settings.setValue(spec.key, checked)
    }
    Box(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = bridge.tr(spec.title),
            summary = bridge.tr(spec.desc),
            separator = separator,
            controlWidth = SwitchWidth + (if (hasSwatch) 20.dp + Ui.space3 else 0.dp),
            onClick = toggle,
        )
        Row(Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4), verticalAlignment = Alignment.CenterVertically) {
            if (hasSwatch) {
                Box(
                    Modifier
                        .size(20.dp)
                        .background(MiuixTheme.colorScheme.primary, CircleShape)
                        .border(1.dp, Ui.colors.hairline, CircleShape),
                )
                Spacer(Modifier.width(Ui.space3))
            }
            Switch(checked = checked, onCheckedChange = { toggle() })
        }
    }
}

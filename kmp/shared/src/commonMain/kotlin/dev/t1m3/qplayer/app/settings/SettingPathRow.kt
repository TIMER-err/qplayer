package dev.t1m3.qplayer.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState

/** `SettingPathRow.qml`: the chosen directory replaces the description once set. */
@Composable
fun SettingPathRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val path = settings.string(spec.key)
    SettingRowFrame(
        title = bridge.tr(spec.title),
        modifier = modifier,
        icon = "folder_open",
        summary = path.ifEmpty { bridge.tr(spec.desc) },
        separator = separator,
        value = bridge.text("settings.folder.choose"),
        indicator = "chevron_right",
        onClick = { bridge.settings.pickDirectory(spec.key) },
    )
}

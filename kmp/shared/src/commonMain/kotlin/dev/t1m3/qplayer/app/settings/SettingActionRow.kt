package dev.t1m3.qplayer.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState

/**
 * `SettingActionRow.qml`: a chevron row that invokes a host action. A provider's live
 * text shows inline on the right (`inlineProvider`) or as the first summary line.
 * `buttonType` is ignored, as in the QML.
 */
@Composable
fun SettingActionRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val provider = if (spec.provider.isNotEmpty()) settings.infos[spec.provider].orEmpty() else ""
    val desc = bridge.tr(spec.desc)
    val summary = if (!spec.inlineProvider && provider.isNotEmpty()) {
        provider + (if (desc.isNotEmpty()) "\n$desc" else "")
    } else desc
    SettingRowFrame(
        title = bridge.tr(spec.title),
        modifier = modifier,
        icon = spec.icon,
        summary = summary,
        separator = separator,
        value = if (spec.inlineProvider) provider else bridge.tr(spec.button),
        indicator = "chevron_right",
        onClick = { bridge.settings.invoke(spec.action) },
    )
}

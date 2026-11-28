package dev.t1m3.qplayer.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PluginRow
import dev.t1m3.qplayer.app.design.Ui

/** One installed plugin on the Plugins tab (`PluginSettingsEntry.qml`): opens its settings page. */
@Composable
fun PluginSettingsEntry(
    plugin: PluginRow,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val role = when {
        plugin.primary -> "plugin.entry.primary"
        plugin.enabled -> "plugin.entry.enabled"
        else -> "plugin.entry.disabled"
    }
    SettingRowFrame(
        title = plugin.name,
        modifier = modifier,
        icon = "extension",
        iconColor = if (plugin.enabled) Ui.colors.accent else Ui.colors.textTertiary,
        summary = plugin.version + " · " + bridge.text(role),
        separator = separator,
        value = bridge.text("plugin.entry.settings"),
        indicator = "chevron_right",
        onClick = { bridge.plugins.requestPluginSettings(plugin.id) },
    )
}

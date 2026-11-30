package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixMenu

/** A settings row with a miuix dropdown for its choices. */
@Composable
fun SettingDropdownRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val labels = spec.options.map { bridge.tr(it) }
    val current = settings.int(spec.key, -1)
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = bridge.tr(spec.title),
            summary = bridge.tr(spec.desc),
            separator = separator,
            value = labels.getOrElse(current) { "" },
            indicator = "unfold_more",
            rowEnabled = labels.isNotEmpty(),
            onClick = { open = true },
        )
        MiuixMenu(
            expanded = open,
            onDismissRequest = { open = false },
            entries = if (!open) emptyList() else labels.mapIndexed { index, label ->
                MenuEntry.Item(label, selected = index == current) { bridge.settings.setValue(spec.key, index) }
            },
        )
    }
}

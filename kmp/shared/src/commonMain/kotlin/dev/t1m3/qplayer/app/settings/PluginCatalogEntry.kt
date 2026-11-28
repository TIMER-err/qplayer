package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PluginCatalogEntry
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * One installable catalog plugin (`PluginCatalogEntry.qml`): the row and its filledTonal
 * "view" button both open the plugin's page, where installation is confirmed.
 */
@Composable
fun PluginCatalogEntry(
    entry: PluginCatalogEntry,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val open = { bridge.plugins.requestPluginSettings(entry.id) }
    val label = bridge.text("plugin.catalog.view")
    Box(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = entry.name,
            icon = "download",
            iconColor = Ui.colors.accent,
            summary = entry.version + " · " + entry.description,
            separator = separator,
            controlWidth = buttonWidth(label),
            onClick = open,
        )
        MiuixButton(
            label,
            onClick = open,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4),
            type = ButtonType.FilledTonal,
        )
    }
}

/** Width of a miuix Button: 17 sp Medium label (+ 18 dp icon and 8 dp gap) + 2×16 padding, at least 58. */
@Composable
internal fun buttonWidth(text: String, icon: Boolean = false): Dp {
    val label = measuredWidth(text, uiText(17.sp).copy(fontWeight = FontWeight.Medium))
    val w = label + 32.dp + (if (icon) 26.dp else 0.dp)
    return if (w < 58.dp) 58.dp else w
}

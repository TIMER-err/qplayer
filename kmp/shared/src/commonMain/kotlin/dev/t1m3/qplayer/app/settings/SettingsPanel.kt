package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingGroup
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator

/**
 * The content of one settings category (`SettingsPanel.qml`): the optional large title
 * (wide layouts), the credential-protection card on About, the plugin lists and actions
 * on Plugins, then the catalog groups; 24 dp between blocks.
 */
@Composable
fun SettingsPanel(
    category: String,
    groups: List<SettingGroup>,
    settings: SettingsState,
    bridge: PlayerBridge,
    showTitle: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val pluginsTab = category == "plugins"
    val plugins by bridge.plugins.state.collectDerived { it }
    val credentials by bridge.system.state.collectDerived { it.credentials }
    val desktop by bridge.system.state.collectDerived { it.hostWindow.available }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space6)) {
        if (showTitle) {
            BasicText(
                if (category.isNotEmpty()) bridge.text("settings.category.$category") else "",
                Modifier.fillMaxWidth().padding(start = Ui.space1),
                style = uiText(Ui.textTitle1, bold = true, color = colors.textPrimary),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (category == "about") SettingsBackupCard(bridge)

        if (category == "about" && credentials.ownerOnlyFallback) {
            SettingCard {
                val busy = credentials.protectionBusy
                val label = bridge.text(if (busy) "settings.credential.busy" else "settings.credential.button")
                Box(Modifier.fillMaxWidth()) {
                    SettingRowFrame(
                        title = bridge.text("settings.credential.title"),
                        icon = "enhanced_encryption",
                        iconColor = colors.accent,
                        summary = bridge.text("settings.credential.desc"),
                        clickable = false,
                        controlWidth = buttonWidth(label),
                    )
                    MiuixButton(
                        label,
                        onClick = { bridge.system.reenableSystemCredentialProtection() },
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4),
                        type = ButtonType.FilledTonal,
                        enabled = !busy,
                    )
                }
            }
        }

        if (category == "about" && desktop) {
            BasicText(
                bridge.text("settings.about.ffmpeg"),
                Modifier.fillMaxWidth().padding(horizontal = Ui.space1),
                style = uiText(Ui.textCaption, color = colors.textSecondary),
            )
        }

        if (pluginsTab) {
            CaptionedCard(bridge.text("plugin.installed")) {
                plugins.plugins.forEachIndexed { index, plugin ->
                    key(plugin.id) { PluginSettingsEntry(plugin, bridge, separator = index > 0) }
                }
                if (plugins.plugins.isEmpty()) {
                    SettingRowFrame(
                        title = bridge.text("plugin.none.title"),
                        icon = "extension_off",
                        summary = bridge.text("plugin.none.desc"),
                        clickable = false,
                    )
                }
            }

            val available = plugins.catalog.filter { !it.installed }
            if (available.isNotEmpty() || plugins.catalogLoading) {
                CaptionedCard(bridge.text("plugin.available")) {
                    available.forEachIndexed { index, entry ->
                        key(entry.id) { PluginCatalogEntry(entry, bridge, separator = index > 0) }
                    }
                    if (plugins.catalogLoading) {
                        Box(Modifier.fillMaxWidth().height(56.dp)) {
                            InfiniteProgressIndicator(
                                Modifier.align(Alignment.CenterStart).padding(start = Ui.space4),
                                colors.accent,
                                20.dp,
                                2.dp,
                                2.dp,
                            )
                            BasicText(
                                bridge.text("plugin.catalog.loading"),
                                Modifier.align(Alignment.CenterStart)
                                    .padding(start = Ui.space4 + Ui.iconSize + 14.dp, end = Ui.space4),
                                style = uiText(Ui.textCallout, color = colors.textSecondary),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            SettingCard {
                SettingRowFrame(
                    title = bridge.text("plugin.catalog.import"),
                    icon = "upload_file",
                    summary = bridge.text("plugin.catalog.desc"),
                    indicator = "chevron_right",
                    rowEnabled = !plugins.installBusy,
                    onClick = { bridge.plugins.requestPluginImport() },
                )
                SettingRowFrame(
                    title = bridge.text("plugin.catalog.refresh"),
                    icon = "refresh",
                    separator = true,
                    indicator = "chevron_right",
                    rowEnabled = !plugins.catalogLoading && !plugins.installBusy,
                    onClick = { bridge.plugins.refreshPluginCatalog() },
                )
            }
        }

        groups.forEach { group ->
            key(group.id) { SettingGroup(group, settings, bridge) }
        }
    }
}

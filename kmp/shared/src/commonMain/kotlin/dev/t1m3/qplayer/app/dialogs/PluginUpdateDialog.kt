package dev.t1m3.qplayer.app.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * `PluginUpdateDialog.qml`: the plugin update prompt, never on screen together with the
 * app's own update. It opens when `pluginUpdateAvailable` turns true and no app update is
 * pending, and steps aside (`deferPluginUpdate`) when an app update arrives while it is up.
 */
@Composable
internal fun PluginUpdateDialog(host: PageHost) {
    val bridge = host.bridge
    val update by bridge.plugins.state.collectDerived { it.update }
    val appUpdate by bridge.system.state.collectDerived { it.update }
    var shown by remember { mutableStateOf(false) }

    val stepAside = {
        if (bridge.system.state.value.update.available && shown) {
            // Without consuming the offer: the host proposes it again once the app dialog closes.
            bridge.plugins.deferPluginUpdate()
            shown = false
        }
    }
    OnChange(appUpdate.available) { stepAside() }
    OnEvent(appUpdate.promptRevision) { stepAside() }
    OnChange(update.available) { available ->
        if (available && !shown && !bridge.system.state.value.update.available) shown = true
    }

    MiuixDialog(
        show = shown,
        onDismissRequest = { shown = false },
        title = bridge.text("update.plugin.title"),
        icon = "extension",
        text = bridge.text("update.plugin.body", update.name, update.version, update.installedVersion),
        acceptText = bridge.text("update.now"),
        rejectText = bridge.text("update.later"),
        // The normal catalog install path, so the permission sheet still comes first.
        onAccept = { bridge.plugins.installCatalogPlugin(bridge.plugins.state.value.update.id) },
        onClosed = { bridge.plugins.acknowledgePluginUpdate() },
    )
}

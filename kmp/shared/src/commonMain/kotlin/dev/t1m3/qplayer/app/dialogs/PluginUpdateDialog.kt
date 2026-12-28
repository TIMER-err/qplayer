package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PluginUpdate
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost

private data class UpdateDecision(val offers: List<PluginUpdate>, val install: Boolean)

@Composable
internal fun PluginUpdateDialog(host: PageHost) {
    val bridge = host.bridge
    val offers by bridge.plugins.state.collectDerived { it.updateOffers }
    val installInProgress by bridge.plugins.state.collectDerived {
        it.installBusy || it.pendingInstall.id.isNotEmpty() || it.pendingRemoval.name.isNotEmpty()
    }
    val appPromptPending by bridge.system.state.collectDerived { it.update.promptPending }
    var decision by remember { mutableStateOf<UpdateDecision?>(null) }
    var handledVersions by remember { mutableStateOf(emptyMap<String, String>()) }
    val visibleOffers = remember(offers, handledVersions) {
        offers.filter { handledVersions[it.id] != it.version }
    }
    val displayed = decision?.offers ?: visibleOffers
    if (appPromptPending && decision == null) return

    MiuixDialog(
        show = !appPromptPending && !installInProgress && decision == null && visibleOffers.isNotEmpty(),
        onDismissRequest = { if (decision == null) decision = UpdateDecision(visibleOffers, install = false) },
        title = bridge.text("update.plugin.title"),
        icon = "extension",
        text = bridge.text("update.plugin.body"),
        acceptText = bridge.text(if (displayed.size > 1) "update.plugin.all" else "update.now"),
        rejectText = bridge.text("update.later"),
        onAccept = { if (decision == null) decision = UpdateDecision(visibleOffers, install = true) },
        onClosed = {
            decision?.let {
                handledVersions = it.offers.associate { offer -> offer.id to offer.version }
                bridge.plugins.respondToPluginUpdates(handledVersions, it.install)
                decision = null
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Ui.space2)) {
            for (offer in displayed) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Ui.colors.surfaceRaised, RoundedCornerShape(Ui.radiusMd))
                        .padding(horizontal = Ui.space3, vertical = Ui.space2),
                ) {
                    BasicText(offer.name, style = uiText(Ui.textBody, color = Ui.colors.textPrimary))
                    BasicText(
                        "${offer.installedVersion} → ${offer.version}",
                        style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                    )
                }
            }
        }
    }
}

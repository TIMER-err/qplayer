package dev.t1m3.qplayer.app.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.PageHost
import kotlinx.coroutines.delay

/**
 * `PluginDialogs.qml`: app-wide plugin onboarding ([SourceSetupDialog]), install consent
 * and removal confirmation. All three consume Back while open (`BackPriority.Dialog`) and
 * ignore scrim taps: they need an explicit decision.
 */
@Composable
internal fun PluginDialogs(host: PageHost) {
    val bridge = host.bridge
    val pending by bridge.plugins.state.collectDerived { it.pendingInstall }
    val removal by bridge.plugins.state.collectDerived { it.pendingRemoval }
    val installBusy by bridge.plugins.state.collectDerived { it.installBusy }
    val setupRevision by bridge.plugins.state.collectDerived { it.sourceSetupRevision }
    val appPromptPending by bridge.system.state.collectDerived { it.update.promptPending }

    var setupShown by remember { mutableStateOf(false) }
    var installDecision by remember(pending.promptRevision) { mutableStateOf<Boolean?>(null) }
    var removalDecision by remember(removal.promptRevision) { mutableStateOf<Boolean?>(null) }
    var setupRequests by remember { mutableIntStateOf(0) }

    // The QML opened the setup dialog 1 ms later (a restarted Timer), at startup too when pending.
    LaunchedEffect(setupRequests) {
        if (setupRequests == 0) return@LaunchedEffect
        delay(1)
        setupShown = true
    }
    LaunchedEffect(Unit) { if (bridge.plugins.state.value.sourceSetupPending) setupRequests++ }
    OnEvent(setupRevision) { if (bridge.plugins.state.value.sourceSetupRevision > 0) setupRequests++ }

    SourceSetupDialog(host, show = setupShown, onDismiss = { setupShown = false })

    MiuixDialog(
        show = pending.id.isNotEmpty() && !appPromptPending && installDecision == null,
        onDismissRequest = {},
        title = bridge.text(if (pending.trusted) "plugin.install.trusted.title" else "plugin.install.untrusted.title"),
        icon = if (pending.trusted) "verified_user" else "warning",
        text = bridge.text("plugin.install.body", pending.name, pending.version, pending.id, pending.permissions) +
            bridge.text(if (pending.trusted) "plugin.install.trustedNote" else "plugin.install.untrustedNote"),
        acceptText = bridge.text(
            when {
                installBusy -> "plugin.install.busy"
                pending.trusted -> "plugin.install.accept"
                else -> "plugin.install.acceptRisky"
            },
        ),
        rejectText = bridge.text("common.cancel"),
        closeOnScrim = false,
        closeOnEscape = false,
        backPriority = BackPriority.Dialog,
        onAccept = { if (installDecision == null) installDecision = true },
        onReject = { if (installDecision == null) installDecision = false },
        onClosed = {
            when (installDecision) {
                true -> bridge.plugins.confirmPendingPluginInstall()
                false -> bridge.plugins.cancelPendingPluginInstall()
                null -> Unit
            }
        },
    )

    MiuixDialog(
        show = removal.name.isNotEmpty() && removalDecision == null,
        onDismissRequest = {},
        title = bridge.text("plugin.remove.title"),
        icon = "delete",
        text = bridge.text("plugin.remove.body", removal.name),
        acceptText = bridge.text(if (installBusy) "plugin.remove.busy" else "plugin.page.remove.button"),
        rejectText = bridge.text("common.cancel"),
        closeOnScrim = false,
        closeOnEscape = false,
        backPriority = BackPriority.Dialog,
        onAccept = { if (removalDecision == null) removalDecision = true },
        onReject = { if (removalDecision == null) removalDecision = false },
        onClosed = {
            when (removalDecision) {
                true -> bridge.plugins.confirmSourcePluginRemoval()
                false -> bridge.plugins.cancelSourcePluginRemoval()
                null -> Unit
            }
        },
    )
}

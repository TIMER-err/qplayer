package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * The app's new-version prompt. A pending result survives Activity recreation,
 * while a new check can reopen a prompt the user already closed.
 */
@Composable
internal fun AppUpdateDialog(host: PageHost) {
    val bridge = host.bridge
    val update by bridge.system.state.collectDerived { it.update }
    var dismissRequested by remember(update.promptRevision) { mutableStateOf(false) }

    val notes = update.notes
    val canInstallSilently = update.windowsSilentAvailable && update.progress < 0
    MiuixDialog(
        show = update.promptPending && !dismissRequested,
        onDismissRequest = { dismissRequested = true },
        title = bridge.text("update.app.title"),
        icon = "system_update",
        text = bridge.text("update.app.body", update.version) +
            if (canInstallSilently) "\n\n" + bridge.text("update.windows.silentConsent") else "",
        acceptText = bridge.text("update.now"),
        rejectText = bridge.text("update.later"),
        neutralText = if (canInstallSilently) bridge.text("update.windows.silentInstall") else "",
        showNeutralButton = canInstallSilently,
        onAccept = { bridge.system.startUpdateDownload() },
        onNeutral = { bridge.system.startWindowsSilentUpdate() },
        onClosed = { bridge.system.appUpdatePromptClosed() },
        content = if (notes.isEmpty()) null else {
            {
                BasicText(
                    notes,
                    Modifier
                        .fillMaxWidth()
                        .background(Ui.colors.surfaceRaised, RoundedCornerShape(Ui.radiusMd))
                        .padding(Ui.space4),
                    style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                )
            }
        },
    )
}

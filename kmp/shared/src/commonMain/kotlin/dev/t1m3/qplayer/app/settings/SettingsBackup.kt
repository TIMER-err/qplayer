package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingsTransferState
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.dialogs.DialogTextField
import dev.t1m3.qplayer.app.dialogs.MiuixDialog

@Composable
internal fun SettingsBackupCard(bridge: PlayerBridge) {
    val transfer by bridge.settings.transferState.collectAsState()
    var exporting by remember { mutableStateOf(false) }
    CaptionedCard(bridge.text("settings.transfer.title")) {
        SettingRowFrame(
            title = bridge.text("settings.transfer.export"),
            summary = bridge.text("settings.transfer.description"),
            icon = "upload_file",
            indicator = "chevron_right",
            rowEnabled = transfer == SettingsTransferState.Idle,
            onClick = { exporting = true },
        )
        SettingRowFrame(
            title = bridge.text("settings.transfer.import"),
            icon = "download",
            indicator = "chevron_right",
            separator = true,
            rowEnabled = transfer == SettingsTransferState.Idle,
            onClick = bridge.settings::importSettings,
        )
    }
    BackupPasswordDialog(bridge, exporting, exporting = true, onCancel = { exporting = false }) { password ->
        exporting = false
        bridge.settings.exportSettings(password)
    }
}

@Composable
internal fun SettingsBackupUnlockDialog(bridge: PlayerBridge) {
    val transfer by bridge.settings.transferState.collectAsState()
    val incorrect = transfer == SettingsTransferState.IncorrectPassword
    BackupPasswordDialog(
        bridge,
        show = transfer == SettingsTransferState.PasswordRequired || incorrect,
        exporting = false,
        incorrect = incorrect,
        onCancel = bridge.settings::cancelSettingsImport,
        onSubmit = bridge.settings::unlockSettings,
    )
}

@Composable
private fun BackupPasswordDialog(
    bridge: PlayerBridge,
    show: Boolean,
    exporting: Boolean,
    incorrect: Boolean = false,
    onCancel: () -> Unit,
    onSubmit: (CharArray) -> Unit,
) {
    // Deliberately not saveable. Only these ephemeral input fields contain the entered password.
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val limit = bridge.settings.maxTransferPasswordLength
    val enabled = if (exporting) password.isEmpty() || password == confirmation else password.isNotEmpty()
    val action = bridge.text(if (exporting) "settings.transfer.export" else "settings.transfer.import")

    fun clear() {
        password = ""
        confirmation = ""
    }
    fun accept() {
        if (!show || !enabled) return
        val input = password.toCharArray()
        clear()
        onSubmit(input)
    }

    MiuixDialog(
        show = show,
        onDismissRequest = { clear(); onCancel() },
        title = action,
        icon = "lock",
        showAcceptButton = false,
        rejectText = bridge.text("common.cancel"),
    ) {
        DialogTextField(
            value = password,
            onValueChange = {
                if (it.length <= limit) password = it
                if (password.isEmpty()) confirmation = ""
            },
            label = bridge.text(if (exporting) "settings.transfer.optionalPassword" else "settings.transfer.password"),
            isPassword = true,
            errorText = if (incorrect && password.isEmpty()) bridge.text("settings.transfer.locked") else "",
            onAccepted = ::accept,
        )
        if (exporting && password.isNotEmpty()) {
            Spacer(Modifier.height(Ui.space2))
            DialogTextField(
                value = confirmation,
                onValueChange = { if (it.length <= limit) confirmation = it },
                label = bridge.text("settings.transfer.confirmPassword"),
                isPassword = true,
                onAccepted = ::accept,
            )
        }
        Spacer(Modifier.height(Ui.space3))
        MiuixButton(action, onClick = ::accept, modifier = Modifier.fillMaxWidth(), type = ButtonType.Filled, enabled = enabled)
    }
}

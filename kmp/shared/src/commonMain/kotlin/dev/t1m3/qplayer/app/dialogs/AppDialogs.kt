package dev.t1m3.qplayer.app.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import dev.t1m3.qplayer.app.shell.AppDialog
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * Every app-wide dialog of `Main.qml` (plus the font and colour pickers `SettingsPage.qml`
 * hosted). The shell-owned ones open from [open] and close through [onDismiss]; the
 * core-driven ones follow bridge state and `*Revision` counters themselves. Credential and
 * plugin onboarding/consent dialogs consume Back at `BackPriority.Dialog`, every other
 * dialog dismisses at `BackPriority.Overlay`.
 */
@Composable
fun AppDialogs(host: PageHost, open: AppDialog?, onDismiss: () -> Unit) {
    val top = host.topInset
    val bottom = host.bottomInset
    SideEffect {
        DialogInsets.top = top
        DialogInsets.bottom = bottom
    }

    LoginDialog(host, active = open == AppDialog.Login, onDismiss = onDismiss)
    VolumeDialog(host, active = open == AppDialog.Volume, onDismiss = onDismiss)
    SleepTimerDialog(host, active = open == AppDialog.SleepTimer, onDismiss = onDismiss)
    SongArtistsDialog(host)
    PluginDialogs(host)
    PluginDialog(host)
    DownloadQualityDialog(host)
    PluginUpdateDialog(host)
    AppUpdateDialog(host)
    CredentialDialogs(host, onRequestLogin = { host.openDialog(AppDialog.Login) })
    FontPickerDialog(host)
    ColorPickerDialog(host)
}

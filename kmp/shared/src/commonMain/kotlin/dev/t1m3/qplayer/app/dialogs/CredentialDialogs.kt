package dev.t1m3.qplayer.app.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.t1m3.qplayer.app.bridge.CredentialNotice
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.PageHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Dialog exit motion before the next modal opens, so two scrims never race (QML timers). */
private const val ChainDelayMs = 130L

/**
 * `CredentialDialogs.qml`: the credential-protection and graphics-fallback modals and the
 * timers that chain them. An unreadable credential envelope needs an explicit decision, so
 * the type-3 notice, the downgrade confirmation and the keystore notice consume Back
 * (`BackPriority.Dialog`) without closing; the informational ones close on Back.
 * [onRequestLogin] opens the login dialog.
 */
@Composable
internal fun CredentialDialogs(host: PageHost, onRequestLogin: () -> Unit) {
    val bridge = host.bridge
    val credentials by bridge.system.state.collectDerived { it.credentials }
    val graphicsNotice by bridge.system.state.collectDerived { it.graphicsFallbackNotice }
    val requestLogin by rememberUpdatedState(onRequestLogin)
    val scope = rememberCoroutineScope()

    var graphicsShown by remember { mutableStateOf(false) }
    var noticeShown by remember { mutableStateOf(false) }
    var keystoreShown by remember { mutableStateOf(false) }
    var downgradeShown by remember { mutableStateOf(false) }

    // QML Timer.restart(): one pending run per timer.
    val timers = remember { HashMap<String, Job>() }
    fun restart(name: String, delayMs: Long, block: () -> Unit) {
        timers[name]?.cancel()
        timers[name] = scope.launch {
            delay(delayMs)
            block()
        }
    }

    val openGraphics = {
        restart("graphics", 1L) { if (bridge.system.state.value.graphicsFallbackNotice) graphicsShown = true }
    }
    LaunchedEffect(Unit) { if (bridge.system.state.value.graphicsFallbackNotice) openGraphics() }
    OnChange(graphicsNotice) { if (it) openGraphics() }

    OnEvent(credentials.noticeRevision) {
        if (bridge.system.state.value.credentials.noticeRevision > 0) noticeShown = true
    }
    OnEvent(credentials.reloginRevision) {
        val state = bridge.system.state.value.credentials
        if (state.reloginRevision <= 0) return@OnEvent
        if (state.reloginResult == 1) {
            restart("encryptedRelogin", ChainDelayMs) { requestLogin() }
        } else {
            restart("reloginUnavailable", ChainDelayMs) { keystoreShown = true }
        }
    }

    MiuixDialog(
        show = graphicsShown,
        onDismissRequest = { graphicsShown = false },
        title = bridge.text("graphics.fallback.title"),
        icon = "warning",
        text = bridge.text("graphics.fallback.body"),
        acceptText = bridge.text("common.gotIt"),
        showRejectButton = false,
        onAccept = { bridge.system.dismissGraphicsFallbackNotice() },
    )

    val type = credentials.noticeType
    val locked = type == CredentialNotice.UNREADABLE
    MiuixDialog(
        show = noticeShown,
        onDismissRequest = { noticeShown = false },
        title = bridge.text(
            when (type) {
                CredentialNotice.ENABLED -> "credential.notice.enabled"
                CredentialNotice.UNAVAILABLE -> "credential.notice.unavailable"
                else -> "credential.notice.unreadable"
            },
        ),
        icon = if (type == CredentialNotice.ENABLED) "verified_user" else "warning",
        text = bridge.text(
            when (type) {
                CredentialNotice.ENABLED -> "credential.body.enabled"
                CredentialNotice.UNAVAILABLE -> "credential.body.fallback"
                else -> "credential.body.locked"
            },
        ),
        acceptText = bridge.text(if (locked) "common.retry" else "common.gotIt"),
        rejectText = bridge.text("credential.action.fallback"),
        rejectIcon = if (locked) "warning" else "",
        showRejectButton = locked,
        neutralText = bridge.text("credential.action.reLogin"),
        showNeutralButton = locked,
        closeOnScrim = !locked,
        closeOnEscape = !locked,
        backPriority = if (locked) BackPriority.Dialog else BackPriority.Overlay,
        onAccept = { if (locked) bridge.system.retryCredentialUnlock() },
        onReject = { if (locked) restart("fallbackConfirm", ChainDelayMs) { downgradeShown = true } },
        onNeutral = { if (locked) bridge.system.prepareEncryptedRelogin() },
    )

    MiuixDialog(
        show = keystoreShown,
        onDismissRequest = { keystoreShown = false },
        title = bridge.text("credential.keystore.title"),
        icon = "warning",
        text = bridge.text("credential.keystore.body"),
        acceptText = bridge.text("common.back"),
        showRejectButton = false,
        closeOnScrim = false,
        closeOnEscape = false,
        backPriority = BackPriority.Dialog,
        onAccept = { restart("noticeRestore", ChainDelayMs) { noticeShown = true } },
    )

    MiuixDialog(
        show = downgradeShown,
        onDismissRequest = { downgradeShown = false },
        title = bridge.text("credential.downgrade.title"),
        icon = "warning",
        text = bridge.text("credential.downgrade.body"),
        acceptText = bridge.text("credential.downgrade.accept"),
        rejectText = bridge.text("common.cancel"),
        closeOnScrim = false,
        closeOnEscape = false,
        backPriority = BackPriority.Dialog,
        onAccept = {
            scope.launch {
                if (bridge.system.fallbackCredentialsToOwnerOnly()) {
                    restart("fallbackLogin", ChainDelayMs) { requestLogin() }
                }
            }
        },
        onReject = { restart("noticeRestore", ChainDelayMs) { noticeShown = true } },
    )
}

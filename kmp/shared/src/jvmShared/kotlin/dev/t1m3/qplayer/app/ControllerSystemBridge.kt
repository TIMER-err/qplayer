package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.AppUpdateState
import dev.t1m3.qplayer.app.bridge.CredentialState
import dev.t1m3.qplayer.app.bridge.HostWindowState
import dev.t1m3.qplayer.app.bridge.Insets
import dev.t1m3.qplayer.app.bridge.SystemBridge
import dev.t1m3.qplayer.app.bridge.SystemState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [SystemBridge] over credential notices, app update, the debug log, platform flags,
 * insets ([dev.t1m3.qplayer.settings.SettingsCore]) and the host window ([HostWindow]).
 */
internal class ControllerSystemBridge(private val core: ControllerBridge) : SystemBridge {
    private val c = core.controller
    private val sc = core.settingsCore
    private val mutable = MutableStateFlow(SystemState())
    override val state: StateFlow<SystemState> = mutable.asStateFlow()

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = SystemState(
            credentials = CredentialState(
                noticeType = c.credentialNoticeType.peek() ?: 0,
                noticeRevision = c.credentialNoticeRevision.peek() ?: 0L,
                ownerOnlyFallback = c.credentialOwnerOnlyFallback.peek() == true,
                protectionBusy = c.credentialProtectionBusy.peek() == true,
                reloginResult = c.credentialReloginResult.peek() ?: 0,
                reloginRevision = c.credentialReloginRevision.peek() ?: 0L,
            ),
            update = AppUpdateState(
                available = c.updateAvailable.peek() == true,
                promptPending = c.updatePromptPending.peek() == true,
                promptRevision = (c.updatePromptRevision.peek() ?: 0).toLong(),
                version = c.updateVersion.peek().orEmpty(),
                notes = c.updateNotes.peek().orEmpty(),
                progress = c.updateProgress.peek() ?: -1,
                windowsSilentAvailable = c.windowsSilentUpdateAvailable.peek() == true,
            ),
            graphicsFallbackNotice = sc.graphicsFallbackNotice.peek() == true,
            logText = c.logText.peek().orEmpty(),
            rootInputBlocked = c.rootInputBlocked.peek() == true,
            isDesktop = sc.has("desktopLyricEnabled"),
            temperaAvailable = sc.has("temperaWholeLine"),
            hasMusicFolder = sc.has("musicFolder"),
            insets = Insets(
                left = (sc.leftInset.peek() ?: 0.0).toFloat(),
                top = (sc.topInset.peek() ?: 0.0).toFloat(),
                right = (sc.rightInset.peek() ?: 0.0).toFloat(),
                bottom = (sc.bottomInset.peek() ?: 0.0).toFloat(),
            ),
            hostWindow = core.hostWindow?.state?.value ?: HostWindowState(),
        )
    }

    override fun retryCredentialUnlock() = core.act { c.retryCredentialUnlock() }
    override fun prepareEncryptedRelogin() = core.act { c.prepareEncryptedRelogin() }
    override suspend fun fallbackCredentialsToOwnerOnly(): Boolean = core.query { c.fallbackCredentialsToOwnerOnly() }
    override fun reenableSystemCredentialProtection() = core.act { c.reenableSystemCredentialProtection() }
    override fun startUpdateDownload() = core.act { c.startUpdateDownload() }
    override fun startWindowsSilentUpdate() = core.act { c.startWindowsSilentUpdate() }
    override fun appUpdatePromptClosed() = core.act { c.appUpdatePromptClosed() }
    override fun dismissGraphicsFallbackNotice() = core.act { sc.graphicsFallbackNotice.set(false) }
    override fun setLogVisible(visible: Boolean) = core.act { c.setLogVisible(visible) }
    override fun clearLog() = core.act { c.clearLog() }
    override fun requestExit() = core.act { c.requestExit() }
    override fun setWideLayout(wide: Boolean) = core.act { c.setWideLayout(wide) }
    override fun setRootInputBlocked(blocked: Boolean) = core.act { c.setRootInputBlocked(blocked) }
    override fun setArtistPageOpen(open: Boolean) = core.act { c.setArtistPageOpen(open) }
    override fun setAlbumPageOpen(open: Boolean) = core.act { c.setAlbumPageOpen(open) }
    override fun setQueueOpen(open: Boolean) = core.act { c.setQueueOpen(open) }
    override fun setInsets(insets: Insets) = core.act {
        sc.setInsets(insets.left.toDouble(), insets.top.toDouble(), insets.right.toDouble(), insets.bottom.toDouble())
    }

    override fun minimizeWindow() {
        val window = core.hostWindow ?: return
        core.onOwner { window.minimize() }
    }

    override fun toggleMaximizeWindow() {
        val window = core.hostWindow ?: return
        core.onOwner { window.toggleMaximize() }
    }

    override fun closeWindow() {
        val window = core.hostWindow ?: return
        core.onOwner { window.close() }
    }

    override fun saveImagePng(suggestedName: String, pngBytes: ByteArray, onResult: (Boolean) -> Unit) {
        core.host.saveImagePng(suggestedName, pngBytes).whenComplete { ok, err ->
            onResult(err == null && ok == true)
        }
    }
}

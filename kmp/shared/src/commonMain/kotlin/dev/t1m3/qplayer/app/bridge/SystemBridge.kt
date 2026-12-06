package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** `PlayerController.credentialNoticeType` values. */
object CredentialNotice {
    const val ENABLED = 1
    const val UNAVAILABLE = 2
    const val UNREADABLE = 3
}

/**
 * Credential-protection notices.
 *
 * @property noticeType see [CredentialNotice] (`credentialNoticeType`), shown on [noticeRevision]
 *   (`credentialNoticeRevision`).
 * @property ownerOnlyFallback credentials fell back to owner-only storage (`credentialOwnerOnlyFallback`).
 * @property protectionBusy `credentialProtectionBusy`.
 * @property reloginResult 1 = relogin prepared, open the login dialog; else keystore unavailable
 *   (`credentialReloginResult`), delivered on [reloginRevision] (`credentialReloginRevision`).
 */
data class CredentialState(
    val noticeType: Int = 0,
    val noticeRevision: Long = 0L,
    val ownerOnlyFallback: Boolean = false,
    val protectionBusy: Boolean = false,
    val reloginResult: Int = 0,
    val reloginRevision: Long = 0L,
)

/**
 * App self-update.
 *
 * @property available / version / notes `updateAvailable` / `updateVersion` / `updateNotes`.
 * @property promptPending show the prompt even when it was published before the UI was created.
 * @property promptRevision distinguishes a new prompt from one that is already closing.
 * @property progress -1 idle, 0..100 downloading, -2 failed (`updateProgress`).
 */
data class AppUpdateState(
    val available: Boolean = false,
    val promptPending: Boolean = false,
    val promptRevision: Long = 0L,
    val version: String = "",
    val notes: String = "",
    val progress: Int = -1,
    val windowsSilentAvailable: Boolean = false,
)

/** Safe-area insets in dp (`SettingsCore.leftInset/topInset/rightInset/bottomInset`). */
data class Insets(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f,
)

/**
 * The host window's custom chrome (the old `hostWindow` object). Desktop only:
 * [available] is false elsewhere and the actions do nothing.
 *
 * @property nativeButtonsEnd x where native window buttons end, 0 when none.
 * @property buttonWidthPx width of one caption button (46 by default).
 * @property fullscreenExitHold / fullscreenExitProgress the hold-to-exit-fullscreen hint and its 0..1 progress.
 */
data class HostWindowState(
    val available: Boolean = false,
    val focused: Boolean = true,
    val maximized: Boolean = false,
    val nativeButtonsEnd: Double = 0.0,
    val buttonWidthPx: Double = 46.0,
    val fullscreen: Boolean = false,
    val fullscreenExitHold: Boolean = false,
    val fullscreenExitProgress: Double = 0.0,
)

/**
 * App-wide system state: notices, update, debug log, platform flags, insets and window chrome.
 *
 * @property graphicsFallbackNotice show the graphics fallback dialog (`SettingsCore.graphicsFallbackNotice`).
 * @property logText the debug log, rebuilt only while the log overlay is visible (`logText`).
 * @property rootInputBlocked a route is open over the root tabs (`rootInputBlocked`; set with
 *   [SystemBridge.setRootInputBlocked]).
 * @property isDesktop desktop build: `SettingsCore.has("desktopLyricEnabled")`.
 * @property temperaAvailable Tempera exists on this build: `SettingsCore.has("temperaWholeLine")`.
 * @property hasMusicFolder the library scans a music folder (desktop): `SettingsCore.has("musicFolder")`.
 */
data class SystemState(
    val credentials: CredentialState = CredentialState(),
    val update: AppUpdateState = AppUpdateState(),
    val graphicsFallbackNotice: Boolean = false,
    val logText: String = "",
    val rootInputBlocked: Boolean = false,
    val isDesktop: Boolean = false,
    val temperaAvailable: Boolean = false,
    val hasMusicFolder: Boolean = false,
    val insets: Insets = Insets(),
    val hostWindow: HostWindowState = HostWindowState(),
)

interface SystemBridge {
    val state: StateFlow<SystemState>

    fun retryCredentialUnlock()
    fun prepareEncryptedRelogin()

    /** Downgrades credential storage; true when the user should sign in again. */
    suspend fun fallbackCredentialsToOwnerOnly(): Boolean
    fun reenableSystemCredentialProtection()

    fun startUpdateDownload()
    fun startWindowsSilentUpdate()
    fun appUpdatePromptClosed()

    /** Acknowledges the graphics fallback dialog (`graphicsFallbackNotice = false`). */
    fun dismissGraphicsFallbackNotice()

    fun setLogVisible(visible: Boolean)
    fun clearLog()

    /** Nothing consumed a back press: leave the app (Android finishes the activity). */
    fun requestExit()

    // UI → core state pushes; they gate input routing, the IME and per-frame work in the core.
    fun setWideLayout(wide: Boolean)
    fun setRootInputBlocked(blocked: Boolean)
    fun setArtistPageOpen(open: Boolean)
    fun setAlbumPageOpen(open: Boolean)
    fun setQueueOpen(open: Boolean)

    /** Reports the safe-area insets (dp) the core's own renderers lay out against. */
    fun setInsets(insets: Insets)

    fun minimizeWindow()
    fun toggleMaximizeWindow()
    fun closeWindow()

    /** Saves a PNG image (e.g. lyric poster) to the OS gallery or via file picker. */
    fun saveImagePng(suggestedName: String, pngBytes: ByteArray, onResult: (Boolean) -> Unit = {}) {
        onResult(false)
    }
}

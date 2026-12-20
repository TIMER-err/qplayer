package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** `PlayerController.qrStatus` values the login dialog distinguishes. */
object QrStatus {
    const val LOADING = 0
    const val EXPIRED = 800
    const val CONFIRM = 802
    const val DONE = 803
}

/**
 * The login dialog of the provider chosen by [AccountBridge.beginSourceLogin].
 *
 * @property providerName `loginProviderName`.
 * @property pluginLoginActive the provider supports login at all (`pluginLoginActive`).
 * @property methodsReady `pluginLoginMethodsReady`.
 * @property methods `loginMethods`.
 * @property qrAvailable / appAvailable / credentialAvailable `pluginQrLoginAvailable` /
 *   `pluginAppLoginAvailable` / `pluginCredentialLoginAvailable`.
 * @property webAvailable `webLoginAvailable`.
 * @property appLabel / appButtonLabel / appInstructions `loginAppLabel` / `loginAppButtonLabel` / `loginAppInstructions`.
 * @property appOpenAvailable `loginAppOpenAvailable`.
 * @property webInstructions / credentialInstructions / credentialLabel `loginWebInstructions` /
 *   `loginCredentialInstructions` / `loginCredentialLabel`.
 * @property qrImage QR modules, row-major, true = dark (`qrImage`).
 * @property qrImagePath a ready QR image file, preferred over [qrImage] when non-empty (`qrImagePath`).
 * @property qrStatus see [QrStatus] (`qrStatus`).
 * @property qrMethodId selected QR method (`qrLoginMethodId`).
 * @property progressMessage status text supplied by the source plugin (`loginProgressMessage`).
 * @property webBusy / webError `webLoginBusy` / `webLoginError`.
 * @property successRevision bumped on a successful sign-in (`webLoginSuccessRevision`).
 */
data class LoginState(
    val providerName: String = "",
    val pluginLoginActive: Boolean = false,
    val methodsReady: Boolean = false,
    val methods: List<LoginMethod> = emptyList(),
    val qrAvailable: Boolean = false,
    val appAvailable: Boolean = false,
    val credentialAvailable: Boolean = false,
    val webAvailable: Boolean = false,
    val appLabel: String = "",
    val appButtonLabel: String = "",
    val appInstructions: String = "",
    val appOpenAvailable: Boolean = false,
    val webInstructions: String = "",
    val credentialInstructions: String = "",
    val credentialLabel: String = "",
    val qrImage: List<List<Boolean>> = emptyList(),
    val qrImagePath: String = "",
    val qrStatus: Int = QrStatus.LOADING,
    val qrMethodId: String = "",
    val progressMessage: String = "",
    val webBusy: Boolean = false,
    val webError: String = "",
    val successRevision: Long = 0L,
)

/**
 * The signed-in user and every source account.
 *
 * @property loggedIn / userName / userAvatar `loggedIn` / `userName` / `userAvatar`.
 * @property userVipType / userLevel / userSignature `userVipType` / `userLevel` / `userSignature`.
 * @property likedCount `likedCount`.
 * @property sourceAccounts `sourceAccounts`.
 * @property login the login dialog of the provider being signed in.
 */
data class AccountState(
    val loggedIn: Boolean = false,
    val userName: String = "",
    val userAvatar: String = "",
    val userVipType: Int = 0,
    val userLevel: Int = 0,
    val userSignature: String = "",
    val likedCount: Int = 0,
    val sourceAccounts: List<SourceAccountRow> = emptyList(),
    val login: LoginState = LoginState(),
)

interface AccountBridge {
    val state: StateFlow<AccountState>

    /** Prepares the login dialog for [providerId]; open the dialog only when this returns true. */
    suspend fun beginSourceLogin(providerId: String): Boolean
    fun logoutSource(providerId: String)

    fun startWebLogin()
    fun cancelSourceLogin()
    fun submitCookieLogin(cookieHeader: String)
    fun startQrLogin(methodId: String)
    fun startAppLogin()
    fun openLoginApp()
}

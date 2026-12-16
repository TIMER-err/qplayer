package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.AccountBridge
import dev.t1m3.qplayer.app.bridge.AccountState
import dev.t1m3.qplayer.app.bridge.LoginState
import dev.t1m3.qplayer.app.bridge.QrStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import dev.t1m3.qplayer.media.LoginMethod as CoreLoginMethod
import dev.t1m3.qplayer.plugin.SourceAccountRow as CoreSourceAccountRow

/** [AccountBridge] over the signed-in user, source accounts and the login dialog. */
internal class ControllerAccountBridge(private val core: ControllerBridge) : AccountBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(AccountState())
    override val state: StateFlow<AccountState> = mutable.asStateFlow()
    private val accounts = ListMapper(CoreSourceAccountRow::toItem)
    private val methods = ListMapper(CoreLoginMethod::toItem)
    private val qrRows = ListMapper<List<Boolean?>, List<Boolean>> { row -> row.map { it == true } }

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = AccountState(
            loggedIn = c.loggedIn.peek() == true,
            userName = c.userName.peek().orEmpty(),
            userAvatar = c.userAvatar.peek().orEmpty(),
            userVipType = c.userVipType.peek() ?: 0,
            userLevel = c.userLevel.peek() ?: 0,
            userSignature = c.userSignature.peek().orEmpty(),
            likedCount = c.likedCount.peek() ?: 0,
            sourceAccounts = accounts.map(c.sourceAccounts.peek()),
            login = LoginState(
                providerName = c.loginProviderName.peek().orEmpty(),
                pluginLoginActive = c.pluginLoginActive.peek() == true,
                methodsReady = c.pluginLoginMethodsReady.peek() == true,
                methods = methods.map(c.loginMethods.peek()),
                qrAvailable = c.pluginQrLoginAvailable.peek() == true,
                appAvailable = c.pluginAppLoginAvailable.peek() == true,
                credentialAvailable = c.pluginCredentialLoginAvailable.peek() == true,
                webAvailable = c.webLoginAvailable.peek() == true,
                appLabel = c.loginAppLabel.peek().orEmpty(),
                appButtonLabel = c.loginAppButtonLabel.peek().orEmpty(),
                appInstructions = c.loginAppInstructions.peek().orEmpty(),
                appOpenAvailable = c.loginAppOpenAvailable.peek() == true,
                webInstructions = c.loginWebInstructions.peek().orEmpty(),
                credentialInstructions = c.loginCredentialInstructions.peek().orEmpty(),
                credentialLabel = c.loginCredentialLabel.peek().orEmpty(),
                qrImage = qrRows.map(c.qrImage.peek()),
                qrImagePath = c.qrImagePath.peek().orEmpty(),
                qrStatus = c.qrStatus.peek() ?: QrStatus.LOADING,
                webBusy = c.webLoginBusy.peek() == true,
                webError = c.webLoginError.peek().orEmpty(),
                successRevision = c.webLoginSuccessRevision.peek() ?: 0L,
            ),
        )
    }

    override suspend fun beginSourceLogin(providerId: String): Boolean = core.query { c.beginSourceLogin(providerId) }
    override fun logoutSource(providerId: String) = core.act { c.logoutSource(providerId) }
    override fun startWebLogin() = core.act { c.startWebLogin() }
    override fun cancelWebLogin() = core.act { c.cancelWebLogin() }
    override fun clearWebLoginError() = core.act { c.clearWebLoginError() }
    override fun submitCookieLogin(cookieHeader: String) = core.act { c.submitCookieLogin(cookieHeader) }
    override fun startQrLogin(methodId: String) = core.act { c.startQrLogin(methodId.ifEmpty { null }) }
    override fun startAppLogin() = core.act { c.startAppLogin() }
    override fun openLoginApp() = core.act { c.openLoginApp() }
    override fun pollQrLogin() = core.act { c.pollQrLogin() }
}

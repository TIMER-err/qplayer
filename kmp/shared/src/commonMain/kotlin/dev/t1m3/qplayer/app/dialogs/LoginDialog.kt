package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.t1m3.qplayer.app.bridge.LoginState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.QrStatus
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.coverModel
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import kotlin.math.ceil
import kotlin.math.floor

private const val ModeQr = 0
private const val ModeWeb = 1
private const val ModeCookie = 2
private const val ModeApp = 3

/** Login modes the provider offers, in tab order: app, QR, website, cookie. */
private fun availableModes(login: LoginState): List<Int> {
    if (!login.methodsReady || login.methods.isEmpty()) return emptyList()
    return buildList {
        if (login.appAvailable) add(ModeApp)
        if (login.qrAvailable) add(ModeQr)
        if (login.webAvailable) add(ModeWeb)
        if (login.credentialAvailable) add(ModeCookie)
    }
}

/**
 * `LoginDialog.qml`: sign-in for the provider chosen by `beginSourceLogin` ([active]).
 * Once the provider's methods arrive it selects the first mode (app, QR, website, cookie)
 * and starts it; QR and app modes poll every 800 ms. It closes on a successful web/cookie
 * login or QR status 803, and cannot be dismissed while a web login is busy.
 */
@Composable
internal fun LoginDialog(host: PageHost, active: Boolean, onDismiss: () -> Unit) {
    val bridge = host.bridge
    val account = bridge.account
    val login by account.state.collectDerived { it.login }
    val scope = rememberCoroutineScope()
    val isActive by rememberUpdatedState(active)
    val dismiss by rememberUpdatedState(onDismiss)

    var loginMode by remember { mutableIntStateOf(-1) }
    var selectedQrMethodId by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var cookieText by remember { mutableStateOf("") }
    val jobs = remember { arrayOfNulls<Job>(2) } // [0] mode selection, [1] QR reveal
    val modes = availableModes(login)
    val qrMethods = remember(login.methods) { login.methods.filter { it.type == "qr" } }

    fun launchQr(methodId: String = selectedQrMethodId) {
        val targetId = methodId.takeIf { id -> qrMethods.any { it.id == id } }
            ?: qrMethods.firstOrNull()?.id.orEmpty()
        selectedQrMethodId = targetId
        ready = false
        account.startQrLogin(targetId)
        jobs[1]?.cancel()
        jobs[1] = scope.launch {
            delay(280)
            ready = true
        }
    }

    fun startCurrentMode() {
        val state = account.state.value.login
        if (!isActive || !state.methodsReady || loginMode !in availableModes(state)) return
        if (loginMode == ModeQr) {
            launchQr()
        } else if (loginMode == ModeApp) {
            account.startAppLogin()
        }
    }

    // `onLoginModeChanged`: a different mode cancels the running web login and starts.
    fun setMode(mode: Int) {
        if (mode == loginMode) return
        loginMode = mode
        if (isActive) {
            account.cancelWebLogin()
            account.clearWebLoginError()
            startCurrentMode()
        }
    }

    fun selectCurrentMode() {
        if (!isActive) return
        val next = availableModes(account.state.value.login).firstOrNull() ?: -1
        if (loginMode == next) startCurrentMode() else setMode(next)
    }

    // Metadata and availability can settle after opening: select 1 ms later.
    fun restartModeSelection() {
        jobs[0]?.cancel()
        jobs[0] = scope.launch {
            delay(1)
            selectCurrentMode()
        }
    }

    OnChange(active) { nowActive ->
        if (nowActive) {
            account.clearWebLoginError()
            setMode(-1)
            selectedQrMethodId = ""
            cookieText = ""
            ready = false
            restartModeSelection()
        } else {
            jobs[0]?.cancel()
        }
    }
    OnChange(modes) { if (isActive) restartModeSelection() }
    OnEvent(login.successRevision) { if (isActive) dismiss() }
    OnChange(login.qrStatus) { if (it == QrStatus.DONE && isActive) dismiss() }

    val polling = active && login.methodsReady && (loginMode == ModeQr || loginMode == ModeApp)
    LaunchedEffect(polling) {
        if (!polling) return@LaunchedEffect
        while (true) {
            delay(800)
            account.pollQrLogin()
        }
    }

    MiuixDialog(
        show = active,
        onDismissRequest = onDismiss,
        icon = "account_circle",
        title = bridge.text("login.title", login.providerName),
        showAcceptButton = false,
        showRejectButton = !login.webBusy,
        rejectText = bridge.text("common.cancel"),
        closeOnScrim = false,
        closeOnEscape = !login.webBusy,
        maxHeightFraction = 0.90f,
        onClosed = { account.cancelWebLogin() },
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space3)) {
            if (!login.pluginLoginActive || (!login.methodsReady && login.webError.isNotEmpty())) {
                SecondaryText(if (login.pluginLoginActive) login.webError else bridge.text("login.unsupported"))
            }
            if (login.pluginLoginActive && !login.methodsReady && login.webError.isEmpty()) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), size = 48.dp)
            }
            if (login.methodsReady && modes.size > 1) {
                val colors = Ui.colors
                val appLabel = login.appLabel.ifEmpty { bridge.text("login.mode.app") }
                val labels = listOf(bridge.text("login.mode.qr"), bridge.text("login.mode.web"), "Cookie", appLabel)
                TabRowWithContour(
                    tabs = modes.map { labels[it] },
                    selectedTabIndex = modes.indexOf(loginMode).coerceAtLeast(0),
                    onTabSelected = { setMode(modes[it]) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = TabRowDefaults.tabRowColors(
                        backgroundColor = colors.surfaceSunken,
                        contentColor = colors.textSecondary,
                        selectedBackgroundColor = colors.accentSoft,
                        selectedContentColor = colors.accent,
                    ),
                    height = 40.dp,
                    cornerRadius = Ui.radiusSm,
                )
            }
            if (login.methodsReady) {
                when (loginMode) {
                    ModeQr -> QrMode(
                        bridge = bridge,
                        login = login,
                        active = active,
                        ready = ready,
                        qrMethods = qrMethods,
                        selectedQrMethodId = selectedQrMethodId,
                        onSelectQrMethod = { id ->
                            if (id != selectedQrMethodId) launchQr(id)
                        },
                        onRetry = { launchQr() },
                    )
                    ModeApp -> AppMode(bridge, login)
                    ModeWeb -> WebMode(bridge, login)
                    ModeCookie -> CookieMode(bridge, login, cookieText, onCookieChange = { cookieText = it })
                }
            }
        }
    }
}

@Composable
private fun SecondaryText(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) {
    BasicText(
        text,
        modifier.fillMaxWidth(),
        style = uiText(Ui.textCallout, color = Ui.colors.textSecondary).copy(textAlign = align),
    )
}

/** `statusText(code)` of the QML. */
private fun statusText(bridge: PlayerBridge, login: LoginState, appMode: Boolean): String = when (login.qrStatus) {
    QrStatus.LOADING -> bridge.text("login.qr.loading")
    QrStatus.CONFIRM -> bridge.text(if (appMode) "login.app.confirm" else "login.qr.confirm")
    QrStatus.DONE -> bridge.text("login.qr.done")
    QrStatus.EXPIRED -> login.webError.ifEmpty { bridge.text("login.qr.expired") }
    else -> if (appMode) bridge.text("login.app.waiting") else bridge.text("login.qr.scan", login.providerName)
}

@Composable
private fun StatusText(bridge: PlayerBridge, login: LoginState, appMode: Boolean) {
    val failed = login.qrStatus == QrStatus.EXPIRED && login.webError.isNotEmpty()
    BasicText(
        statusText(bridge, login, appMode),
        Modifier.fillMaxWidth(),
        style = uiText(Ui.textCallout, color = if (failed) Ui.colors.danger else Ui.colors.textSecondary)
            .copy(textAlign = TextAlign.Center),
    )
}

@Composable
private fun QrMode(
    bridge: PlayerBridge,
    login: LoginState,
    active: Boolean,
    ready: Boolean,
    qrMethods: List<dev.t1m3.qplayer.app.bridge.LoginMethod>,
    selectedQrMethodId: String,
    onSelectQrMethod: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val account = bridge.account
    val colors = Ui.colors
    val selectedIdx = qrMethods.indexOfFirst { it.id == selectedQrMethodId }.coerceAtLeast(0)
    val selectedMethod = qrMethods.getOrNull(selectedIdx)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space3)) {
        if (qrMethods.size > 1) {
            TabRowWithContour(
                tabs = qrMethods.map { it.label.ifEmpty { it.id } },
                selectedTabIndex = selectedIdx,
                onTabSelected = { idx -> qrMethods.getOrNull(idx)?.let { onSelectQrMethod(it.id) } },
                modifier = Modifier.fillMaxWidth(),
                colors = TabRowDefaults.tabRowColors(
                    backgroundColor = colors.surfaceSunken,
                    contentColor = colors.textSecondary,
                    selectedBackgroundColor = colors.accentSoft,
                    selectedContentColor = colors.accent,
                ),
                height = 36.dp,
                cornerRadius = Ui.radiusSm,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val side = minOf(200.dp, maxWidth)
            // White in both themes: scanners need the light quiet zone.
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(side)
                    .background(Color.White, RoundedCornerShape(Ui.radiusMd)),
                contentAlignment = Alignment.Center,
            ) {
                val codeSide = (side - 20.dp).coerceAtLeast(0.dp)
                val imageVisible = login.qrImagePath.isNotEmpty() && codeSide > 0.dp
                val canvasVisible = !imageVisible && ready && login.qrImage.isNotEmpty() && codeSide > 0.dp
                if (imageVisible) {
                    AsyncImage(
                        model = remember(login.qrImagePath) { coverModel(login.qrImagePath) },
                        contentDescription = null,
                        modifier = Modifier.size(codeSide),
                        contentScale = ContentScale.Fit,
                    )
                } else if (canvasVisible) {
                    val matrix = login.qrImage
                    Canvas(Modifier.size(codeSide)) {
                        drawRect(Color.White)
                        val count = matrix.size
                        val cell = size.width / count
                        val cellSize = Size(ceil(cell), ceil(cell))
                        for (y in 0 until count) {
                            val row = matrix[y]
                            for (x in row.indices) {
                                if (row[x]) {
                                    drawRect(Color.Black, Offset(floor(x * cell), floor(y * cell)), cellSize)
                                }
                            }
                        }
                    }
                }
                if (active && !imageVisible && !canvasVisible) {
                    CircularProgressIndicator(size = 48.dp)
                }
            }
        }
        StatusText(bridge, login, appMode = false)
        if (selectedMethod != null && selectedMethod.instructions.isNotEmpty() && qrMethods.size > 1) {
            SecondaryText(selectedMethod.instructions)
        }
        if (login.appOpenAvailable) {
            MiuixButton(
                text = login.appButtonLabel,
                onClick = { account.openLoginApp() },
                modifier = Modifier.fillMaxWidth(),
                icon = "open_in_new",
                cornerRadius = Ui.radiusFull,
            )
        }
        if (login.qrStatus == QrStatus.EXPIRED) {
            MiuixButton(
                text = bridge.text("login.qr.retry"),
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                icon = "refresh",
                type = ButtonType.FilledTonal,
                cornerRadius = Ui.radiusFull,
            )
        }
    }
}

@Composable
private fun AppMode(bridge: PlayerBridge, login: LoginState) {
    val account = bridge.account
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Ui.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SecondaryText(login.appInstructions)
        MiuixButton(
            text = if (login.qrStatus == QrStatus.LOADING) bridge.text("login.qr.loading") else login.appButtonLabel,
            onClick = { account.openLoginApp() },
            icon = "open_in_new",
            enabled = login.appOpenAvailable,
            cornerRadius = Ui.radiusFull,
        )
        StatusText(bridge, login, appMode = true)
        if (login.qrStatus == QrStatus.EXPIRED) {
            MiuixButton(
                text = bridge.text("login.qr.retry"),
                onClick = { account.startAppLogin() },
                icon = "refresh",
                type = ButtonType.FilledTonal,
                cornerRadius = Ui.radiusFull,
            )
        }
    }
}

@Composable
private fun WebMode(bridge: PlayerBridge, login: LoginState) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Ui.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SecondaryText(login.webInstructions)
        MiuixButton(
            text = bridge.text(if (login.webBusy) "login.web.waiting" else "login.web.open"),
            onClick = { bridge.account.startWebLogin() },
            icon = "open_in_new",
            enabled = !login.webBusy,
            cornerRadius = Ui.radiusFull,
        )
        if (login.webError.isNotEmpty()) {
            BasicText(
                login.webError,
                Modifier.fillMaxWidth(),
                style = uiText(Ui.textCaption, color = Ui.colors.danger).copy(textAlign = TextAlign.Center),
            )
        }
    }
}

@Composable
private fun CookieMode(bridge: PlayerBridge, login: LoginState, cookieText: String, onCookieChange: (String) -> Unit) {
    val submit = { bridge.account.submitCookieLogin(cookieText) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space3)) {
        SecondaryText(login.credentialInstructions, align = TextAlign.Start)
        DialogTextField(
            value = cookieText,
            onValueChange = onCookieChange,
            label = login.credentialLabel,
            outlined = true,
            isPassword = true,
            errorText = login.webError,
            onAccepted = { if (cookieText.isNotEmpty() && !login.webBusy) submit() },
        )
        MiuixButton(
            text = bridge.text(if (login.webBusy) "login.web.verifying" else "login.web.verify"),
            onClick = submit,
            modifier = Modifier.fillMaxWidth(),
            enabled = cookieText.isNotBlank() && !login.webBusy,
            cornerRadius = Ui.radiusFull,
        )
    }
}

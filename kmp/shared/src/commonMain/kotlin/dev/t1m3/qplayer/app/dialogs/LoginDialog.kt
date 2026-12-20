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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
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

/** Sign-in for the selected source. The controller owns the active challenge and polling. */
@Composable
internal fun LoginDialog(host: PageHost, active: Boolean, onDismiss: () -> Unit) {
    val bridge = host.bridge
    val account = bridge.account
    val login by account.state.collectDerived { it.login }
    var loginMode by remember { mutableIntStateOf(-1) }
    var cookieText by remember { mutableStateOf("") }
    val modes = availableModes(login)

    fun setMode(mode: Int) {
        if (mode == loginMode) return
        loginMode = mode
        when (mode) {
            ModeQr -> account.startQrLogin(login.qrMethodId)
            ModeApp -> account.startAppLogin()
            ModeWeb, ModeCookie -> account.cancelSourceLogin()
        }
    }

    LaunchedEffect(active, modes) {
        if (!active) {
            loginMode = -1
            cookieText = ""
        } else if (loginMode !in modes) {
            setMode(modes.firstOrNull() ?: -1)
        }
    }
    OnEvent(login.successRevision) { if (active) onDismiss() }

    MiuixDialog(
        show = active,
        onDismissRequest = {
            account.cancelSourceLogin()
            onDismiss()
        },
        icon = "account_circle",
        title = bridge.text("login.title", login.providerName),
        showAcceptButton = false,
        showRejectButton = !login.webBusy,
        rejectText = bridge.text("common.cancel"),
        closeOnScrim = false,
        closeOnEscape = !login.webBusy,
        maxHeightFraction = 0.9f,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space3)) {
            if (!login.pluginLoginActive || (!login.methodsReady && login.webError.isNotEmpty())) {
                SecondaryText(if (login.pluginLoginActive) login.webError else bridge.text("login.unsupported"))
            }
            if (login.pluginLoginActive && !login.methodsReady && login.webError.isEmpty()) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), size = 48.dp)
            }
            if (login.methodsReady && modes.size > 1) {
                val appLabel = login.appLabel.ifEmpty { bridge.text("login.mode.app") }
                val labels = listOf(bridge.text("login.mode.qr"), bridge.text("login.mode.web"), "Cookie", appLabel)
                LoginTabs(modes.map { labels[it] }, modes.indexOf(loginMode).coerceAtLeast(0)) {
                    if (active && !login.webBusy) setMode(modes[it])
                }
            }
            if (login.methodsReady) {
                when (loginMode) {
                    ModeQr -> QrMode(bridge, login, active)
                    ModeApp -> AppMode(bridge, login)
                    ModeWeb -> WebMode(bridge, login)
                    ModeCookie -> CookieMode(bridge, login, cookieText, onCookieChange = { cookieText = it })
                }
            }
        }
    }
}

@Composable
private fun LoginTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = Ui.colors
    TabRowWithContour(
        tabs = labels,
        selectedTabIndex = selected,
        onTabSelected = onSelect,
        modifier = Modifier.fillMaxWidth(),
        colors = TabRowDefaults.tabRowColors(
            backgroundColor = colors.surfaceSunken,
            contentColor = colors.textSecondary,
            selectedBackgroundColor = colors.accentSoft,
            selectedContentColor = colors.accent,
        ),
        height = 48.dp,
        cornerRadius = Ui.radiusSm,
    )
}

@Composable
private fun SecondaryText(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) {
    BasicText(
        text,
        modifier.fillMaxWidth(),
        style = uiText(Ui.textCallout, color = Ui.colors.textSecondary).copy(textAlign = align),
    )
}

@Composable
private fun StatusText(bridge: PlayerBridge, login: LoginState, appMode: Boolean, qrInstructions: String = "") {
    val text = login.webError.ifEmpty {
        when (login.qrStatus) {
            QrStatus.LOADING -> bridge.text("login.qr.loading")
            QrStatus.CONFIRM -> login.progressMessage.ifEmpty {
                bridge.text(if (appMode) "login.app.confirm" else "login.qr.confirm")
            }
            QrStatus.DONE -> bridge.text("login.qr.done")
            QrStatus.EXPIRED -> bridge.text("login.qr.expired")
            else -> login.progressMessage.ifEmpty {
                if (appMode) bridge.text("login.app.waiting")
                else qrInstructions.ifEmpty { bridge.text("login.qr.scan", login.providerName) }
            }
        }
    }
    BasicText(
        text,
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        style = uiText(Ui.textCallout, color = if (login.webError.isNotEmpty()) Ui.colors.danger else Ui.colors.textSecondary)
            .copy(textAlign = TextAlign.Center),
    )
}

@Composable
private fun QrMode(bridge: PlayerBridge, login: LoginState, active: Boolean) {
    val account = bridge.account
    val methods = remember(login.methods) { login.methods.filter { it.type == "qr" } }
    val selectedIndex = methods.indexOfFirst { it.id == login.qrMethodId }
    val selected = methods.getOrNull(selectedIndex) ?: return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space3)) {
        if (methods.size > 1) {
            val labels = remember(methods) { methods.map { it.label.ifEmpty { it.id } } }
            LoginTabs(labels, selectedIndex) { index ->
                if (active && index != selectedIndex) account.startQrLogin(methods[index].id)
            }
        }
        if (login.qrStatus != QrStatus.EXPIRED &&
            (login.qrStatus == QrStatus.LOADING || login.qrImagePath.isNotEmpty() || login.qrImage.isNotEmpty())
        ) {
            QrImage(bridge, login)
        }
        StatusText(bridge, login, appMode = false, qrInstructions = selected.instructions)
        if (login.qrStatus == QrStatus.EXPIRED) {
            MiuixButton(
                text = bridge.text("login.qr.retry"),
                onClick = { account.startQrLogin(selected.id) },
                enabled = active,
                modifier = Modifier.fillMaxWidth(),
                icon = "refresh",
                type = ButtonType.FilledTonal,
                cornerRadius = Ui.radiusFull,
            )
        } else if (login.appOpenAvailable) {
            MiuixButton(
                text = login.appButtonLabel,
                onClick = { account.openLoginApp() },
                enabled = active,
                modifier = Modifier.fillMaxWidth(),
                icon = "open_in_new",
                cornerRadius = Ui.radiusFull,
            )
        }
    }
}

@Composable
private fun QrImage(bridge: PlayerBridge, login: LoginState) {
    val description = bridge.text("login.mode.qr")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val side = minOf(200.dp, maxWidth)
        // Scanners need a light border around the code in both themes.
        Box(
            Modifier
                .align(Alignment.Center)
                .size(side)
                .background(Color.White, RoundedCornerShape(Ui.radiusMd)),
            contentAlignment = Alignment.Center,
        ) {
            val codeSide = (side - 20.dp).coerceAtLeast(0.dp)
            if (login.qrImagePath.isNotEmpty() && codeSide > 0.dp) {
                AsyncImage(
                    model = remember(login.qrImagePath) { coverModel(login.qrImagePath) },
                    contentDescription = description,
                    modifier = Modifier.size(codeSide),
                    contentScale = ContentScale.Fit,
                )
            } else if (login.qrImage.isNotEmpty() && codeSide > 0.dp) {
                val matrix = login.qrImage
                Canvas(Modifier.size(codeSide).semantics { contentDescription = description }) {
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
            } else if (login.qrStatus == QrStatus.LOADING) {
                CircularProgressIndicator(size = 48.dp)
            }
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

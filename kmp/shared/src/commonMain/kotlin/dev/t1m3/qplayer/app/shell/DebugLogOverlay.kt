package dev.t1m3.qplayer.app.shell

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi

/**
 * Full-window debug log opened from Settings (`DebugLogOverlay.qml`). The core rebuilds
 * the log text only while this is shown (`setLogVisible`).
 */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun DebugLogOverlay(
    bridge: PlayerBridge,
    topInset: Dp,
    bottomInset: Dp,
    onCloseRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val system by bridge.system.state.collectAsState()
    val colors = Ui.colors
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxSize().background(colors.background).swallowInput()) {
        val gutter = Ui.gutter(maxWidth)
        Column(Modifier.fillMaxSize().padding(top = topInset, bottom = bottomInset)) {
            RouteHeader(
                title = bridge.text("log.title"),
                onBack = onCloseRequest,
                elevated = scroll.value > 1,
            ) {
                GlyphIconButton(icon = "delete", onClick = { bridge.system.clearLog() })
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = gutter)
                    .verticalScrollBar(scroll).smoothWheel(scroll).verticalScroll(scroll),
            ) {
                BasicText(
                    text = system.logText,
                    modifier = Modifier.fillMaxWidth(),
                    // WrapAnywhere: long tokens (paths, stack frames) break mid-word.
                    style = uiText(Ui.textCaption, color = colors.textSecondary).copy(lineBreak = LineBreak.Simple),
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

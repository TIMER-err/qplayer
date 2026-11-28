package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.design.Ui

/**
 * The shared empty state of every destination that needs an active source plugin
 * (`SourceSetupPrompt.qml`). It covers the destination so stale data and controls
 * from a removed source cannot be operated; the shell sizes it to the content panel.
 */
@Composable
fun SourceSetupPrompt(bridge: PlayerBridge, modifier: Modifier = Modifier) {
    Box(modifier.background(Ui.colors.background).swallowInput()) {
        EmptyState(
            icon = "extension",
            title = bridge.text("source.prompt.title"),
            message = bridge.text("source.prompt.desc"),
            modifier = Modifier.fillMaxSize(),
            actionText = bridge.text("source.prompt.button"),
            actionIcon = "add",
            onAction = { bridge.plugins.requestSourceSetup() },
        )
    }
}

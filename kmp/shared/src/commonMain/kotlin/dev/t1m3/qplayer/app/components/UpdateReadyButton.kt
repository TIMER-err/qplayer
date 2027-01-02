package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The bottom-right "update now" chip, shown once an update has finished downloading.
 * Nothing installs until it is pressed (or the app exits with auto-update on exit enabled).
 */
@Composable
fun UpdateReadyButton(bridge: PlayerBridge, version: String, modifier: Modifier = Modifier) {
    val colors = Ui.colors
    val shape = RoundedCornerShape(22.dp)
    val source = remember { MutableInteractionSource() }
    Row(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(colors.accent)
            .border(1.dp, colors.hairline, shape)
            .semantics { role = Role.Button }
            .rippleGestures(source, onClick = { bridge.system.installStagedUpdate() })
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph("system_update", size = 20.dp, color = colors.onAccent)
        BasicText(
            text = if (version.isEmpty()) bridge.text("update.now")
            else bridge.text("update.ready.button", version),
            style = uiText(Ui.textCallout, color = colors.onAccent),
            maxLines = 1,
            softWrap = false,
        )
    }
}

package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.GlyphIconButton

internal const val KeepAwakeKey = "keepScreenOnPlayerPage"

@Composable
internal fun KeepAwakeButton(
    bridge: PlayerBridge,
    awake: Boolean,
    foreground: Color,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onChanged: (Boolean) -> Unit = {},
    enabled: Boolean = true,
) {
    val label = bridge.text("settings.keepScreenOn.title")
    Box(modifier) {
        GlyphIconButton(
            icon = "light_mode",
            enabled = enabled,
            onClick = {
                val next = !awake
                bridge.settings.setValue(KeepAwakeKey, next)
                onChanged(next)
            },
            modifier = Modifier.semantics {
                contentDescription = label
                toggleableState = ToggleableState(awake)
            },
            contentColor = if (awake) activeColor else foreground,
        )
        if (awake) {
            Spacer(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                    .size(3.dp).background(activeColor, CircleShape),
            )
        }
    }
}

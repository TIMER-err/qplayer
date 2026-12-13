package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import dev.t1m3.qplayer.app.player.LyricQueuePanel

/**
 * The play queue drawer/sheet (`QueueSheet.qml`), unified with the lyric overlay's queue and
 * comments panels: docked right drawer in landscape and floating bottom sheet in portrait.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun QueueSheet(
    host: PageHost,
    open: Boolean,
    contentLeft: Dp,
    topInset: Dp,
    rightInset: Dp,
    bottomInset: Dp,
    onDismissRequest: () -> Unit,
) {
    var mounted by remember { mutableStateOf(false) }
    var sheetOpen by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) {
            if (!mounted) {
                mounted = true
                // Yield one frame with open = false so LyricQueuePanel plays its enter transition.
                withFrameNanos { }
            }
            sheetOpen = true
        } else {
            sheetOpen = false
        }
    }
    if (!mounted) return

    LyricQueuePanel(
        bridge = host.bridge,
        open = sheetOpen,
        topPad = topInset,
        bottomInset = bottomInset,
        onDismiss = onDismissRequest,
        modifier = Modifier.fillMaxSize(),
    )
}

package dev.t1m3.qplayer.app.shell

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Safe-area insets the shell lays out against, relative to the composable it fills
 * (`settings.leftInset/topInset/rightInset/bottomInset` in `Main.qml`). Android passes
 * the system bars and cutout; desktop passes the title bar strip while the host's
 * title bar is hidden over the content.
 */
@Immutable
data class ShellInsets(
    val left: Dp = 0.dp,
    val top: Dp = 0.dp,
    val right: Dp = 0.dp,
    val bottom: Dp = 0.dp,
    val cornerRadius: Dp = 0.dp,
)

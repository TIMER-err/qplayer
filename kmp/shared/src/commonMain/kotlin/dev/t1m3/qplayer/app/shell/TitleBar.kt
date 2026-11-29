package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.HostWindowState
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.resources.Res
import dev.t1m3.qplayer.app.resources.app_title_icon
import org.jetbrains.compose.resources.painterResource

/** The desktop title bar strip (`DesktopWindow.TITLE_BAR_HEIGHT`). */
val TitleBarHeight: Dp = 40.dp

/**
 * `TitleBar.visible` in `Main.qml`: the custom bar shows unless the window is
 * fullscreen or the lyric page / Tempera is (even partly) on screen, so their own
 * controls sit flush at the top.
 */
fun titleBarVisible(hostWindow: HostWindowState, lyrics: LyricsState, motion: LyricMotion): Boolean =
    hostWindow.available && !hostWindow.fullscreen && motion.slide <= 0.001f &&
        !lyrics.temperaOpen && !motion.temperaVisible

/**
 * The content of the desktop caption (`TitleBar.qml`): the 18 dp app icon and
 * "QPlayer", dimmed while the window is unfocused. The host draws it inside its
 * window title bar, whose background is `Ui.background`, and supplies the caption
 * buttons itself.
 */
@Composable
fun TitleBarContent(focused: Boolean, modifier: Modifier = Modifier) {
    val colors = Ui.colors
    Row(modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(Res.drawable.app_title_icon),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            text = "QPlayer",
            style = uiText(
                Ui.textCaption,
                bold = true,
                color = if (focused) colors.textSecondary else colors.textTertiary,
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
}

package dev.t1m3.qplayer.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/** `View.keepScreenOn` is the window's FLAG_KEEP_SCREEN_ON while the view is visible. */
@Composable
internal actual fun KeepScreenOn(keep: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, keep) {
        view.keepScreenOn = keep
        onDispose { view.keepScreenOn = false }
    }
}

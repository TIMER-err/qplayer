package dev.t1m3.qplayer.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import platform.UIKit.UIApplication

@Composable
internal actual fun KeepScreenOn(keep: Boolean) {
    DisposableEffect(keep) {
        UIApplication.sharedApplication.idleTimerDisabled = keep
        onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
    }
}

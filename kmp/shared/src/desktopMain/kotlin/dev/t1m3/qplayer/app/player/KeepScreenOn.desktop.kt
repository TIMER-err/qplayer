package dev.t1m3.qplayer.app.player

import androidx.compose.runtime.Composable

/** Desktop has no display timeout tied to the app; the setting does not exist there. */
@Composable
internal actual fun KeepScreenOn(keep: Boolean) = Unit

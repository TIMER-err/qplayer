package dev.t1m3.qplayer.app.player

import androidx.compose.runtime.Composable

/**
 * Holds the display awake while [keep] is true and this composition is on screen
 * (Android `FLAG_KEEP_SCREEN_ON` through the host view, iOS idle timer). Desktop has
 * no display timeout to defeat, so it does nothing there.
 */
@Composable
internal expect fun KeepScreenOn(keep: Boolean)

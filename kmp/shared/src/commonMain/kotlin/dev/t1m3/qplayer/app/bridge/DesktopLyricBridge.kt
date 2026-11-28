package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * The desktop floating-lyrics window (the old `DesktopLyricState`). Colours are ARGB,
 * converted from the state's `#rrggbb` strings.
 *
 * @property mousePassthrough the window is locked and lets clicks through.
 * @property pointerInside the pointer is over the window (drives the chrome fade).
 * @property surfaceColor / outlineColor background fill and stroke.
 * @property primaryColor sung-lyric colour.
 * @property secondaryContainerColor / onSecondaryContainerColor emphasized button container and content.
 * @property onSurfaceVariantColor plain button content.
 */
data class DesktopLyricState(
    val playing: Boolean = false,
    val mousePassthrough: Boolean = false,
    val pointerInside: Boolean = false,
    val surfaceColor: Int = 0xFF28282B.toInt(),
    val outlineColor: Int = 0xFF49454F.toInt(),
    val primaryColor: Int = 0xFFD0BCFF.toInt(),
    val secondaryContainerColor: Int = 0xFF4A4458.toInt(),
    val onSecondaryContainerColor: Int = 0xFFE8DEF8.toInt(),
    val onSurfaceVariantColor: Int = 0xFFCAC4D0.toInt(),
)

interface DesktopLyricBridge {
    val state: StateFlow<DesktopLyricState>

    fun previous()
    fun next()
    fun togglePlayback()
    fun toggleMousePassthrough()

    /** Brings the main window forward. */
    fun openPlayer()
    fun closeDesktopLyric()
}

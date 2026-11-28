package dev.t1m3.qplayer.desktop.kmp.lyric

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import dev.t1m3.qplayer.lyric.skia.DesktopLyricRenderer
import top.yukonga.miuix.kmp.theme.Colors

/**
 * The floating window's Material roles (the old `DesktopLyricPalette`, which read the Monet
 * light/dark schemes of the cover seed whatever the app's `monet` setting): the chrome uses
 * them as they are, the lyric text honours the user's fixed colours.
 *
 * Roles come from miuix' Monet scheme for the seed (a `ThemeController` in Monet mode keyed
 * by the seed, resolved by the caller in composition), read
 * back through miuix' role mapping: surfaceContainerHigh, outlineVariant (`dividerLine`),
 * primary, onSurfaceVariant (`onSurfaceVariantSummary`), secondaryContainer and
 * onSecondaryContainer. miuix maps M3 `secondary` onto nothing, so it is rebuilt on the same
 * tonal palette: tone 80 (dark) / 40 (light) between secondaryContainer (30 / 90) and
 * onSecondaryContainer (90 / 10), interpolated in Oklab, whose lightness tracks tone linearly.
 */
internal class DesktopLyricPalette private constructor(
    val surface: Int,
    val outline: Int,
    val primary: Int,
    val onSurfaceVariant: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val lyricColors: DesktopLyricRenderer.Colors,
) {
    companion object {
        private const val SHADOW = 0xFF000000.toInt()

        fun of(scheme: Colors, dark: Boolean, sungOverride: String, unsungOverride: String): DesktopLyricPalette {
            val secondary = lerp(
                scheme.secondaryContainer,
                scheme.onSecondaryContainer,
                if (dark) (80f - 30f) / (90f - 30f) else (90f - 40f) / (90f - 10f),
            ).toArgb()
            val primary = scheme.primary.toArgb()
            val onSurfaceVariant = scheme.onSurfaceVariantSummary.toArgb()
            return DesktopLyricPalette(
                surface = scheme.surfaceContainerHigh.toArgb(),
                outline = scheme.dividerLine.toArgb(),
                primary = primary,
                onSurfaceVariant = onSurfaceVariant,
                secondaryContainer = scheme.secondaryContainer.toArgb(),
                onSecondaryContainer = scheme.onSecondaryContainer.toArgb(),
                lyricColors = DesktopLyricRenderer.Colors(
                    override(unsungOverride) ?: onSurfaceVariant,
                    override(sungOverride) ?: primary,
                    override(unsungOverride) ?: secondary,
                    SHADOW,
                ),
            )
        }

        /** A stored `#rrggbb` / `#aarrggbb` colour; empty keeps the Monet role, garbage reads as white. */
        private fun override(value: String): Int? {
            val hex = value.trim().removePrefix("#")
            if (hex.isEmpty()) return null
            val parsed = hex.toLongOrNull(16) ?: return 0xFFFFFFFF.toInt()
            return (if (hex.length <= 6) parsed or 0xFF000000L else parsed).toInt()
        }
    }
}

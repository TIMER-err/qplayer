package dev.t1m3.qplayer.android.kmp.playback

import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeTonalSpot

/**
 * The overlay lyric window's Material roles: the tonal-spot Monet scheme of the cover
 * seed, the scheme the QML `StyleManager` gave the old window (and the one miuix builds
 * for the app theme, over the same material-color-utilities).
 */
object OverlayLyricPalette {
    const val SURFACE = 0
    const val OUTLINE = 1
    const val PRIMARY = 2
    const val ON_SURFACE_VARIANT = 3
    const val SECONDARY = 4
    const val SHADOW = 5

    /** Seed while no cover has been analysed (Material baseline purple), as the app theme uses. */
    private const val DEFAULT_SEED = 0xFF6750A4.toInt()

    /**
     * Roles indexed by [SURFACE] .. [SHADOW] (surfaceContainerHigh, outlineVariant, primary,
     * onSurfaceVariant, secondary, shadow) for the core's `#rrggbb` [seedHex] (empty: default).
     */
    @JvmStatic
    fun roles(seedHex: String?, dark: Boolean): IntArray {
        val scheme = SchemeTonalSpot(
            Hct.fromInt(parseSeed(seedHex)),
            dark,
            contrastLevel = 0.0,
            specVersion = ColorSpec.SpecVersion.SPEC_2021,
        )
        return intArrayOf(
            scheme.surfaceContainerHigh,
            scheme.outlineVariant,
            scheme.primary,
            scheme.onSurfaceVariant,
            scheme.secondary,
            scheme.shadow,
        )
    }

    private fun parseSeed(hex: String?): Int {
        if (hex == null || hex.length != 7 || hex[0] != '#') return DEFAULT_SEED
        return hex.substring(1).toIntOrNull(16)?.let { 0xFF000000.toInt() or it } ?: DEFAULT_SEED
    }
}

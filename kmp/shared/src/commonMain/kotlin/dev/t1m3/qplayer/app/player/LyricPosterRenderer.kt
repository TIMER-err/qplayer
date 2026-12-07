package dev.t1m3.qplayer.app.player

/**
 * Renders a shareable lyric poster card as PNG bytes.
 *
 * @param title track title
 * @param artist track artist
 * @param lines selected lyric rows as `(mainText, translation)` pairs (1..6 recommended)
 * @param coverBytes optional encoded cover artwork bytes
 * @param seedArgb accent/theme ARGB color derived from the track or UI palette
 * @param dark true for dark poster card, false for light poster card
 * @return encoded PNG bytes, or null if rendering fails
 */
expect fun renderLyricPosterPng(
    title: String,
    artist: String,
    lines: List<Pair<String, String>>,
    coverBytes: ByteArray?,
    seedArgb: Int,
    dark: Boolean,
): ByteArray?

/** Shared color palette for both preview and exported PNG posters. */
internal data class PosterPalette(
    val bgTop: Int,
    val bgBottom: Int,
    val cardBorder: Int,
    val accent: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val divider: Int,
    val coverPlaceholder: Int,
)

internal fun posterPalette(seedArgb: Int, dark: Boolean): PosterPalette {
    val sr = (seedArgb ushr 16) and 0xFF
    val sg = (seedArgb ushr 8) and 0xFF
    val sb = seedArgb and 0xFF
    return if (dark) {
        PosterPalette(
            bgTop = blendArgb(0xFF14161B.toInt(), sr, sg, sb, 0.24f),
            bgBottom = blendArgb(0xFF0C0E12.toInt(), sr, sg, sb, 0.12f),
            cardBorder = 0x22FFFFFF,
            accent = blendArgb(0xFFFFFFFF.toInt(), sr, sg, sb, 0.45f),
            textPrimary = 0xF5FFFFFF.toInt(),
            textSecondary = 0xB8FFFFFF.toInt(),
            textMuted = 0x70FFFFFF,
            divider = 0x1FFFFFFF,
            coverPlaceholder = 0x24FFFFFF,
        )
    } else {
        PosterPalette(
            bgTop = blendArgb(0xFFFAF9F6.toInt(), sr, sg, sb, 0.14f),
            bgBottom = blendArgb(0xFFF0EFEA.toInt(), sr, sg, sb, 0.08f),
            cardBorder = 0x1A000000,
            accent = blendArgb(0xFF1D1F24.toInt(), sr, sg, sb, 0.55f),
            textPrimary = 0xEB14161B.toInt(),
            textSecondary = 0xA614161B.toInt(),
            textMuted = 0x6614161B,
            divider = 0x18000000,
            coverPlaceholder = 0x14000000,
        )
    }
}

private fun blendArgb(base: Int, sr: Int, sg: Int, sb: Int, ratio: Float): Int {
    val br = (base ushr 16) and 0xFF
    val bg = (base ushr 8) and 0xFF
    val bb = base and 0xFF
    val inv = 1f - ratio
    val r = (br * inv + sr * ratio).toInt().coerceIn(0, 255)
    val g = (bg * inv + sg * ratio).toInt().coerceIn(0, 255)
    val b = (bb * inv + sb * ratio).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

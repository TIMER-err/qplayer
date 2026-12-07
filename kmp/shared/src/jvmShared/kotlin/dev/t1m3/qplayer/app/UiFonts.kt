package dev.t1m3.qplayer.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.t1m3.qplayer.lyric.LyricFontHost
import dev.t1m3.qplayer.resources.BundledFonts
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The UI text face, PingFang SC as the QML UI drew it: Regular for body text and
 * Medium for `Ui.weightBold` (the QML's DemiBold). The platform default stands in
 * while the faces are extracted on first launch.
 *
 * @param font the host's file-backed `Font` factory (desktop and Android each have one)
 */
@Composable
fun rememberUiFontFamily(font: (File, FontWeight) -> Font): FontFamily {
    val cached = remember {
        val regular = BundledFonts.cachedFile(BundledFonts.Weight.REGULAR)?.toFile()
        val medium = BundledFonts.cachedFile(BundledFonts.Weight.MEDIUM)?.toFile()
        if (regular != null && medium != null) {
            try {
                FontFamily(
                    font(regular, FontWeight.Normal),
                    font(medium, FontWeight.SemiBold),
                )
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }
    if (cached != null) return cached
    val family by produceState<FontFamily>(FontFamily.Default) {
        value = withContext(Dispatchers.IO) {
            try {
                FontFamily(
                    font(BundledFonts.file(BundledFonts.Weight.REGULAR).toFile(), FontWeight.Normal),
                    font(BundledFonts.file(BundledFonts.Weight.MEDIUM).toFile(), FontWeight.SemiBold),
                )
            } catch (e: Exception) {
                Logger.warn("ui font unavailable: {}", e)
                FontFamily.Default
            }
        }
    }
    return family
}

val LocalLyricFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

internal fun lyricFontWeight(index: Int): FontWeight = when (index) {
    0 -> FontWeight.Thin
    1 -> FontWeight.Light
    3 -> FontWeight.Medium
    else -> FontWeight.Normal
}

/** Prepare the selected face while the lyric page is closed, not on its first draw. */
@Composable
fun rememberLyricFontFamily(
    selection: String,
    weightIndex: Int,
    revision: Any? = null,
    custom: (String, FontWeight) -> FontFamily?,
    font: (File, FontWeight) -> Font,
): FontFamily {
    val family by produceState<FontFamily>(FontFamily.Default, selection, weightIndex, revision) {
        value = withContext(Dispatchers.IO) {
            val index = weightIndex.coerceIn(0, 3)
            val weight = lyricFontWeight(index)
            try {
                val selected = when (selection) {
                    "", LyricFontHost.BUNDLED -> null
                    LyricFontHost.SYSTEM -> FontFamily.Default
                    else -> custom(selection, weight)
                }
                selected ?: FontFamily(font(BundledFonts.file(BundledFonts.Weight.entries[index]).toFile(), weight))
            } catch (e: Exception) {
                Logger.warn("lyric font unavailable: {}", e)
                FontFamily.Default
            }
        }
    }
    return family
}

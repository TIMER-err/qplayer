package dev.t1m3.qplayer.android.kmp.fonts

import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.t1m3.qplayer.lyric.LyricFontHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The core's font seam on Android, over [AndroidFontIndex] (installed families) and
 * [ImportedFonts] (files the user imported), looked up in that order as the Skija host
 * registered them with `Fonts.addFileIndex`.
 *
 * Android draws no lyrics with Skia any more, so the selection drives the UI face
 * instead, as it drove the QML text before: [selection] and [revision] feed
 * [uiFontFamily] in the activity. Settings call in on the bridge owner thread.
 */
object AndroidLyricFontHost : LyricFontHost {

    private val imported = ImportedFonts()
    private val selectionState = MutableStateFlow("")
    private val revisionState = MutableStateFlow(0)

    /** The font selection: a family, [LyricFontHost.SYSTEM], [LyricFontHost.BUNDLED] or "" (bundled). */
    val selection: StateFlow<String> = selectionState.asStateFlow()

    /** Bumped whenever the files behind the families change (index scan finished, font imported). */
    val revision: StateFlow<Int> = revisionState.asStateFlow()

    /**
     * Starts the installed-font scan; [onFamiliesChanged] runs on the scan thread once the
     * picker's list should be republished (`SettingsCore.refreshFontFamilies`).
     */
    fun startIndex(onFamiliesChanged: () -> Unit) {
        AndroidFontIndex.instance().scanAsync {
            revisionState.update { it + 1 }
            onFamiliesChanged()
        }
    }

    override fun setSelection(selection: String?) {
        selectionState.value = selection.orEmpty()
    }

    /** The UI resolves the selected family from the index; make sure its scan is running. */
    override fun warmupFromConfig() {
        AndroidFontIndex.instance().scanAsync(null)
    }

    override fun reloadFileIndex() {
        imported.reload()
        revisionState.update { it + 1 }
    }

    override fun importFont(bytes: ByteArray?, filename: String?): String? = imported.importFont(bytes, filename)

    override fun listFamilies(): Array<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (family in AndroidFontIndex.instance().families() + imported.families()) {
            if (seen.add(family.lowercase())) out += family
        }
        return out.toTypedArray()
    }

    /**
     * The UI face for [selection]: null for the bundled face ("" or [LyricFontHost.BUNDLED],
     * or a family whose files are unknown), the platform default for [LyricFontHost.SYSTEM],
     * otherwise the family's faces nearest Regular and SemiBold.
     */
    fun uiFontFamily(selection: String): FontFamily? {
        if (selection.isEmpty() || selection == LyricFontHost.BUNDLED) return null
        if (selection == LyricFontHost.SYSTEM) return FontFamily.Default
        val regular = file(selection, 400) ?: return null
        val semiBold = file(selection, 600) ?: regular
        return FontFamily(Font(regular, FontWeight.Normal), Font(semiBold, FontWeight.SemiBold))
    }

    fun lyricFontFamily(selection: String, weight: FontWeight): FontFamily? =
        file(selection, weight.weight)?.let { FontFamily(Font(it, weight)) }

    /** Tempera's ordinary-weight labels follow the Android font selection. */
    fun temperaTypeface(): Typeface {
        val family = selection.value
        if (family.isNotEmpty() && family != LyricFontHost.BUNDLED && family != LyricFontHost.SYSTEM) {
            file(family, 500)?.let {
                Typeface.Builder(it).setFallback("sans-serif-medium").build()?.let { face -> return face }
            }
        }
        return Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun file(family: String, weight: Int) =
        AndroidFontIndex.instance().file(family, weight) ?: imported.file(family, weight)
}

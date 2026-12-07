package dev.t1m3.qplayer.android.kmp.fonts

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.t1m3.qplayer.lyric.LyricFontHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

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
    @Volatile private var cachePrefs: SharedPreferences? = null
    @Volatile private var familiesChangedCallback: (() -> Unit)? = null
    @Volatile private var indexPostProcessed = false

    fun init(context: Context) {
        if (cachePrefs == null) {
            cachePrefs = context.applicationContext.getSharedPreferences("qplayer.font_cache", Context.MODE_PRIVATE)
        }
    }

    /** The font selection: a family, [LyricFontHost.SYSTEM], [LyricFontHost.BUNDLED] or "" (bundled). */
    val selection: StateFlow<String> = selectionState.asStateFlow()

    /** Bumped whenever the files behind the families change (index scan finished, font imported). */
    val revision: StateFlow<Int> = revisionState.asStateFlow()

    /**
     * Starts the installed-font scan; [onFamiliesChanged] runs on the scan thread once the
     * picker's list should be republished (`SettingsCore.refreshFontFamilies`).
     */
    fun startIndex(onFamiliesChanged: () -> Unit) {
        familiesChangedCallback = onFamiliesChanged
        if (AndroidFontIndex.instance().isReady() && indexPostProcessed) {
            onFamiliesChanged()
            return
        }
        AndroidFontIndex.instance().scanAsync {
            completeIndexScan()
        }
    }

    private fun completeIndexScan() {
        val active = selectionState.value
        val before400 = cachedFile(active, 400)?.absolutePath
        val before600 = cachedFile(active, 600)?.absolutePath
        imported.reload()
        indexPostProcessed = true
        val custom = active.isNotEmpty() && active != LyricFontHost.BUNDLED && active != LyricFontHost.SYSTEM
        val after400 = if (custom) file(active, 400)?.absolutePath else null
        val after600 = if (custom) file(active, 600)?.absolutePath else null
        if (custom && (after400 != before400 || after600 != before600)) {
            revisionState.update { it + 1 }
        }
        familiesChangedCallback?.invoke()
    }

    override fun setSelection(selection: String?) {
        selectionState.value = selection.orEmpty()
    }

    /** Only trigger an immediate pre-first-frame scan on a cache miss for a custom family. */
    override fun warmupFromConfig() {
        val active = selectionState.value
        val custom = active.isNotEmpty() && active != LyricFontHost.BUNDLED && active != LyricFontHost.SYSTEM
        if (custom && cachedFile(active, 400) == null) {
            AndroidFontIndex.instance().scanAsync { completeIndexScan() }
        }
    }

    override fun reloadFileIndex() {
        imported.reload()
        revisionState.update { it + 1 }
    }

    override fun importFont(bytes: ByteArray?, filename: String?): String? = imported.importFont(bytes, filename)

    override fun listFamilies(): Array<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (family in AndroidFontIndex.instance().families() + imported.familiesIfLoaded()) {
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

    private fun cachedFile(family: String, weight: Int): File? {
        val path = cachePrefs?.getString("$family|$weight", null) ?: return null
        val file = File(path)
        return if (file.isFile) file else null
    }

    private fun cacheFile(family: String, weight: Int, file: File) {
        val prefs = cachePrefs ?: return
        val key = "$family|$weight"
        val path = file.absolutePath
        if (prefs.getString(key, null) == path) return
        prefs.edit().putString(key, path).apply()
    }

    private fun file(family: String, weight: Int): File? {
        val resolved = AndroidFontIndex.instance().file(family, weight)
            ?: cachedFile(family, weight)
            ?: imported.file(family, weight)
        if (resolved != null) cacheFile(family, weight, resolved)
        return resolved
    }
}

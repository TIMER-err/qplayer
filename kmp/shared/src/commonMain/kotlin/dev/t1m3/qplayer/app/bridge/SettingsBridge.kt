package dev.t1m3.qplayer.app.bridge

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlinx.coroutines.flow.StateFlow

/** The settings-page values the theme follows. */
enum class DarkMode { System, Light, Dark }

/**
 * @property darkMode from the `darkMode` setting.
 * @property monet derive the palette from [seedArgb] (Material You / Monet); the `monet` setting.
 * @property seedArgb seed colour from the current cover (`coverSeed`), or null when there is none yet.
 */
@Immutable
data class Appearance(
    val darkMode: DarkMode = DarkMode.System,
    val monet: Boolean = true,
    val seedArgb: Int? = null,
)

/**
 * The font picker dialog.
 *
 * @property open `fontPickerOpen`.
 * @property target "" for the app font, else the desktop-lyric font key (`fontPickerTarget`).
 * @property currentFamily `fontFamilyFor(target)`: "" (bundled / follow main), "bundled", "system" or a family.
 */
@Immutable
data class FontPickerState(
    val open: Boolean = false,
    val target: String = "",
    val currentFamily: String = "",
)

/**
 * Settings catalog and current values.
 *
 * @property categories tab ids (`categories()`).
 * @property groups cards per category (`groups(category)` for every id in [categories]).
 * @property values every key the core has (`value(key)` for each), so any row reads any key
 *   reactively. A key is absent when this build lacks the setting (`has(key)` is false).
 * @property infos `info(provider)` for every action-row provider in [groups].
 * @property fontPicker the font picker dialog.
 * @property colorPickerKey key of the colour row whose picker is open, "" when none (`colorPickerKey`).
 * @property availableFontFamilies installed families (`availableFontFamilies`).
 * @property appVolume persisted app volume 0..100 (`appVolume`).
 * @property resolvedDark the app is dark after resolving `darkMode = System` (`resolvedDark`).
 * @property appearance what the theme follows.
 */
@Immutable
data class SettingsState(
    val categories: List<String> = emptyList(),
    val groups: Map<String, List<SettingGroup>> = emptyMap(),
    val values: Map<String, SettingValue> = emptyMap(),
    val infos: Map<String, String> = emptyMap(),
    val fontPicker: FontPickerState = FontPickerState(),
    val colorPickerKey: String = "",
    val availableFontFamilies: List<String> = emptyList(),
    val appVolume: Int = 80,
    val resolvedDark: Boolean = false,
    val appearance: Appearance = Appearance(),
    val fontSelection: String = "",
) {
    /** `settings.has(key)`. */
    fun has(key: String): Boolean = key in values

    /** `settings.value(key) === true`. */
    fun bool(key: String): Boolean = (values[key] as? SettingValue.Bool)?.value == true

    /** An integer setting, or [default] when absent. */
    fun int(key: String, default: Int = 0): Int = (values[key] as? SettingValue.Integer)?.value ?: default

    /** A string setting, or "" when absent. */
    fun string(key: String): String = (values[key] as? SettingValue.Text)?.value.orEmpty()
}

enum class SettingsTransferState { Idle, Busy, PasswordRequired, IncorrectPassword }

interface SettingsBridge {
    val state: StateFlow<SettingsState>

    val transferState: StateFlow<SettingsTransferState>
    val maxTransferPasswordLength: Int
    /** Password arrays are consumed and cleared by the bridge. Empty means plaintext export. */
    fun exportSettings(password: CharArray)
    fun importSettings()
    fun unlockSettings(password: CharArray)
    fun cancelSettingsImport()

    /** Writes a setting; the core clamps, persists and applies it. */
    fun setValue(key: String, value: Boolean)
    fun setValue(key: String, value: Int)
    fun setValue(key: String, value: String)

    /** Stepper -/+ ([direction] is -1 or 1), clamped by the core. */
    fun bump(key: String, direction: Int)

    /** Runs an action row's handler. */
    fun invoke(action: String)

    /** Opens the host directory chooser for a path row. */
    fun pickDirectory(key: String)

    fun openFontImport()
    fun setFontSelectionFor(key: String, family: String)

    /** `fontPickerOpen = false`. */
    fun closeFontPicker()
    fun openColorPicker(key: String)

    /** `colorPickerKey = ""`. */
    fun closeColorPicker()

    /** Persists the app volume (0..100) and applies it. */
    fun setAppVolume(percent: Int)

    /** Tells the core the OS theme, which `darkMode = System` resolves against. */
    fun setSystemDark(dark: Boolean)
}

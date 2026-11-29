package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.Appearance
import dev.t1m3.qplayer.app.bridge.DarkMode
import dev.t1m3.qplayer.app.bridge.FontPickerState
import dev.t1m3.qplayer.app.bridge.SettingGroup
import dev.t1m3.qplayer.app.bridge.SettingValue
import dev.t1m3.qplayer.app.bridge.SettingsBridge
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.settings.SettingsCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [SettingsBridge] over [dev.t1m3.qplayer.settings.SettingsCore]: the catalog, every value,
 * the live texts of action rows, the font and colour pickers and the theme inputs.
 *
 * @param platform the platform the core loaded its rows for; selects the keys and providers
 */
internal class ControllerSettingsBridge(
    private val core: ControllerBridge,
    private val platform: String,
) : SettingsBridge {
    private val c = core.controller
    private val sc = core.settingsCore
    private val mutable = MutableStateFlow(SettingsState())
    override val state: StateFlow<SettingsState> = mutable.asStateFlow()
    private val fontFamilies = ListMapper<String, String> { it }

    // Owner thread only. The catalog is fixed once SettingsCore has loaded, which the
    // owner does before its first publish.
    private var catalogLoaded = false
    private var categories: List<String> = emptyList()
    private var groups: Map<String, List<SettingGroup>> = emptyMap()
    private var keys: Array<String> = emptyArray()
    private var rawValues: Array<Any?> = emptyArray()
    private var values: Map<String, SettingValue> = emptyMap()
    private var providers: Array<String> = emptyArray()
    private var infoTexts: Array<String> = emptyArray()
    private var infos: Map<String, String> = emptyMap()

    /** Owner thread, under the controller lock. */
    fun publish() {
        if (!catalogLoaded) loadCatalog()
        refreshValues()
        refreshInfos()
        val target = sc.fontPickerTarget.peek().orEmpty()
        mutable.value = SettingsState(
            categories = categories,
            groups = groups,
            values = values,
            infos = infos,
            fontPicker = FontPickerState(
                open = sc.fontPickerOpen.peek() == true,
                target = target,
                currentFamily = sc.fontFamilyFor(target).orEmpty(),
            ),
            colorPickerKey = sc.colorPickerKey.peek().orEmpty(),
            availableFontFamilies = fontFamilies.map(sc.availableFontFamilies.peek()),
            appVolume = sc.appVolume.peek() ?: 80,
            resolvedDark = sc.resolvedDark.peek() == true,
            fontSelection = sc.fontSelection(),
            appearance = Appearance(
                darkMode = when (sc.intOf("darkMode")) {
                    SettingsCatalog.MODE_LIGHT -> DarkMode.Light
                    SettingsCatalog.MODE_DARK -> DarkMode.Dark
                    else -> DarkMode.System
                },
                monet = sc.bool("monet"),
                seedArgb = parseRgb(c.coverSeed.peek()),
            ),
        )
    }

    private fun loadCatalog() {
        catalogLoaded = true
        categories = sc.categories().toList()
        groups = categories.associateWith { category -> sc.groups(category).mapNotNull { it?.toItem() } }
        val specs = SettingsCatalog.specs().filter { it.appliesTo(platform) }
        keys = specs.map { it.key }.filter { sc.has(it) }.distinct().toTypedArray()
        rawValues = arrayOfNulls(keys.size)
        providers = specs.mapNotNull { it.provider?.takeIf(String::isNotEmpty) }.distinct().toTypedArray()
        infoTexts = Array(providers.size) { "" }
    }

    /** Rebuilds [values] only when some stored value changed. */
    private fun refreshValues() {
        var changed = false
        for (i in keys.indices) {
            val raw = sc.value(keys[i])
            if (raw != rawValues[i]) {
                rawValues[i] = raw
                changed = true
            }
        }
        if (!changed && values.isNotEmpty()) return
        val next = LinkedHashMap<String, SettingValue>(keys.size * 2)
        for (i in keys.indices) settingValueOf(rawValues[i])?.let { next[keys[i]] = it }
        values = next
    }

    /** Re-reads every provider's live text (they follow fonts, cache size, language, ...). */
    private fun refreshInfos() {
        var changed = false
        for (i in providers.indices) {
            val text = sc.info(providers[i]).orEmpty()
            if (text != infoTexts[i]) {
                infoTexts[i] = text
                changed = true
            }
        }
        if (!changed && infos.size == providers.size) return
        infos = providers.indices.associate { providers[it] to infoTexts[it] }
    }

    override fun setValue(key: String, value: Boolean) = core.act { sc.setValue(key, value) }
    override fun setValue(key: String, value: Int) = core.act { sc.setValue(key, value) }
    override fun setValue(key: String, value: String) = core.act { sc.setValue(key, value) }
    override fun bump(key: String, direction: Int) = core.act { sc.bump(key, direction) }
    override fun invoke(action: String) = core.act { sc.invoke(action) }
    override fun pickDirectory(key: String) = core.act { sc.pickDirectory(key) }
    override fun openFontImport() = core.act { sc.openFontImport() }
    override fun setFontSelectionFor(key: String, family: String) = core.act { sc.setFontSelectionFor(key, family) }
    override fun closeFontPicker() = core.act { sc.fontPickerOpen.set(false) }
    override fun openColorPicker(key: String) = core.act { sc.openColorPicker(key) }
    override fun closeColorPicker() = core.act { sc.colorPickerKey.set("") }
    override fun setAppVolume(percent: Int) = core.act { sc.setAppVolume(percent) }
    override fun setSystemDark(dark: Boolean) = core.act { sc.setSystemDark(dark) }
}

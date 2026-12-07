package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.Appearance
import dev.t1m3.qplayer.app.bridge.DarkMode
import dev.t1m3.qplayer.app.bridge.FontPickerState
import dev.t1m3.qplayer.app.bridge.SettingGroup
import dev.t1m3.qplayer.app.bridge.SettingValue
import dev.t1m3.qplayer.app.bridge.SettingsBridge
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.bridge.SettingsTransferState
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsStore
import dev.t1m3.qplayer.settings.SettingsTransfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * [SettingsBridge] over [dev.t1m3.qplayer.settings.SettingsCore]: the catalog, every value,
 * the live texts of action rows, the font and colour pickers and the theme inputs.
 *
 * @param platform the platform the core loaded its rows for; selects the keys and providers
 */
internal class ControllerSettingsBridge(
    private val core: ControllerBridge,
    private val store: SettingsStore,
    private val platform: String,
    private val host: HostServices,
    private val scope: CoroutineScope,
) : SettingsBridge {
    private val c = core.controller
    private val sc = core.settingsCore
    private var lastKnownSeedHex: String = store.getString(LAST_COVER_SEED_KEY, "").orEmpty()
    private val mutable = MutableStateFlow(SettingsState())
    override val state: StateFlow<SettingsState> = mutable.asStateFlow()
    private val transfer = MutableStateFlow(SettingsTransferState.Idle)
    override val transferState: StateFlow<SettingsTransferState> = transfer.asStateFlow()
    override val maxTransferPasswordLength: Int get() = SettingsTransfer.MAX_PASSWORD_LENGTH
    private var lockedDocument: SettingsTransfer.Document? = null // Owner thread only.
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
        val liveHex = c.coverSeed.peek().orEmpty()
        if (liveHex.isNotEmpty() && liveHex != lastKnownSeedHex) {
            lastKnownSeedHex = liveHex
            store.putString(LAST_COVER_SEED_KEY, liveHex)
        }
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
                seedArgb = parseRgb(liveHex.ifEmpty { lastKnownSeedHex }),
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

    override fun exportSettings(password: CharArray) {
        scope.launch {
            if (transfer.value != SettingsTransferState.Idle) return@launch
            runTransfer {
                val values = core.query { SettingsTransfer.snapshot(sc) }
                // Destroy the password before opening the file dialog.
                val bytes = try {
                    withContext(Dispatchers.Default) { SettingsTransfer.encode(values, password) }
                } finally {
                    password.fill('\u0000')
                }
                val write = host.pickSettingsExport("qplayer-settings.json").await() ?: return@runTransfer
                withContext(Dispatchers.IO) { write(bytes) }
                toast("exported")
            }
        }.invokeOnCompletion { password.fill('\u0000') }
    }

    override fun importSettings() {
        scope.launch {
            if (transfer.value != SettingsTransferState.Idle) return@launch
            runTransfer {
                val open = host.pickSettingsImport().await() ?: return@runTransfer
                val document = withContext(Dispatchers.IO) { open().use(SettingsTransfer::read) }
                if (document.encrypted()) {
                    lockedDocument = document
                    transfer.value = SettingsTransferState.PasswordRequired
                } else {
                    applyBackup(document.unlock(CharArray(0)))
                }
            }
        }
    }

    override fun unlockSettings(password: CharArray) {
        scope.launch {
            val document = lockedDocument ?: return@launch
            if (transfer.value == SettingsTransferState.Busy) return@launch
            runTransfer {
                val values = try {
                    withContext(Dispatchers.Default) { document.unlock(password) }
                } finally {
                    password.fill('\u0000')
                }
                lockedDocument = null
                applyBackup(values)
            }
        }.invokeOnCompletion { password.fill('\u0000') }
    }

    override fun cancelSettingsImport() {
        scope.launch {
            if (transfer.value != SettingsTransferState.Busy) {
                lockedDocument = null
                transfer.value = SettingsTransferState.Idle
            }
        }
    }

    private suspend fun runTransfer(block: suspend () -> Unit) {
        transfer.value = SettingsTransferState.Busy
        try {
            block()
        } catch (_: SettingsTransfer.IncorrectPassword) {
            if (lockedDocument == null) toast("ioError")
            else transfer.value = SettingsTransferState.IncorrectPassword
        } catch (_: SettingsTransfer.InvalidDocument) {
            toast("invalid")
        } catch (_: IOException) {
            toast("ioError")
        } catch (_: GeneralSecurityException) {
            toast("ioError")
        } catch (_: SecurityException) {
            toast("ioError")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            toast("ioError")
        } finally {
            if (transfer.value == SettingsTransferState.Busy) {
                lockedDocument = null
                transfer.value = SettingsTransferState.Idle
            }
        }
    }

    private suspend fun applyBackup(values: SettingsTransfer.Values) {
        core.query { sc.applyTransfer(values) }
        toast("imported")
    }

    private fun toast(key: String) = core.act { c.toast.set(core.text("settings.transfer.$key")) }

    private companion object {
        const val LAST_COVER_SEED_KEY = "_lastCoverSeed"
    }
}

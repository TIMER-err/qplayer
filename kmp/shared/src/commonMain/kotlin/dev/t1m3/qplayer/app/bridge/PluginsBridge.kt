package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * The plugin install confirmation (`pendingPlugin*`), shown on [promptRevision]
 * (`pluginInstallPromptRevision`).
 */
data class PendingPluginInstall(
    val name: String = "",
    val id: String = "",
    val version: String = "",
    val permissions: String = "",
    val trusted: Boolean = false,
    val promptRevision: Long = 0L,
)

/** The plugin removal confirmation: `pendingPluginRemovalName`, shown on `pluginRemovalPromptRevision`. */
data class PendingPluginRemoval(
    val name: String = "",
    val promptRevision: Long = 0L,
)

/** A catalog update for an installed plugin (`pluginUpdate*`). */
data class PluginUpdate(
    val available: Boolean = false,
    val id: String = "",
    val name: String = "",
    val version: String = "",
    val installedVersion: String = "",
)

/**
 * A plugin-described dialog (`pluginDialog*`).
 *
 * @property json the body: an object with `title`, `icon`, `refreshMs` and `body[]` nodes
 *   (`text`, `error`, `input`, `switch`, `button`, `row`, `spacer`); "" until it loads.
 * @property sessionRevision bumped when a new dialog session starts; reset edited fields.
 */
data class PluginDialogState(
    val open: Boolean = false,
    val busy: Boolean = false,
    val sessionRevision: Long = 0L,
    val json: String = "",
    val error: String = "",
    val title: String = "",
)

/**
 * Source plugins: installed rows, the catalog, install/removal prompts, first-run source
 * setup, plugin dialogs and plugin UI contributions.
 *
 * @property plugins `sourcePlugins`.
 * @property installBusy `pluginInstallBusy`.
 * @property catalog / catalogLoading `pluginCatalogEntries` / `pluginCatalogLoading`.
 * @property uiContributions `pluginUiContributions`.
 * @property sourceSetupRequired no source is set up; pages show the setup prompt (`sourceSetupRequired`).
 * @property sourceSetupPending open the setup dialog at startup (`sourceSetupPending`).
 * @property sourceSetupRevision open the setup dialog (`sourceSetupRevision`).
 * @property legacySourceMigrationAvailable `legacySourceMigrationAvailable`.
 */
data class PluginsState(
    val plugins: List<PluginRow> = emptyList(),
    val pendingInstall: PendingPluginInstall = PendingPluginInstall(),
    val installBusy: Boolean = false,
    val pendingRemoval: PendingPluginRemoval = PendingPluginRemoval(),
    val catalog: List<PluginCatalogEntry> = emptyList(),
    val catalogLoading: Boolean = false,
    val uiContributions: List<PluginUiContributionRow> = emptyList(),
    val sourceSetupRequired: Boolean = false,
    val sourceSetupPending: Boolean = false,
    val sourceSetupRevision: Long = 0L,
    val legacySourceMigrationAvailable: Boolean = false,
    val update: PluginUpdate = PluginUpdate(),
    val dialog: PluginDialogState = PluginDialogState(),
)

interface PluginsBridge {
    val state: StateFlow<PluginsState>

    /** @param inputsJson `{inputId: text, switchId: bool, ...}` as JSON */
    fun pluginDialogAction(actionId: String, inputsJson: String)
    fun pluginDialogRefresh()
    fun closePluginDialog()

    fun requestPluginUi(pluginId: String, contributionId: String)

    /** Requests the plugin settings route ([NavigationState.pluginSettingsRevision]). */
    fun requestPluginSettings(pluginId: String)
    fun requestSourceSetup()
    fun dismissSourceSetup()
    fun activateSourcePlugin(pluginId: String)
    fun installCatalogPlugin(pluginId: String)
    fun refreshPluginCatalog()
    fun requestPluginImport()
    fun confirmPendingPluginInstall()
    fun cancelPendingPluginInstall()
    fun requestSourcePluginRemoval(pluginId: String)
    fun confirmSourcePluginRemoval()
    fun cancelSourcePluginRemoval()
    fun setSourcePluginEnabled(pluginId: String, enabled: Boolean)
    fun setPrimarySourcePlugin(pluginId: String)
    fun deferPluginUpdate()
    fun acknowledgePluginUpdate()
}

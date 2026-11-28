package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.PendingPluginInstall
import dev.t1m3.qplayer.app.bridge.PendingPluginRemoval
import dev.t1m3.qplayer.app.bridge.PluginDialogState
import dev.t1m3.qplayer.app.bridge.PluginUpdate
import dev.t1m3.qplayer.app.bridge.PluginsBridge
import dev.t1m3.qplayer.app.bridge.PluginsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import dev.t1m3.qplayer.plugin.PluginCatalogEntry as CorePluginCatalogEntry
import dev.t1m3.qplayer.plugin.PluginRow as CorePluginRow
import dev.t1m3.qplayer.plugin.PluginUiContributionRow as CorePluginUiContributionRow

/** [PluginsBridge] over source plugins, the catalog, prompts, source setup and plugin dialogs. */
internal class ControllerPluginsBridge(private val core: ControllerBridge) : PluginsBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(PluginsState())
    override val state: StateFlow<PluginsState> = mutable.asStateFlow()
    private val plugins = ListMapper(CorePluginRow::toItem)
    private val catalog = ListMapper(CorePluginCatalogEntry::toItem)
    private val contributions = ListMapper(CorePluginUiContributionRow::toItem)

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = PluginsState(
            plugins = plugins.map(c.sourcePlugins.peek()),
            pendingInstall = PendingPluginInstall(
                name = c.pendingPluginName.peek().orEmpty(),
                id = c.pendingPluginId.peek().orEmpty(),
                version = c.pendingPluginVersion.peek().orEmpty(),
                permissions = c.pendingPluginPermissions.peek().orEmpty(),
                trusted = c.pendingPluginTrusted.peek() == true,
                promptRevision = c.pluginInstallPromptRevision.peek() ?: 0L,
            ),
            installBusy = c.pluginInstallBusy.peek() == true,
            pendingRemoval = PendingPluginRemoval(
                name = c.pendingPluginRemovalName.peek().orEmpty(),
                promptRevision = c.pluginRemovalPromptRevision.peek() ?: 0L,
            ),
            catalog = catalog.map(c.pluginCatalogEntries.peek()),
            catalogLoading = c.pluginCatalogLoading.peek() == true,
            uiContributions = contributions.map(c.pluginUiContributions.peek()),
            sourceSetupRequired = c.sourceSetupRequired.peek() == true,
            sourceSetupPending = c.sourceSetupPending.peek() == true,
            sourceSetupRevision = c.sourceSetupRevision.peek() ?: 0L,
            legacySourceMigrationAvailable = c.legacySourceMigrationAvailable.peek() == true,
            update = PluginUpdate(
                available = c.pluginUpdateAvailable.peek() == true,
                id = c.pluginUpdateId.peek().orEmpty(),
                name = c.pluginUpdateName.peek().orEmpty(),
                version = c.pluginUpdateVersion.peek().orEmpty(),
                installedVersion = c.pluginUpdateInstalledVersion.peek().orEmpty(),
            ),
            dialog = PluginDialogState(
                open = c.pluginDialogOpen.peek() == true,
                busy = c.pluginDialogBusy.peek() == true,
                sessionRevision = c.pluginDialogSessionRevision.peek() ?: 0L,
                json = c.pluginDialogJson.peek().orEmpty(),
                error = c.pluginDialogError.peek().orEmpty(),
                title = c.pluginDialogTitle.peek().orEmpty(),
            ),
        )
    }

    override fun pluginDialogAction(actionId: String, inputsJson: String) =
        core.act { c.pluginDialogAction(actionId, inputsJson) }
    override fun pluginDialogRefresh() = core.act { c.pluginDialogRefresh() }
    override fun closePluginDialog() = core.act { c.closePluginDialog() }
    override fun requestPluginUi(pluginId: String, contributionId: String) =
        core.act { c.requestPluginUi(pluginId, contributionId) }
    override fun requestPluginSettings(pluginId: String) = core.act { c.requestPluginSettings(pluginId) }
    override fun requestSourceSetup() = core.act { c.requestSourceSetup() }
    override fun dismissSourceSetup() = core.act { c.dismissSourceSetup() }
    override fun activateSourcePlugin(pluginId: String) = core.act { c.activateSourcePlugin(pluginId) }
    override fun installCatalogPlugin(pluginId: String) = core.act { c.installCatalogPlugin(pluginId) }
    override fun refreshPluginCatalog() = core.act { c.refreshPluginCatalog() }
    override fun requestPluginImport() = core.act { c.requestPluginImport() }
    override fun confirmPendingPluginInstall() = core.act { c.confirmPendingPluginInstall() }
    override fun cancelPendingPluginInstall() = core.act { c.cancelPendingPluginInstall() }
    override fun requestSourcePluginRemoval(pluginId: String) = core.act { c.requestSourcePluginRemoval(pluginId) }
    override fun confirmSourcePluginRemoval() = core.act { c.confirmSourcePluginRemoval() }
    override fun cancelSourcePluginRemoval() = core.act { c.cancelSourcePluginRemoval() }
    override fun setSourcePluginEnabled(pluginId: String, enabled: Boolean) =
        core.act { c.setSourcePluginEnabled(pluginId, enabled) }
    override fun setPrimarySourcePlugin(pluginId: String) = core.act { c.setPrimarySourcePlugin(pluginId) }
    override fun deferPluginUpdate() = core.act { c.deferPluginUpdate() }
    override fun acknowledgePluginUpdate() = core.act { c.acknowledgePluginUpdate() }
}

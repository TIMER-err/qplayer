package dev.t1m3.qplayer.app.dialogs

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PluginCatalogEntry
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.settings.SettingCard
import dev.t1m3.qplayer.app.settings.SettingRowFrame
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * `SourceSetupDialog.qml`: first-run / upgrade source onboarding, opened by [PluginDialogs].
 * Lists the built-in catalog (install or activate each source), a retry row when the
 * catalog failed, and the package import row. "Local only" dismisses the setup; the
 * dialog closes by itself once a source is set up (`!sourceSetupRequired`).
 */
@Composable
internal fun SourceSetupDialog(host: PageHost, show: Boolean, onDismiss: () -> Unit) {
    val bridge = host.bridge
    val plugins by bridge.plugins.state.collectDerived {
        SetupState(it.catalog, it.catalogLoading, it.installBusy, it.legacySourceMigrationAvailable, it.sourceSetupRequired)
    }
    val migrate = plugins.migrate

    OnChange(!plugins.setupRequired) { ready -> if (ready && show) onDismiss() }

    MiuixDialog(
        show = show,
        onDismissRequest = onDismiss,
        title = bridge.text(if (migrate) "source.setup.migrate.title" else "source.setup.title"),
        icon = if (migrate) "move_up" else "extension",
        text = bridge.text(if (migrate) "source.setup.migrate.body" else "source.setup.body"),
        showAcceptButton = false,
        rejectText = bridge.text("source.setup.localOnly"),
        closeOnScrim = false,
        closeOnEscape = false,
        backPriority = BackPriority.Dialog,
        onReject = { bridge.plugins.dismissSourceSetup() },
    ) {
        SettingCard {
            if (plugins.loading) CatalogLoadingRow(bridge)
            plugins.catalog.forEachIndexed { index, entry ->
                Column(Modifier.fillMaxWidth()) {
                    SettingRowFrame(
                        title = entry.name + "  " + entry.version,
                        summary = entry.description,
                        icon = if (entry.installed) "extension" else "download",
                        iconColor = Ui.colors.accent,
                        separator = index > 0 || plugins.loading,
                        clickable = false,
                        bottomPadding = Ui.space2,
                    )
                    MiuixButton(
                        text = bridge.text(
                            when {
                                migrate && entry.installed -> "source.setup.enableMigrate"
                                migrate -> "source.setup.installMigrate"
                                entry.installed -> "source.setup.enablePrimary"
                                else -> "plugin.page.install.button"
                            },
                        ),
                        onClick = {
                            if (entry.installed) {
                                bridge.plugins.activateSourcePlugin(entry.id)
                            } else {
                                bridge.plugins.installCatalogPlugin(entry.id)
                            }
                        },
                        modifier = Modifier.align(Alignment.End).padding(end = Ui.space4),
                        type = if (entry.installed) ButtonType.FilledTonal else ButtonType.Filled,
                        enabled = !plugins.installBusy,
                        cornerRadius = Ui.radiusFull,
                    )
                    Spacer(Modifier.height(Ui.space4))
                }
            }
            if (!plugins.loading && plugins.catalog.isEmpty()) {
                SettingRowFrame(
                    title = bridge.text("source.setup.retry"),
                    summary = bridge.text("source.setup.catalogFailed"),
                    icon = "cloud_off",
                    iconColor = Ui.colors.danger,
                    indicator = "chevron_right",
                    rowEnabled = !plugins.installBusy,
                    onClick = { bridge.plugins.refreshPluginCatalog() },
                )
            }
            SettingRowFrame(
                title = bridge.text("source.setup.import"),
                icon = "upload_file",
                separator = true,
                indicator = "chevron_right",
                rowEnabled = !plugins.installBusy,
                onClick = { bridge.plugins.requestPluginImport() },
            )
        }
    }
}

private data class SetupState(
    val catalog: List<PluginCatalogEntry>,
    val loading: Boolean,
    val installBusy: Boolean,
    val migrate: Boolean,
    val setupRequired: Boolean,
)

/** The 56 dp "loading catalog" row with the accent `sync` glyph spinning backwards. */
@Composable
private fun CatalogLoadingRow(bridge: PlayerBridge) {
    val spin = rememberInfiniteTransition(label = "catalogSync")
    val rotation by spin.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart),
        label = "catalogSyncRotation",
    )
    Row(
        Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(Ui.space4))
        Box(Modifier.graphicsLayer { rotationZ = rotation }) {
            Glyph("sync", color = Ui.colors.accent)
        }
        Spacer(Modifier.width(14.dp))
        BasicText(
            bridge.text("plugin.catalog.loading"),
            Modifier.weight(1f),
            style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(Ui.space4))
    }
}

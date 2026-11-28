package dev.t1m3.qplayer.app.settings

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import kotlin.math.roundToInt

/**
 * The settings route of one plugin (`PluginSettingsPage.qml`): an accent-washed hero
 * (icon tile, name, id · version, trust and role pills, description, permissions) and
 * grouped cards (install, enable + primary source, update, plugin settings surfaces,
 * remove). Unknown plugins show the missing state. The route header's title fades in once
 * the hero name scrolls away. The plugin is the core's `pluginSettingsId`.
 */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun PluginSettingsPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val colors = Ui.colors
    val pluginId by bridge.navigation.state.collectDerived { it.pluginSettingsId }
    val plugins by bridge.plugins.state.collectDerived { it }
    val pluginData = plugins.plugins.firstOrNull { it.id == pluginId }
    val catalogData = plugins.catalog.firstOrNull { it.id == pluginId }
    val contributions = plugins.uiContributions.filter { it.pluginId == pluginId && it.placement == "settings" }
    val displayName = pluginData?.name ?: catalogData?.name ?: bridge.text("plugin.page.fallbackName")
    val known = pluginData != null || catalogData != null
    val installed = pluginData != null
    val pluginEnabled = pluginData?.enabled == true
    val pluginPrimary = pluginData?.primary == true
    val versionText = pluginData?.version ?: catalogData?.version.orEmpty()
    val descriptionText = catalogData?.description.orEmpty()
    val permissionText = pluginData?.let {
        bridge.text("plugin.entry.permissions", it.permissions.ifEmpty { bridge.text("plugin.entry.noPermissions") })
    }.orEmpty()
    val busy = plugins.installBusy

    // The Switch keeps its own state; re-seed it from the host for each plugin.
    var enableChecked by remember(pluginId, pluginEnabled) { mutableStateOf(pluginEnabled) }
    val togglePluginEnabled = {
        if (pluginData != null) {
            enableChecked = !enableChecked
            bridge.plugins.setSourcePluginEnabled(pluginId, enableChecked)
        }
    }

    val scroll = rememberScrollState()
    val density = LocalDensity.current
    var heroHeightPx by remember { mutableIntStateOf(0) }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        val gutter = Ui.gutter(maxWidth)
        val columnWidth = min(Ui.readableMax, max(0.dp, maxWidth - gutter * 2))
        val columnX = (maxWidth - columnWidth) / 2
        val compact = maxWidth < Ui.compactMax
        val tileSize = if (compact) 64.dp else 80.dp
        val heroY = Ui.headerHeight + Ui.space2
        val heroHeight = with(density) { heroHeightPx.toDp() }

        Box(
            Modifier
                .fillMaxSize()
                .verticalScrollBar(scroll, trackPadding = PaddingValues(bottom = host.bottomContentInset)).smoothWheel(scroll).verticalScroll(scroll),
        ) {
            // Accent wash behind the hero, running under the transparent route header.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(heroY + heroHeight + Ui.space8)
                    .background(
                        Brush.verticalGradient(
                            0f to colors.accentAlpha(if (colors.dark) 0.26f else 0.14f),
                            0.7f to colors.accentAlpha(if (colors.dark) 0.06f else 0.03f),
                            1f to colors.surfaceAlpha(0f),
                        ),
                    ),
            )
            Column(Modifier.padding(start = columnX).width(columnWidth)) {
                if (known) {
                    Spacer(Modifier.height(heroY))
                    Column(Modifier.fillMaxWidth().onSizeChanged { heroHeightPx = it.height }) {
                        Row(Modifier.fillMaxWidth()) {
                            Box(
                                Modifier.size(tileSize).background(colors.accentSoft, RoundedCornerShape(Ui.radiusLg)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Glyph("extension", size = (tileSize.value * 0.46f).roundToInt().dp, color = colors.accent)
                            }
                            Spacer(Modifier.width(Ui.space5))
                            Column(
                                Modifier.weight(1f).heightIn(min = tileSize),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                BasicText(
                                    displayName,
                                    style = uiText(if (compact) Ui.textTitle1 else Ui.textDisplay, bold = true, color = colors.textPrimary),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                BasicText(
                                    pluginId + (if (versionText.isNotEmpty()) " · $versionText" else ""),
                                    style = uiText(Ui.textCallout, color = colors.textSecondary),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(Ui.space4))
                        if (installed) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Ui.space2)) {
                                val signed = pluginData?.signed == true
                                Row(
                                    Modifier
                                        .height(28.dp)
                                        .background(if (signed) colors.accentSoft else colors.surfaceSunken, RoundedCornerShape(14.dp))
                                        .padding(horizontal = Ui.space3),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Ui.space1),
                                ) {
                                    Glyph(
                                        if (signed) "verified" else "gpp_maybe",
                                        size = 18.dp,
                                        color = if (signed) colors.accent else colors.danger,
                                    )
                                    BasicText(
                                        bridge.text(if (signed) "plugin.page.signed" else "plugin.page.unsigned"),
                                        style = uiText(Ui.textCaption, bold = true, color = if (signed) colors.accent else colors.textPrimary),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Box(
                                    Modifier
                                        .height(28.dp)
                                        .background(if (pluginPrimary) colors.accent else colors.surfaceSunken, RoundedCornerShape(14.dp))
                                        .padding(horizontal = Ui.space3),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        bridge.text(
                                            when {
                                                pluginPrimary -> "plugin.entry.primary"
                                                pluginEnabled -> "plugin.entry.enabled"
                                                else -> "plugin.entry.disabled"
                                            },
                                        ),
                                        style = uiText(Ui.textCaption, bold = true, color = if (pluginPrimary) colors.onAccent else colors.textSecondary),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        if (descriptionText.isNotEmpty()) {
                            if (installed) Spacer(Modifier.height(Ui.space3))
                            BasicText(descriptionText, Modifier.fillMaxWidth(), style = uiText(Ui.textBody, color = colors.textSecondary))
                        }
                        if (permissionText.isNotEmpty()) {
                            Spacer(Modifier.height(if (descriptionText.isNotEmpty()) Ui.space2 else if (installed) Ui.space3 else 0.dp))
                            BasicText(permissionText, Modifier.fillMaxWidth(), style = uiText(Ui.textCaption, color = colors.textTertiary))
                        }
                    }

                    Spacer(Modifier.height(Ui.space6))
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space4)) {
                        if (!installed && catalogData != null) {
                            SettingCard {
                                val label = bridge.text(if (busy) "plugin.page.install.busy" else "plugin.page.install.button")
                                Box(Modifier.fillMaxWidth()) {
                                    SettingRowFrame(
                                        title = bridge.text("plugin.page.install.title"),
                                        icon = "download",
                                        iconColor = colors.accent,
                                        summary = bridge.text("plugin.page.install.desc"),
                                        clickable = false,
                                        controlWidth = buttonWidth(label, icon = true),
                                    )
                                    MiuixButton(
                                        label,
                                        onClick = { bridge.plugins.installCatalogPlugin(pluginId) },
                                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4),
                                        icon = "download",
                                        type = ButtonType.Filled,
                                        enabled = !busy,
                                        cornerRadius = Ui.radiusFull,
                                    )
                                }
                            }
                        }

                        if (installed) {
                            SettingCard {
                                Box(Modifier.fillMaxWidth()) {
                                    SettingRowFrame(
                                        title = bridge.text("plugin.page.enable.title"),
                                        icon = "power_settings_new",
                                        summary = bridge.text(if (pluginEnabled) "plugin.page.enable.on" else "plugin.page.enable.off"),
                                        controlWidth = SwitchWidth,
                                        onClick = togglePluginEnabled,
                                    )
                                    Box(Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4)) {
                                        Switch(checked = enableChecked, onCheckedChange = { togglePluginEnabled() })
                                    }
                                }
                                if (pluginEnabled) {
                                    SettingRowFrame(
                                        title = bridge.text("plugin.entry.primary"),
                                        icon = "star",
                                        iconColor = if (pluginPrimary) colors.accent else colors.textSecondary,
                                        summary = if (pluginPrimary) bridge.text("plugin.page.primary.current") else "",
                                        separator = true,
                                        clickable = !pluginPrimary,
                                        rowEnabled = pluginPrimary || !busy,
                                        value = if (pluginPrimary) "" else bridge.text("plugin.page.primary.set"),
                                        valueColor = colors.accent,
                                        indicator = if (pluginPrimary) "check_circle" else "chevron_right",
                                        indicatorColor = if (pluginPrimary) colors.accent else colors.textTertiary,
                                        onClick = { bridge.plugins.setPrimarySourcePlugin(pluginId) },
                                    )
                                }
                            }
                        }

                        if (installed && catalogData != null && catalogData.updateAvailable) {
                            SettingCard {
                                val label = bridge.text(if (busy) "plugin.page.install.busy" else "plugin.page.update.button")
                                Box(Modifier.fillMaxWidth()) {
                                    SettingRowFrame(
                                        title = bridge.text("plugin.page.update.title", catalogData.version),
                                        icon = "system_update_alt",
                                        iconColor = colors.accent,
                                        summary = bridge.text("plugin.page.update.desc"),
                                        clickable = false,
                                        controlWidth = buttonWidth(label, icon = true),
                                    )
                                    MiuixButton(
                                        label,
                                        onClick = { bridge.plugins.installCatalogPlugin(pluginId) },
                                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4),
                                        icon = "update",
                                        type = ButtonType.Filled,
                                        enabled = !busy,
                                        cornerRadius = Ui.radiusFull,
                                    )
                                }
                            }
                        }

                        if (contributions.isNotEmpty()) {
                            SettingCard {
                                contributions.forEachIndexed { index, contribution ->
                                    key(contribution.id) {
                                        SettingRowFrame(
                                            title = bridge.text("plugin.page.settings.title"),
                                            icon = "tune",
                                            summary = contribution.id,
                                            separator = index > 0,
                                            value = bridge.text("plugin.page.settings.open"),
                                            indicator = "chevron_right",
                                            onClick = { bridge.plugins.requestPluginUi(contribution.pluginId, contribution.id) },
                                        )
                                    }
                                }
                            }
                        }

                        if (installed) {
                            SettingCard {
                                val label = bridge.text("plugin.page.remove.button")
                                Box(Modifier.fillMaxWidth()) {
                                    SettingRowFrame(
                                        title = bridge.text("plugin.page.remove.title"),
                                        icon = "delete",
                                        iconColor = colors.danger,
                                        summary = bridge.text("plugin.page.remove.desc"),
                                        clickable = false,
                                        controlWidth = buttonWidth(label),
                                    )
                                    MiuixButton(
                                        label,
                                        onClick = { bridge.plugins.requestSourcePluginRemoval(pluginId) },
                                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4),
                                        type = ButtonType.Outlined,
                                        enabled = !busy,
                                        contentColor = colors.danger,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.height(Ui.headerHeight + Ui.space10))
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Glyph("extension_off", size = 48.dp, color = colors.textTertiary)
                        Spacer(Modifier.height(16.dp))
                        BasicText(
                            bridge.text("plugin.page.missing"),
                            Modifier.fillMaxWidth(),
                            style = uiText(Ui.textHeadline, color = colors.textSecondary).copy(textAlign = TextAlign.Center),
                        )
                        Spacer(Modifier.height(Ui.space4))
                        MiuixButton(bridge.text("common.back"), onClick = { host.popPage() }, type = ButtonType.FilledTonal)
                    }
                }
                Spacer(Modifier.height(Ui.space8 + host.bottomContentInset))
            }
        }

        val scrollDp = with(density) { scroll.value.toDp() }
        val shownHeroHeight = if (known) heroHeight else 0.dp
        RouteHeader(
            title = displayName,
            onBack = { host.popPage() },
            titleOpacity = ((scrollDp - heroY - 20.dp) / 40.dp).coerceIn(0f, 1f),
            elevated = scrollDp > heroY + shownHeroHeight - Ui.headerHeight,
        )
    }
}

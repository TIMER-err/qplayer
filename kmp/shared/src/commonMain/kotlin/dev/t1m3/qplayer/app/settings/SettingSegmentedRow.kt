package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.design.Ui

/**
 * `SettingSegmentedRow.qml`: an int index over the spec's labels in a 40 dp contour tab
 * row. Inline on the title line once the row is at least 520 wide and the natural tab
 * width fits in half of it; stacked under the title otherwise.
 */
@Composable
fun SettingSegmentedRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val labels = spec.options.map { bridge.tr(it) }
    val tabsWidth = tabContentWidth(rememberTabWidths(labels))
    val selected = settings.int(spec.key)
    val tabs = @Composable { m: Modifier ->
        SettingTabRow(
            tabs = labels,
            selectedIndex = selected,
            onTabSelected = { bridge.settings.setValue(spec.key, it) },
            modifier = m.height(40.dp),
            backgroundColor = colors.surfaceSunken,
            selectedBackgroundColor = colors.accentSoft,
            selectedContentColor = colors.accent,
            contentColor = colors.textSecondary,
        )
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val inline = maxWidth >= 520.dp && tabsWidth <= maxWidth * 0.5f
        if (inline) {
            Box(Modifier.fillMaxWidth()) {
                SettingRowFrame(
                    title = bridge.tr(spec.title),
                    summary = bridge.tr(spec.desc),
                    separator = separator,
                    clickable = false,
                    controlWidth = tabsWidth,
                    modifier = Modifier.heightIn(min = 40.dp + Ui.space5),
                )
                tabs(Modifier.align(Alignment.CenterEnd).padding(end = Ui.space4).width(tabsWidth))
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                SettingRowFrame(
                    title = bridge.tr(spec.title),
                    summary = bridge.tr(spec.desc),
                    separator = separator,
                    clickable = false,
                    minHeight = 0.dp,
                    bottomPadding = 0.dp,
                )
                Spacer(Modifier.height(Ui.space2))
                tabs(Modifier.fillMaxWidth().padding(horizontal = Ui.space4))
                Spacer(Modifier.height(Ui.space4))
            }
        }
    }
}

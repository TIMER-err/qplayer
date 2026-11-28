package dev.t1m3.qplayer.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingGroup
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState

/**
 * One catalog group (`SettingGroup.qml`): a caption and a raised card whose rows are
 * generated from the specs by type. Rows whose `dependsOn` switch is off are hidden;
 * the first visible row draws no separator. Nothing is drawn when no row is visible.
 */
@Composable
fun SettingGroup(
    group: SettingGroup,
    settings: SettingsState,
    bridge: PlayerBridge,
    modifier: Modifier = Modifier,
) {
    fun rowVisible(spec: SettingSpec) = spec.dependsOn.isEmpty() || settings.bool(spec.dependsOn)
    val firstVisible = group.rows.indexOfFirst { rowVisible(it) }
    if (firstVisible < 0) return
    CaptionedCard(bridge.text("settings.group." + group.id), modifier) {
        group.rows.forEachIndexed { index, spec ->
            if (!rowVisible(spec)) return@forEachIndexed
            val separator = index > firstVisible
            key(spec.key) {
                when (spec.type) {
                    SettingSpec.TYPE_SWITCH -> SettingSwitchRow(spec, settings, bridge, separator)
                    SettingSpec.TYPE_STEPPER -> SettingStepperRow(spec, settings, bridge, separator)
                    SettingSpec.TYPE_SLIDER -> SettingSliderRow(spec, settings, bridge, separator)
                    SettingSpec.TYPE_SEGMENTED -> SettingSegmentedRow(spec, settings, bridge, separator)
                    "radio" -> SettingRadioRow(spec, settings, bridge, separator)
                    "dropdown" -> SettingDropdownRow(spec, settings, bridge, separator)
                    SettingSpec.TYPE_TEXT -> SettingTextRow(spec, settings, bridge, separator)
                    "color" -> SettingColorRow(spec, settings, bridge, separator)
                    "path" -> SettingPathRow(spec, settings, bridge, separator)
                    else -> SettingActionRow(spec, settings, bridge, separator)
                }
            }
        }
    }
}

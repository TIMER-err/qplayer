package dev.t1m3.qplayer.app.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * `SettingRadioRow.qml`: an int index as a radio list under the title, one 44 dp option
 * per entry with an inset hover/press pill (radius 14); the miuix check mark at x = 12 and
 * the 17 sp label at x = 38 from it.
 */
@Composable
fun SettingRadioRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val current = settings.int(spec.key, -1)
    Column(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = bridge.tr(spec.title),
            summary = bridge.tr(spec.desc),
            separator = separator,
            clickable = false,
            minHeight = 0.dp,
            bottomPadding = Ui.space1,
        )
        Spacer(Modifier.height(Ui.space1))
        spec.options.forEachIndexed { index, option ->
            RadioOption(
                text = bridge.tr(option),
                checked = current == index,
                onClick = { bridge.settings.setValue(spec.key, index) },
            )
        }
        Spacer(Modifier.height(Ui.space2))
    }
}

@Composable
private fun RadioOption(text: String, checked: Boolean, onClick: () -> Unit) {
    val colors = Ui.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val wash by animateColorAsState(
        when {
            pressed -> colors.surfacePressed
            hovered -> colors.surfaceHover
            else -> Color.Transparent
        },
        tween(0),
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Ui.space1)
            .height(44.dp)
            .background(wash, RoundedCornerShape(Ui.radiusMd))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interaction, indication = null, onClick = onClick),
    ) {
        Box(Modifier.padding(start = Ui.space3).size(26.dp).align(Alignment.CenterStart), contentAlignment = Alignment.Center) {
            RadioButton(selected = checked, onClick = onClick)
        }
        BasicText(
            text,
            Modifier.align(Alignment.CenterStart).padding(start = Ui.space3 + 38.dp, end = Ui.space3),
            style = uiText(17.sp, color = MiuixTheme.colorScheme.onSurface),
        )
    }
}

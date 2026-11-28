package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import top.yukonga.miuix.kmp.basic.Slider
import kotlin.math.roundToInt

/**
 * `VolumeDialog.qml`: the mobile volume control opened from the root header ([active]).
 * A 64 dp raised panel with the mute toggle, a 0–100 slider (playback follows the thumb
 * live, the setting persists on release) and the "N%" readout.
 */
@Composable
internal fun VolumeDialog(host: PageHost, active: Boolean, onDismiss: () -> Unit) {
    val bridge = host.bridge
    val appVolume by bridge.settings.state.collectDerived { it.appVolume }
    var previousVolume by remember { mutableIntStateOf(80) }
    var sliderValue by remember { mutableFloatStateOf(appVolume.toFloat()) }
    var dragging by remember { mutableStateOf(false) }

    OnChange(appVolume) { if (it > 0) previousVolume = it }
    LaunchedEffect(appVolume) { if (!dragging) sliderValue = appVolume.toFloat() }

    MiuixDialog(
        show = active,
        onDismissRequest = onDismiss,
        icon = "volume_up",
        title = bridge.text("settings.volume.title"),
        text = bridge.text("settings.volume.desc"),
        showAcceptButton = false,
        rejectText = bridge.text("common.close"),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(Ui.colors.surfaceRaised, RoundedCornerShape(Ui.radiusLg)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(Ui.space2))
            GlyphIconButton(
                icon = when {
                    appVolume == 0 -> "volume_off"
                    appVolume < 50 -> "volume_down"
                    else -> "volume_up"
                },
                onClick = {
                    val current = bridge.settings.state.value.appVolume
                    if (current > 0) {
                        previousVolume = current
                        bridge.settings.setAppVolume(0)
                    } else {
                        bridge.settings.setAppVolume(previousVolume)
                    }
                },
            )
            Spacer(Modifier.width(Ui.space2))
            Slider(
                value = sliderValue,
                onValueChange = {
                    dragging = true
                    sliderValue = it
                    bridge.playback.setVolume(it / 100f)
                },
                modifier = Modifier.weight(1f),
                valueRange = 0f..100f,
                steps = 99,
                onValueChangeFinished = {
                    dragging = false
                    bridge.settings.setAppVolume(sliderValue.roundToInt())
                },
            )
            Spacer(Modifier.width(Ui.space3))
            BasicText(
                "${sliderValue.roundToInt()}%",
                Modifier.width(44.dp),
                style = uiText(Ui.textBody, bold = true, color = Ui.colors.textPrimary).copy(textAlign = TextAlign.End),
            )
            Spacer(Modifier.width(Ui.space4))
        }
    }
}

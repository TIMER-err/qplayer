package dev.t1m3.qplayer.app.dialogs

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import top.yukonga.miuix.kmp.basic.Switch

private val SleepDurations = listOf(15, 30, 45, 60, 90, 120)

/**
 * `SleepTimerDialog.qml`: six duration tiles (number over unit) in a 3-column grid, plus a
 * "cancel timer" button while a timer runs. Opened from AppActions ([active]).
 */
@Composable
internal fun SleepTimerDialog(host: PageHost, active: Boolean, onDismiss: () -> Unit) {
    val bridge = host.bridge
    val remaining by bridge.playback.state.collectDerived { it.sleepTimerRemainingMinutes }
    val finishTrack by bridge.playback.state.collectDerived { it.sleepTimerFinishTrack }
    val waitingTrackEnd by bridge.playback.state.collectDerived { it.sleepTimerWaitingTrackEnd }
    val running = remaining > 0

    MiuixDialog(
        show = active,
        onDismissRequest = onDismiss,
        icon = "bedtime",
        title = bridge.text("sleepTimer.title"),
        text = when {
            waitingTrackEnd -> bridge.text("sleepTimer.waitingTrackEnd")
            running -> bridge.text("sleepTimer.remaining", remaining)
            else -> bridge.text("sleepTimer.description")
        },
        showAcceptButton = false,
        rejectText = bridge.text("common.close"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            SleepDurations.chunked(3).forEachIndexed { row, minutes ->
                if (row > 0) Spacer(Modifier.height(Ui.space2))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Ui.space2)) {
                    minutes.forEach { m ->
                        SleepTimerTile(bridge, m, Modifier.weight(1f)) {
                            bridge.playback.setSleepTimer(m)
                            onDismiss()
                        }
                    }
                }
            }
            Spacer(Modifier.height(Ui.space3))
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Ui.colors.surfaceRaised, RoundedCornerShape(Ui.radiusMd))
                    .clickable(interactionSource = null, indication = null) {
                        bridge.playback.setSleepTimerFinishTrack(!finishTrack)
                    }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = Ui.space3, vertical = Ui.space2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    text = bridge.text("sleepTimer.finishTrack"),
                    style = uiText(Ui.textBody, color = Ui.colors.textPrimary),
                    modifier = Modifier.weight(1f).padding(end = Ui.space2),
                )
                Switch(
                    checked = finishTrack,
                    onCheckedChange = bridge.playback::setSleepTimerFinishTrack,
                )
            }
            if (running || waitingTrackEnd) {
                Spacer(Modifier.height(Ui.space3))
                MiuixButton(
                    text = bridge.text("sleepTimer.cancel"),
                    onClick = {
                        bridge.playback.setSleepTimer(0)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    icon = "timer_off",
                    type = ButtonType.FilledTonal,
                    contentColor = Ui.colors.danger,
                )
            }
            Spacer(Modifier.height(Ui.space1))
        }
    }
}

@Composable
private fun SleepTimerTile(bridge: PlayerBridge, minutes: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val background by animateColorAsState(
        when {
            pressed -> colors.surfacePressed
            hovered -> colors.accentSoft
            else -> colors.surfaceRaised
        },
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "sleepTimerTile",
    )
    Box(
        modifier
            .height(72.dp)
            .background(background, RoundedCornerShape(Ui.radiusMd))
            .hoverable(source)
            .clickable(source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(
                "$minutes",
                style = uiText(Ui.textTitle2, bold = true, color = if (hovered) colors.accent else colors.textPrimary),
            )
            BasicText(bridge.text("sleepTimer.unit"), style = uiText(Ui.textCaption, color = colors.textSecondary))
        }
    }
}

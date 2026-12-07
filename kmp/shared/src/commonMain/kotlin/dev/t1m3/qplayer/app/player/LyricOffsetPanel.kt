package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.playbackPanelBlur
import dev.t1m3.qplayer.app.design.playbackPanelScrimAlpha
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.swallowInput
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.blur.Backdrop
import kotlin.math.roundToInt

/**
 * Lyric-timing offset panel (`LyricOffsetPanel.qml`), dropped down from the lyric
 * page's sync button: a −5000..5000 ms slider in 50 ms steps, committed on release.
 * The slider is seeded from the core each time the panel opens. It fades (150 ms) and
 * zooms 0.8 ↔ 1 (250 ms) linearly and keeps drawing until faded out.
 *
 * @param parentWidth width of the page it drops over; the panel is min(320, parentWidth − 24) wide
 */
@Composable
fun LyricOffsetPanel(
    bridge: PlayerBridge,
    open: Boolean,
    offsetMs: Int,
    parentWidth: Dp,
    topPad: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
) {
    val alpha by animateFloatAsState(if (open) 1f else 0f, tween(150, easing = LinearEasing))
    val scale by animateFloatAsState(if (open) 1f else 0.8f, tween(250, easing = LinearEasing))
    var value by remember { mutableIntStateOf(offsetMs) }
    // Seed once on entry; feeding every core change back would fight an active drag.
    LaunchedEffect(open) { if (open) value = offsetMs }
    if (!open && alpha <= 0.01f) return

    val shape = RoundedCornerShape(24.dp)
    val panelWidth = (parentWidth - 24.dp).coerceIn(220.dp, 320.dp)
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = playbackPanelScrimAlpha() * alpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = open,
                    onClick = onDismiss,
                ),
        )

        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = topPad + 48.dp, end = 14.dp)
                .width(panelWidth)
                .heightIn(min = 176.dp)
                .playbackPanelBlur(
                    backdrop = backdrop,
                    shape = shape,
                    layerBlock = {
                        this.alpha = alpha
                        scaleX = scale
                        scaleY = scale
                    },
                )
                .swallowInput()
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = bridge.text("lyric.offset.title"),
                    style = uiText(Ui.textHeadline, bold = true, color = Ui.colors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                val pillShape = RoundedCornerShape(Ui.radiusFull)
                Box(
                    Modifier
                        .height(28.dp)
                        .background(Ui.colors.surfaceRaised, pillShape)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = (if (value > 0) "+" else "") + value + " ms",
                        style = uiText(Ui.textCallout, bold = true, color = Ui.colors.textPrimary),
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = bridge.text("lyric.offset.desc"),
                style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Slider(
                value = value.toFloat(),
                onValueChange = { value = ((it / 50f).roundToInt() * 50).coerceIn(-5000, 5000) },
                onValueChangeFinished = { bridge.lyrics.setLyricOffset(value) },
                valueRange = -5000f..5000f,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            Box(Modifier.fillMaxWidth()) {
                val label = uiText(Ui.textMicro, color = Ui.colors.textSecondary)
                BasicText(bridge.text("lyric.offset.earlier"), Modifier.align(Alignment.CenterStart), style = label)
                BasicText("0", Modifier.align(Alignment.Center), style = label)
                BasicText(bridge.text("lyric.offset.later"), Modifier.align(Alignment.CenterEnd), style = label)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MiuixButton(
                    text = bridge.text("lyric.offset.reset"),
                    onClick = {
                        value = 0
                        bridge.lyrics.resetLyricOffset()
                    },
                    type = ButtonType.Text,
                    cornerRadius = Ui.radiusFull,
                    enabled = value != 0,
                )
            }
        }
    }
}

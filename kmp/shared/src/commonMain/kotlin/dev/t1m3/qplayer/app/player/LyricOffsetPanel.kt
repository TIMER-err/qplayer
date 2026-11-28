package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.theme.MiuixTheme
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
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(if (open) 1f else 0f, tween(150, easing = LinearEasing))
    val scale by animateFloatAsState(if (open) 1f else 0.8f, tween(250, easing = LinearEasing))
    var value by remember { mutableIntStateOf(offsetMs) }
    // Seed once on entry; feeding every core change back would fight an active drag.
    LaunchedEffect(open) { if (open) value = offsetMs }
    if (!open && alpha <= 0.01f) return

    val shape = GlassShape(Ui.radiusLg)
    Box(
        modifier
            .size((parentWidth - 24.dp).coerceAtMost(320.dp), 176.dp)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
            }
            .background(MiuixTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, Ui.colors.hairline, shape)
            .swallowPresses(true),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp)) {
            BasicText(
                text = bridge.text("lyric.offset.title"),
                style = uiText(Ui.textHeadline, bold = true, color = Ui.colors.textPrimary),
                maxLines = 1,
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = bridge.text("lyric.offset.desc"),
                style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                maxLines = 1,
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
            Spacer(Modifier.height(1.dp))
            Box(Modifier.fillMaxWidth()) {
                val label = uiText(Ui.textMicro, color = Ui.colors.textTertiary)
                BasicText(bridge.text("lyric.offset.earlier"), Modifier.align(Alignment.CenterStart), style = label)
                BasicText("0", Modifier.align(Alignment.Center), style = label)
                BasicText(bridge.text("lyric.offset.later"), Modifier.align(Alignment.CenterEnd), style = label)
            }
        }
        // Current offset as an accent pill.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 14.dp, end = 14.dp)
                .height(28.dp)
                .background(Ui.colors.accentSoft, RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = (if (value > 0) "+" else "") + value + " ms",
                style = uiText(Ui.textCallout, bold = true, color = Ui.colors.accent),
            )
        }
        MiuixButton(
            text = bridge.text("lyric.offset.reset"),
            onClick = {
                value = 0
                bridge.lyrics.resetLyricOffset()
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 8.dp),
            type = ButtonType.Text,
            enabled = value != 0,
        )
    }
}

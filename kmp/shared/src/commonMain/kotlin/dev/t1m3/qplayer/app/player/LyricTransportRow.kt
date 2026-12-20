package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.LocalClaudeDesign
import dev.t1m3.qplayer.app.bridge.PlayMode
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.pop
import dev.t1m3.qplayer.app.components.rememberPop
import dev.t1m3.qplayer.app.design.Ui
import kotlin.math.roundToInt

private val Fg = Color(0xFFFFFFFF)
private val FgMuted = Color(0x8CFFFFFF)
private val FgDisabled = Color(0x40FFFFFF)
private val LightFg = Color(0xFF262420)
private val LightFgMuted = Color(0x99262420)
private val LightFgDisabled = Color(0x40262420)

/** Half-row budget in side-button units: two side buttons plus half the 1.25× play button. */
private const val Units = 2.625f

/** Height of a [LyricTransportRow] laid out at [width]: its play button size. */
internal fun lyricTransportHeight(width: Dp): Dp = (lyricButtonSize(width).value * 1.25f).roundToInt().dp

private fun lyricButtonSize(width: Dp): Dp {
    val half = width / 2
    return if (40.dp * Units <= half) 40.dp else (half / Units).coerceAtLeast(1.dp)
}

/**
 * Lyric-page transport (`LyricTransportRow.qml`): a white play disc pinned to the
 * centre at 1.25× the side buttons, prev / next at [gap] either side, play mode
 * hugging prev and like hugging next. Buttons shrink when even a zero gap would
 * overflow the row; the row is as tall as the play button.
 */
@Composable
fun LyricTransportRow(
    bridge: PlayerBridge,
    modifier: Modifier = Modifier,
    gap: Dp = 18.dp,
    lightChrome: Boolean = false,
) {
    val playback by bridge.playback.state.collectAsState()
    val interactive = LocalLyricInteractive.current
    val claudeMonochrome = LocalClaudeDesign.current
    val pausePop = rememberPop()
    val likePop = rememberPop()
    val fg = if (lightChrome) LightFg else Fg
    val fgMuted = if (lightChrome) LightFgMuted else FgMuted
    val fgDisabled = if (lightChrome) LightFgDisabled else FgDisabled
    val playIconColor = when {
        claudeMonochrome && lightChrome -> Color(0xFFFFFFFF)
        claudeMonochrome -> Color(0xFF141413)
        lightChrome -> Color(0xFFEEE9DC)
        else -> Color(0xE6000000)
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val w = maxWidth
        val btn = lyricButtonSize(w)
        val play = lyricTransportHeight(w)
        val half = w / 2
        val wanted = gap.coerceAtLeast(0.dp)
        val used = btn * 2 + play / 2
        val fitGap = if (used + wanted * 2 <= half) wanted else ((half - used) / 2).coerceAtLeast(0.dp)
        val playX = (w - play) / 2
        val sideY = (play - btn) / 2
        val prevX = playX - fitGap - btn
        val nextX = playX + play + fitGap
        Box(Modifier.fillMaxWidth().height(play)) {
            GlyphIconButton(
                icon = if (playback.playing) "pause" else "play_arrow",
                onClick = {
                    pausePop.play(0.88f)
                    bridge.playback.toggle()
                },
                modifier = Modifier.offset(playX, 0.dp).lyricTarget(LyricPart.Play).pop(pausePop),
                enabled = interactive,
                type = IconButtonType.Filled,
                width = play,
                height = play,
                containerColor = fg,
                contentColor = playIconColor,
            )
            GlyphIconButton(
                icon = "skip_previous",
                onClick = bridge.playback::prev,
                modifier = Modifier.offset(prevX, sideY).lyricTarget(LyricPart.Previous),
                enabled = interactive,
                width = btn,
                height = btn,
                contentColor = fg,
            )
            GlyphIconButton(
                icon = "skip_next",
                onClick = bridge.playback::next,
                modifier = Modifier.offset(nextX, sideY).lyricTarget(LyricPart.Next),
                enabled = interactive,
                width = btn,
                height = btn,
                contentColor = fg,
            )
            // Sequential repeat is the resting state (muted); shuffle / repeat-one read as "on".
            GlyphIconButton(
                icon = when (playback.playMode) {
                    PlayMode.SHUFFLE -> "shuffle"
                    PlayMode.REPEAT_ONE -> "repeat_one"
                    else -> "repeat"
                },
                onClick = bridge.playback::cyclePlayMode,
                modifier = Modifier.offset(prevX - fitGap - btn, sideY).lyricTarget(LyricPart.Mode),
                enabled = interactive,
                width = btn,
                height = btn,
                contentColor = if (playback.playMode == PlayMode.LIST_LOOP) fgMuted else fg,
            )
            val favoriteLabel = bridge.text(if (playback.currentLiked) "notif.unlike" else "notif.like")
            GlyphIconButton(
                icon = if (playback.currentLiked) "favorite" else "favorite_border",
                onClick = {
                    likePop.play(1.3f)
                    bridge.playback.toggleLike()
                },
                modifier = Modifier
                    .offset(nextX + btn + fitGap, sideY)
                    .lyricTarget(LyricPart.Like)
                    .semantics { contentDescription = favoriteLabel }
                    .swallowPresses(interactive && !playback.currentLikeable)
                    .pop(likePop),
                enabled = interactive && playback.currentLikeable,
                width = btn,
                height = btn,
                contentColor = when {
                    !playback.currentLikeable -> fgDisabled
                    playback.currentLiked -> if (claudeMonochrome) fg else Ui.colors.like
                    else -> fgMuted
                },
            )
        }
    }
}

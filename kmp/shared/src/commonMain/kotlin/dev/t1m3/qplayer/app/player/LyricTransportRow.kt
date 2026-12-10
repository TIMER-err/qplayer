package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayMode
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.pop
import dev.t1m3.qplayer.app.components.rememberPop
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val Fg = Color(0xFFFFFFFF)
private val FgMuted = Color(0x8CFFFFFF)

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
private data class TransportState(
    val playing: Boolean,
    val playMode: Int,
    val currentLiked: Boolean,
    val currentLikeable: Boolean,
)

@Composable
fun LyricTransportRow(bridge: PlayerBridge, modifier: Modifier = Modifier, gap: Dp = 18.dp) {
    val playback by bridge.playback.state.collectDerived {
        TransportState(it.playing, it.playMode, it.currentLiked, it.currentLikeable)
    }
    val interactive = LocalLyricInteractive.current
    val pausePop = rememberPop()
    val likePop = rememberPop()
    val scope = rememberCoroutineScope()
    val nudgePx = with(LocalDensity.current) { 6.dp.toPx() }
    val prevNudge = remember { Animatable(0f) }
    val nextNudge = remember { Animatable(0f) }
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
                containerColor = Fg,
                contentColor = Color(0xE6000000),
                animateIcon = true,
            )
            GlyphIconButton(
                icon = "skip_previous",
                onClick = {
                    scope.launch {
                        prevNudge.animateTo(-nudgePx, tween(70, easing = Ui.easeEnter))
                        prevNudge.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 450f, visibilityThreshold = 0.5f))
                    }
                    bridge.playback.prev()
                },
                modifier = Modifier
                    .offset(prevX, sideY)
                    .lyricTarget(LyricPart.Previous)
                    .graphicsLayer { translationX = prevNudge.value },
                enabled = interactive,
                width = btn,
                height = btn,
                contentColor = Fg,
            )
            GlyphIconButton(
                icon = "skip_next",
                onClick = {
                    scope.launch {
                        nextNudge.animateTo(nudgePx, tween(70, easing = Ui.easeEnter))
                        nextNudge.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 450f, visibilityThreshold = 0.5f))
                    }
                    bridge.playback.next()
                },
                modifier = Modifier
                    .offset(nextX, sideY)
                    .lyricTarget(LyricPart.Next)
                    .graphicsLayer { translationX = nextNudge.value },
                enabled = interactive,
                width = btn,
                height = btn,
                contentColor = Fg,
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
                contentColor = if (playback.playMode == PlayMode.LIST_LOOP) FgMuted else Fg,
                animateIcon = true,
            )
            GlyphIconButton(
                icon = if (playback.currentLiked) "favorite" else "favorite_border",
                onClick = {
                    likePop.play(1.3f)
                    bridge.playback.toggleLike()
                },
                modifier = Modifier
                    .offset(nextX + btn + fitGap, sideY)
                    .lyricTarget(LyricPart.Like)
                    .swallowPresses(interactive && !playback.currentLikeable)
                    .pop(likePop),
                enabled = interactive && playback.currentLikeable,
                width = btn,
                height = btn,
                contentColor = when {
                    !playback.currentLikeable -> Color(0x40FFFFFF)
                    playback.currentLiked -> Ui.colors.like
                    else -> FgMuted
                },
                animateIcon = true,
            )
        }
    }
}

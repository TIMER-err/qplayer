package dev.t1m3.qplayer.app.player

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * Per-frame lyric slide, playback progress, full-width layout and Tempera fade.
 * The shell owns one instance. The scene or [LyricPage] writes these values.
 */
@Stable
class LyricMotion {
    var slide by mutableFloatStateOf(0f)
    var progress by mutableFloatStateOf(0f)
    var fullWidth by mutableFloatStateOf(0f)
    var temperaOpacity by mutableFloatStateOf(0f)
    var temperaSeedRevision by mutableIntStateOf(0)
    var lightChrome by mutableStateOf(false)
    val temperaVisible: Boolean get() = temperaOpacity > 0.001f
}

/**
 * Separate backdrop and foreground so the MiniPlayer controls can sit above
 * the expanding background without covering the lyric page's own controls.
 */
class LyricScene(
    val interpolatesProgress: Boolean = false,
    val captionStage: Boolean = false,
    val backdrop: @Composable (playback: PlaybackState, bridge: PlayerBridge, active: Boolean, frozen: Boolean) -> Unit,
    val content: @Composable (playback: PlaybackState, lyrics: LyricsState, bridge: PlayerBridge, motion: LyricMotion) -> Unit,
)

/** Line-list lyric body for hosts without a JVM player. */
val ComposeLyricScene = LyricScene(
    backdrop = { playback, _, active, _ -> if (active) ComposeLyricBackdrop(playback) },
    content = { playback, lyrics, bridge, motion -> ComposeLyricBody(playback, lyrics, bridge, motion) },
)

@Composable
private fun ComposeLyricBackdrop(playback: PlaybackState) {
    Box(Modifier.fillMaxSize().lyricBackdropTransition().background(Color(0xFF101010))) {
        CoverImage(
            source = playback.coverPath.ifEmpty { playback.coverUrl },
            modifier = Modifier.fillMaxSize().blur(72.dp).graphicsLayer { alpha = 0.6f },
            radius = 0.dp,
            icon = "",
            crop = true,
        )
        Box(Modifier.fillMaxSize().background(Color(0x73000000)))
    }
}

/** Smoothstep of the open progress, the curve the page slides with (`transitionEase`). */
internal fun lyricEase(slide: Float): Float = slide * slide * (3f - 2f * slide)

/**
 * Space the portrait chrome claims above the lyric column below `topPad`: back
 * button 40 + 2, title (`textTitle1`) ≈ 34, 4, artist (`textBody`) ≈ 20, and a 16 dp gap.
 */
private val PortraitTitleBand: Dp = 116.dp

/** Space the portrait transport claims above the bottom inset: 12 margin + 120 band + 8 gap. */
private val PortraitTransportBand: Dp = 140.dp

@Composable
private fun ComposeLyricBody(playback: PlaybackState, lyrics: LyricsState, bridge: PlayerBridge, motion: LyricMotion) {
    val system by bridge.system.state.collectAsState()
    val insets = system.insets
    val topPad = if (system.hostWindow.available) 6.dp else insets.top.dp + 6.dp
    val coverOnly = lyrics.lyricsCoverOnly || lyrics.coverModeManual
    val lyricsAlpha by animateFloatAsState(if (coverOnly) 0f else 1f, tween(Ui.motionSlow, easing = Ui.easeEnter))
    val interactive by remember(motion) { derivedStateOf { motion.slide >= 0.99f } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (lyrics.lyrics.isEmpty() || lyricsAlpha <= 0.001f) return@BoxWithConstraints

        val landscape = maxWidth > maxHeight
        val top = if (landscape) topPad + 48.dp else topPad + PortraitTitleBand
        val creditBand = if (!coverOnly && lyrics.attribution != null) LyricCreditBand else 0.dp
        val bottom = (if (landscape) 24.dp else insets.bottom.dp + PortraitTransportBand) + creditBand
        val left = if (landscape) insets.left.dp + (maxWidth - insets.left.dp - insets.right.dp) / 2 else insets.left.dp
        val width = maxWidth - left - insets.right.dp
        val columnHeight = (maxHeight - top - bottom).coerceAtLeast(0.dp)
        val listState = rememberLazyListState()
        // Keep the sung line about a third down the column.
        val anchor = with(LocalDensity.current) { (columnHeight * 0.35f).roundToPx() }
        LaunchedEffect(lyrics.lyricIndex, lyrics.lyrics) {
            if (lyrics.lyricIndex >= 0) listState.animateScrollToItem(lyrics.lyricIndex, -anchor)
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = columnHeight / 2),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.smoothWheel(listState)
                .offset(x = left, y = top)
                .width(width)
                .height(columnHeight)
                .graphicsLayer { alpha = lyricsAlpha }
                .padding(horizontal = 28.dp),
        ) {
            itemsIndexed(lyrics.lyrics) { index, row ->
                val current = index == lyrics.lyricIndex
                Column(
                    Modifier.fillMaxWidth().clickable(
                        enabled = interactive && lyrics.lyricsOpen && !lyrics.lyricOffsetPanelOpen,
                        interactionSource = null,
                        indication = null,
                    ) {
                        // The core shows a line at startMs + offset; seek to where it is shown.
                        bridge.playback.seek(row.startMs + lyrics.lyricOffsetMs)
                    },
                ) {
                    BasicText(
                        text = row.text,
                        style = uiText(Ui.textTitle2, bold = true, color = Color.White.copy(alpha = if (current) 1f else 0.42f)),
                    )
                    if (row.translation.isNotEmpty()) {
                        BasicText(
                            text = row.translation,
                            style = uiText(Ui.textBody, color = Color.White.copy(alpha = if (current) 0.8f else 0.34f)),
                        )
                    }
                }
            }
        }
    }
}

package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * The QML `HomeDailyHero`, the featured 每日推荐 panel at the top of Home, sized by the
 * caller: a `surfaceRaised` radius-20 panel with a horizontal accent wash and a hover wash;
 * top-left the `today` kicker with today's date, the bold title (22 / 28 sp) and a caption
 * (compact: the song count; wide: `home.daily.caption`); bottom-left the filled pill
 * "play all" button ([onPlay]); right, a fan of the first three [songs]' covers that
 * spreads while hovered (200 ms InOutCubic). Tapping the panel body → [onOpen].
 * The inset is 20 compact / 24 wide; the front cover is 104 compact, else the panel
 * height minus both insets.
 */
@OptIn(ExperimentalTime::class)
@Composable
fun HomeDailyHero(
    bridge: PlayerBridge,
    songs: List<SongItem>,
    compact: Boolean,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    songCount: Int = songs.size,
) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val spread by animateFloatAsState(if (hovered) 1f else 0f, tween(Ui.motionBase, easing = Ui.easeMove), label = "heroSpread")
    val washAlpha by animateFloatAsState(if (hovered) 1f else 0f, tween(Ui.motionFast, easing = Ui.easeEnter), label = "heroWash")
    val shape = RoundedCornerShape(Ui.radiusLg)
    fun coverOf(i: Int): String = if (songCount <= i) "" else songs.getOrNull(i)?.cover.orEmpty()
    val today = remember { Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date }

    BoxWithConstraints(modifier) {
        val w = maxWidth
        val h = maxHeight
        val inset = if (compact) Ui.space5 else Ui.space6
        val cover = if (compact) 104.dp else maxOf(0.dp, h - inset * 2)
        val frontX = w - inset - cover
        val backX = frontX - cover * 0.62f
        val textWidth = maxOf(0.dp, backX - Ui.space4 - inset)

        val claude = dev.t1m3.qplayer.app.LocalClaudeDesign.current
        Box(Modifier.fillMaxSize().background(colors.surfaceRaised, shape))
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    listOf(
                        if (claude) colors.brandAccent.copy(alpha = if (colors.dark) 0.14f else 0.09f)
                        else colors.accentAlpha(if (colors.dark) 0.40f else 0.26f),
                        if (claude) colors.brandAccent.copy(alpha = 0.01f)
                        else colors.accentAlpha(0.03f),
                    ),
                ),
                shape,
            ),
        )
        Box(Modifier.fillMaxSize().alpha(washAlpha).background(colors.surfaceHover, shape))
        Box(
            Modifier
                .fillMaxSize()
                .hoverable(source)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(source, indication = null, onClick = onOpen),
        )

        if (songCount > 2) {
            val size = (cover.value * 0.74f).roundToInt().dp
            val x = backX - cover * (spread * 0.08f)
            FanCover(coverOf(2), size, x, (h - size) / 2, Ui.radiusSm, 28.dp, "music_note", colors.surfaceAlpha(0.38f))
        }
        if (songCount > 1) {
            val size = (cover.value * 0.87f).roundToInt().dp
            val x = frontX - cover * 0.33f - cover * (spread * 0.04f)
            FanCover(coverOf(1), size, x, (h - size) / 2, Ui.radiusMd, 30.dp, "music_note", colors.surfaceAlpha(0.2f))
        }
        FanCover(coverOf(0), cover, frontX, (h - cover) / 2, Ui.radiusMd, 40.dp, "today", null)

        Column(Modifier.offset(inset, inset).width(textWidth)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph("today", size = 16.dp, color = colors.hint)
                Spacer(Modifier.width(Ui.space1))
                BasicText(
                    bridge.text("home.daily.date", today.month.number, today.day),
                    Modifier.weight(1f),
                    style = uiText(Ui.textCaption, bold = true, color = colors.hint),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(Ui.space1))
            BasicText(
                bridge.text("home.dailyRecommend"),
                Modifier.fillMaxWidth(),
                style = uiText(((if (compact) Ui.textTitle2 else Ui.textTitle1).value + 2f).sp, bold = true, color = colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Ui.space1))
            BasicText(
                if (compact) bridge.text("common.songCount", songCount) else bridge.text("home.daily.caption", songCount),
                Modifier.fillMaxWidth(),
                style = uiText(if (compact) Ui.textCaption else Ui.textCallout, color = colors.textSecondary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        var buttonHeight by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        MiuixButton(
            text = bridge.text("playlist.playAll"),
            onClick = onPlay,
            modifier = Modifier
                .offset(inset, h - inset - with(density) { buttonHeight.toDp() })
                .onSizeChanged { buttonHeight = it.height },
            icon = "play_arrow",
            type = ButtonType.Filled,
            cornerRadius = Ui.radiusFull,
        )
    }
}

@Composable
private fun FanCover(
    source: String,
    size: Dp,
    x: Dp,
    y: Dp,
    radius: Dp,
    iconSize: Dp,
    icon: String,
    veil: androidx.compose.ui.graphics.Color?,
) {
    Box(Modifier.offset(x, y).size(size)) {
        CoverImage(source, Modifier.fillMaxSize(), radius = radius, icon = icon, iconSize = iconSize)
        if (veil != null) Box(Modifier.fillMaxSize().background(veil, RoundedCornerShape(radius)))
    }
}

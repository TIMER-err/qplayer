package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.AlbumItem
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `AlbumCard` (artist page and album search grids): PlaylistCard's geometry with
 * an `album` placeholder, the name (up to two lines) and [subtitle], or the short song
 * count when [subtitle] is empty. Hover wash, press scale 0.97, tap → [onClick]; no menu.
 */
@Composable
fun AlbumCard(
    bridge: PlayerBridge,
    album: AlbumItem,
    tile: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
) {
    val colors = Ui.colors
    val metrics = remember(tile) { CardMetrics(tile) }
    val titleStyle = uiText(metrics.titleSize, color = colors.textPrimary)
    val subtitleStyle = uiText(metrics.subtitleSize, color = colors.textSecondary)
    val titleLines = cardTitleLines(metrics, titleStyle, subtitleStyle)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "albumCardScale",
    )
    val caption = subtitle.ifEmpty {
        if (album.trackCount > 0) bridge.text("common.songCountShort", album.trackCount) else ""
    }
    Box(
        modifier
            .size(tile, metrics.cardHeight)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .cardWash(hovered),
    ) {
        Column(Modifier.matchParentSize()) {
            CoverImage(
                album.cover,
                Modifier.size(tile),
                radius = Ui.radiusMd,
                icon = "album",
                iconSize = metrics.coverIconSize,
                fadeIn = true,
            )
            Spacer(Modifier.height(metrics.textGap))
            BasicText(album.name, Modifier.fillMaxWidth(), style = titleStyle, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            BasicText(caption, Modifier.fillMaxWidth(), style = subtitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val shape = RoundedCornerShape(Ui.radiusMd)
        Box(
            Modifier
                .matchParentSize()
                .stateLayer(source, colors.textPrimary, shape)
                .rippleGestures(source, onClick = onClick),
        )
    }
}

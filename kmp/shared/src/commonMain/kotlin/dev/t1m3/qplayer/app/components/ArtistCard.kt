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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.ArtistItem
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `ArtistCard` (artist search grid): PlaylistCard's geometry with a circular
 * cropped avatar (`person` placeholder), the bold centred name and, when there are songs,
 * the centred song count. Hover wash, press scale 0.97, tap → [onClick].
 */
@Composable
fun ArtistCard(
    bridge: PlayerBridge,
    artist: ArtistItem,
    tile: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val metrics = remember(tile) { CardMetrics(tile) }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "artistCardScale",
    )
    Box(
        modifier
            .size(tile, metrics.cardHeight)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .cardWash(hovered),
    ) {
        Column(Modifier.matchParentSize()) {
            CoverImage(
                artist.cover,
                Modifier.size(tile),
                radius = tile / 2,
                icon = "person",
                iconSize = metrics.coverIconSize,
                crop = true,
                fadeIn = true,
            )
            Spacer(Modifier.height(metrics.textGap))
            BasicText(
                artist.name,
                Modifier.fillMaxWidth(),
                style = uiText(metrics.titleSize, bold = true, color = colors.textPrimary).copy(textAlign = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (artist.songCount > 0) {
                Spacer(Modifier.height(2.dp))
                BasicText(
                    bridge.text("common.songCount", artist.songCount),
                    Modifier.fillMaxWidth(),
                    style = uiText(metrics.subtitleSize, color = colors.textSecondary).copy(textAlign = TextAlign.Center),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .stateLayer(source, colors.textPrimary, RoundedCornerShape(Ui.radiusMd))
                .rippleGestures(source, onClick = onClick),
        )
    }
}

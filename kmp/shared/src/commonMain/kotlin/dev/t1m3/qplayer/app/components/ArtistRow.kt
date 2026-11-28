package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.t1m3.qplayer.app.bridge.ArtistRef
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `ArtistRow` (song-credits picker): 64 dp tall, a 44 dp circular avatar at x 12
 * (`surfaceSunken` with a `person` glyph when there is no picture), the name in
 * `textBody` 12 dp after it, and a hover/press wash inset 4 dp with radius 10.
 * Tap → [onClick].
 */
@Composable
fun ArtistRow(artist: ArtistRef, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val washAlpha by animateFloatAsState(
        if (hovered || pressed) 1f else 0f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "artistRowWash",
    )
    val shape = RoundedCornerShape(Ui.radiusSm)
    Box(modifier.fillMaxWidth().height(Ui.rowHeight)) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(Ui.space1)
                .alpha(washAlpha)
                .background(if (pressed) colors.surfacePressed else colors.surfaceHover, shape),
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(Ui.space3))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(colors.surfaceSunken),
                contentAlignment = Alignment.Center,
            ) {
                val model = remember(artist.cover) { coverModel(artist.cover) }
                if (model == null) {
                    Glyph("person", color = colors.textSecondary)
                } else {
                    AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Spacer(Modifier.width(Ui.space3))
            BasicText(
                artist.name,
                Modifier.weight(1f).padding(end = Ui.space4),
                style = uiText(Ui.textBody, color = colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(Ui.space1)
                .stateLayer(source, colors.textPrimary, shape)
                .rippleGestures(source, onClick = onClick),
        )
    }
}

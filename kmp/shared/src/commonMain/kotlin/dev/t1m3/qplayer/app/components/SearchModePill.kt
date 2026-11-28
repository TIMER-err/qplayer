package dev.t1m3.qplayer.app.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `SearchModePill` (歌曲 / 专辑 / 歌手 / 歌单): 36 dp tall, 16 dp side padding, a
 * full pill. Selected: `accentSoft` fill with accent text (colour 200 ms); otherwise a
 * 1 dp hairline outline with a hover / press wash (140 ms). Label `textCallout` bold.
 */
@Composable
fun SearchModePill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val fill by animateColorAsState(
        if (selected) colors.accentSoft else Color.Transparent,
        tween(Ui.motionBase, easing = Ui.easeEnter),
        label = "pillFill",
    )
    val washAlpha by animateFloatAsState(
        if (!selected && (hovered || pressed)) 1f else 0f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "pillWash",
    )
    Box(
        modifier
            .height(Ui.pillHeight)
            .background(fill, CircleShape)
            .then(if (selected) Modifier else Modifier.border(1.dp, colors.hairline, CircleShape))
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().alpha(washAlpha).background(if (pressed) colors.surfacePressed else colors.surfaceHover, CircleShape))
        BasicText(
            text,
            Modifier.padding(horizontal = Ui.space4),
            style = uiText(Ui.textCallout, bold = true, color = if (selected) colors.accent else colors.textPrimary),
            maxLines = 1,
        )
    }
}

package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `PlaylistListRow` (library list view): 64 dp, a 48 dp radius-10 cover
 * (`surfaceSunken` + `queue_music` when none), the name (`textBody`) and [subtitle]
 * (`textCaption` secondary), the always-present 40 dp `more_vert` overflow button that
 * opens the [PlaylistContextMenu] below itself, and, when [reorderable] and
 * [controlsRevealed], a 40 dp drag grip left of it.
 *
 * Tap → [onClick]; long press / right click toggles the grip ([onRevealToggle]) when
 * reorderable, else opens the menu. Pressing the grip calls [onReorderStart] with the grab
 * y in the row. [dragging] (the floating copy) scales 1.03 on a raised fill with a 2 dp
 * accent outline.
 */
@Composable
fun PlaylistListRow(
    bridge: PlayerBridge,
    playlist: PlaylistItem,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentInset: Dp = 12.dp,
    reorderable: Boolean = false,
    controlsRevealed: Boolean = true,
    onRevealToggle: () -> Unit = {},
    onReorderStart: (grabOffsetY: Float) -> Unit = {},
    dragging: Boolean = false,
    onDelete: () -> Unit = {},
    onUnsubscribe: () -> Unit = {},
    onHide: (() -> Unit)? = null,
) {
    val colors = Ui.colors
    var menuOpen by remember(playlist.id) { mutableStateOf(false) }
    var menuPoint by remember(playlist.id) { mutableStateOf<DpOffset?>(null) }
    val density = LocalDensity.current
    val reorderStart by rememberUpdatedState(onReorderStart)
    val scale by animateFloatAsState(
        if (dragging) 1.03f else 1f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "playlistRowScale",
    )
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(Ui.rowHeight)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        val w = maxWidth
        val h = Ui.rowHeight
        val washX = if (contentInset > 4.dp) contentInset - 4.dp else 0.dp
        val washW = if (w > washX * 2) w - washX * 2 else 0.dp
        val washShape = RoundedCornerShape(Ui.radiusMd)
        if (dragging) {
            Box(
                Modifier
                    .offset(washX, 4.dp)
                    .size(washW, h - 8.dp)
                    .background(colors.surfaceRaised, washShape)
                    .border(2.dp, colors.accent, washShape),
            )
        }
        val coverShape = RoundedCornerShape(Ui.radiusSm)
        val model = remember(playlist.cover) { coverModel(playlist.cover) }
        Box(Modifier.offset(contentInset, (h - 48.dp) / 2).size(48.dp)) {
            if (model == null) {
                Box(Modifier.size(48.dp).background(colors.surfaceSunken, coverShape), contentAlignment = Alignment.Center) {
                    Glyph("queue_music", size = Ui.iconSize, color = colors.textTertiary)
                }
            } else {
                AsyncImage(model, null, Modifier.size(48.dp).clip(coverShape), contentScale = ContentScale.Fit)
            }
        }
        val rightReserve = contentInset + 44.dp + if (reorderable) 44.dp else 0.dp
        val nameX = contentInset + 48.dp + Ui.space3
        val textW = (w - nameX - rightReserve).let { if (it > 0.dp) it else 0.dp }
        BasicText(
            playlist.name,
            Modifier.offset(nameX, h / 2 - 21.dp).width(textW),
            style = uiText(Ui.textBody, color = colors.textPrimary),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            subtitle,
            Modifier.offset(nameX, h / 2 + 3.dp).width(textW),
            style = uiText(Ui.textCaption, color = colors.textSecondary),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        val overflowX = w - contentInset - 40.dp + 8.dp
        val overflowY = (h - 40.dp) / 2
        if (!dragging) {
            val rowSource = remember { MutableInteractionSource() }
            val hold: (androidx.compose.ui.geometry.Offset) -> Unit = { p ->
                if (reorderable) {
                    onRevealToggle()
                } else {
                    menuPoint = with(density) {
                        DpOffset(washX - overflowX + p.x.toDp(), 4.dp - overflowY + p.y.toDp())
                    }
                    menuOpen = true
                }
            }
            Box(
                Modifier
                    .offset(washX, 4.dp)
                    .size(washW, h - 8.dp)
                    .stateLayer(rowSource, colors.textPrimary, washShape)
                    .rippleGestures(rowSource, longPressEnabled = true, onLongPress = hold, onContextMenu = hold, onClick = onClick),
            )
        }
        val overflowSource = remember { MutableInteractionSource() }
        val overflowHovered by overflowSource.collectIsHoveredAsState()
        val overflowPressed by overflowSource.collectIsPressedAsState()
        val actionsLabel = bridge.text("library.playlistActions")
        Box(
            Modifier
                .offset(overflowX, overflowY)
                .size(40.dp)
                .hoverable(overflowSource)
                .semantics { contentDescription = actionsLabel }
                .clickable(overflowSource, indication = null) {
                    if (!dragging) {
                        menuPoint = null
                        menuOpen = true
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (overflowHovered || overflowPressed) {
                Box(Modifier.size(40.dp).background(if (overflowPressed) colors.surfacePressed else colors.surfaceHover, CircleShape))
            }
            Glyph("more_vert", size = Ui.iconSize, color = if (overflowPressed) colors.accent else colors.textSecondary)
            Box(Modifier.matchParentSize()) {
                PlaylistContextMenu(
                    bridge = bridge,
                    playlist = playlist,
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    onOpen = onClick,
                    point = menuPoint,
                    onDelete = onDelete,
                    onUnsubscribe = onUnsubscribe,
                    onHide = onHide,
                )
            }
        }
        if (reorderable && controlsRevealed) {
            Box(
                Modifier
                    .offset(overflowX - 40.dp - Ui.space1, (h - 40.dp) / 2)
                    .size(40.dp)
                    .then(
                        if (dragging) Modifier else Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                reorderStart(((h - 40.dp) / 2).toPx() + down.position.y)
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Glyph("drag_handle", size = Ui.iconSize, color = colors.textSecondary)
            }
        }
    }
}

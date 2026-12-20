package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `PlaylistCard`, the playlist tile of the home, search, artist and library grids:
 * a square radius-14 cover ([CardMetrics.coverIconSize] `queue_music` placeholder), the
 * name (two lines when the caption slot allows) and one subtitle line: song count, else
 * play count (亿 / 万), else "empty", plus " · sourceName" when set. A framing hover wash,
 * press scale 0.97, lifted scale 1.05 while [dragging] (140 ms OutCubic).
 *
 * Not [reorderable]: tap → [onClick]; long press / right click opens [PlaylistContextMenu]
 * at the press point. [reorderable] (library): a 480 ms hold that has not moved 10 dp
 * and is not during a scroll ([isScrolling]) calls [onReorderStart] with the grab point in
 * the card (the grid then carries it); a plain tap clicks. [showOverflow] adds the 32 dp
 * scrim `more_vert` button at the top-right that opens the menu below itself.
 *
 * The card is [tile] wide and `tile + textSlot` tall ([cardHeight]).
 */
@Composable
fun PlaylistCard(
    bridge: PlayerBridge,
    playlist: PlaylistItem,
    tile: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: () -> Unit = {},
    onUnsubscribe: () -> Unit = {},
    onHide: (() -> Unit)? = null,
    coverDeferMs: Int = 0,
    showOverflow: Boolean = false,
    reorderable: Boolean = false,
    dragging: Boolean = false,
    isScrolling: () -> Boolean = { false },
    onReorderStart: (grabOffset: Offset) -> Unit = {},
) {
    val colors = Ui.colors
    val metrics = remember(tile) { CardMetrics(tile) }
    val titleStyle = uiText(metrics.titleSize, color = colors.textPrimary)
    val subtitleStyle = uiText(metrics.subtitleSize, color = colors.textSecondary)
    val titleLines = cardTitleLines(metrics, titleStyle, subtitleStyle)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    var menuOpen by remember(playlist.id) { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(DpOffset.Zero) }
    val density = LocalDensity.current
    val click by rememberUpdatedState(onClick)
    val reorderStart by rememberUpdatedState(onReorderStart)
    val scrolling by rememberUpdatedState(isScrolling)

    val scale by animateFloatAsState(
        when {
            dragging -> 1.05f
            pressed && !reorderable -> 0.97f
            else -> 1f
        },
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "playlistCardScale",
    )
    val subtitle = playlistSubtitle(bridge, playlist)

    Box(modifier.size(tile, metrics.cardHeight)) {
        Box(
            Modifier.matchParentSize()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .cardWash(hovered, dragging),
        ) {
            Column(Modifier.matchParentSize()) {
                CoverImage(
                    playlist.cover,
                    Modifier.size(tile),
                    radius = Ui.radiusMd,
                    icon = "queue_music",
                    iconSize = metrics.coverIconSize,
                    fadeIn = !dragging,
                    deferMs = coverDeferMs,
                )
                Spacer(Modifier.height(metrics.textGap))
                BasicText(
                    playlist.name,
                    Modifier.fillMaxWidth(),
                    style = titleStyle,
                    maxLines = titleLines,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    subtitle,
                    Modifier.fillMaxWidth(),
                    style = subtitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!dragging) {
                val shape = RoundedCornerShape(Ui.radiusMd)
                val gestures = if (!reorderable) {
                    Modifier
                        .stateLayer(source, colors.textPrimary, shape)
                        .rippleGestures(
                            source,
                            longPressEnabled = true,
                            onLongPress = { p ->
                                menuOffset = with(density) { DpOffset(p.x.toDp(), p.y.toDp()) }
                                menuOpen = true
                            },
                            onClick = onClick,
                        )
                } else {
                    Modifier
                        .hoverable(source)
                        .pointerInput(playlist.id) {
                            val slop = 10.dp.toPx()
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var active = true
                                var fired = false
                                var finished = false
                                while (!finished) {
                                    val event = (try {
                                        if (active && !fired) {
                                            val elapsed = currentEvent.changes.first().uptimeMillis - down.uptimeMillis
                                            withTimeout((LongPressMs - elapsed).coerceAtLeast(1L)) {
                                                awaitPointerEvent(PointerEventPass.Main)
                                            }
                                        } else awaitPointerEvent(PointerEventPass.Main)
                                    } catch (_: PointerEventTimeoutCancellationException) {
                                        if (scrolling()) {
                                            active = false
                                        } else {
                                            fired = true
                                            reorderStart(down.position)
                                            finished = true
                                        }
                                        null
                                    }) ?: continue
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                                    if (!change.pressed) {
                                        val valid = active && !change.isConsumed && !scrolling()
                                        finished = true
                                        if (valid) click()
                                    } else if (change.isConsumed) {
                                        active = false
                                    } else if (active && (change.position - down.position).getDistance() > slop) {
                                        active = false
                                    }
                                }
                            }
                        }
                }
                Box(Modifier.matchParentSize().then(gestures))
                if (showOverflow) {
                    val actionsLabel = bridge.text("library.playlistActions")
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = Ui.space2, end = Ui.space2)
                            .size(32.dp)
                            .background(colors.scrim, CircleShape)
                            .semantics { contentDescription = actionsLabel }
                            .clickable(remember { MutableInteractionSource() }, indication = null) {
                                menuOffset = DpOffset(tile - 32.dp - Ui.space2, Ui.space2 + 32.dp)
                                menuOpen = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph("more_vert", size = 18.dp, color = Color.White)
                    }
                }
            }
        }
        if (!dragging) {
            // The popup anchor must not move when a long press releases the visual scale.
            PlaylistContextMenu(
                bridge = bridge,
                playlist = playlist,
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                onOpen = { click() },
                point = menuOffset,
                onDelete = onDelete,
                onUnsubscribe = onUnsubscribe,
                onHide = onHide,
            )
        }
    }
}

/** PlaylistCard's caption: song count, else play count (亿 / 万 / plain), else "empty"; plus " · sourceName". */
@Composable
internal fun playlistSubtitle(bridge: PlayerBridge, playlist: PlaylistItem): String {
    val count = playlist.trackCount
    val plays = playlist.playCount
    val base = when {
        count > 0 -> bridge.text("common.songCount", count)
        plays >= 100_000_000L -> bridge.text("common.playCountYi", fixed1(plays / 100_000_000.0))
        plays >= 10_000L -> bridge.text("common.playCountWan", kotlin.math.round(plays / 10_000.0).toLong())
        plays > 0 -> bridge.text("common.playCount", plays)
        else -> bridge.text("common.songCountEmpty")
    }
    return if (playlist.sourceName.isNotEmpty()) "$base · ${playlist.sourceName}" else base
}

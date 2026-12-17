package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlin.math.max
import kotlin.math.min

/**
 * The QML `SongRow`: one 64 dp song row with explicit geometry.
 *
 * Content starts [contentInset] in from both edges: a 48 dp cover (radius 10; a
 * `surfaceSunken` + `music_note` placeholder; [SongItem.coverThumbPath] only) with the
 * now-playing veil ([highlighted]: `equalizer`), the [offlineReady] badge or the select
 * mark; title (`textBody`, accent + bold when emphasised) and artist (`textCaption`);
 * the source [tag] badge; the duration (wide rows, ≥ 600 dp); then the trailing slots,
 * right to left: remove 40 ([removable]), drag grip 44 ([reorderable] and
 * [controlsRevealed]) or the desktop hover "more" button 40, download 36, like 36.
 * An inset radius-14 wash marks playing / selected rows ([selectMode] makes the selection
 * the only emphasis) and the carried row ([dragging]: raised fill + 2 dp accent outline).
 *
 * Gestures: tap plays ([onClick]) or toggles the selection; long press / right click opens
 * the [SongContextMenu] at the press point, or, for reorderable rows with [revealOnHold],
 * toggles the grip ([onRevealToggle]). [hasMenu] = the row has a menu target at all (QML
 * `song !== null`); [menuEnabled] = it may open now. Desktop: the artist line links to the
 * artist (picker for several), and "more" fades in on hover. Pressing the grip calls
 * [onReorderStart] with the grab y inside the row; the list carries the drag from there.
 */
@Composable
fun SongRow(
    bridge: PlayerBridge,
    song: SongItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    highlighted: Boolean = false,
    contentInset: Dp = 12.dp,
    showDuration: Boolean = true,
    tag: String = song.kindLabel,
    removable: Boolean = false,
    onRemove: () -> Unit = {},
    selectMode: Boolean = false,
    selected: Boolean = false,
    onSelectionToggle: () -> Unit = {},
    reorderable: Boolean = false,
    controlsRevealed: Boolean = true,
    revealOnHold: Boolean = true,
    onRevealToggle: () -> Unit = {},
    onReorderStart: (grabOffsetY: Float) -> Unit = {},
    dragging: Boolean = false,
    hasMenu: Boolean = true,
    menuEnabled: Boolean = hasMenu,
    inOwnedPlaylist: Boolean = false,
    inCacheList: Boolean = false,
    inQueue: Boolean = false,
    queueIndex: Int = -1,
    offlineReady: Boolean = false,
    showLikeButton: Boolean = false,
    likeable: Boolean = true,
    liked: Boolean = false,
    onLikeToggle: () -> Unit = {},
    showDownloadButton: Boolean = false,
    onDownload: () -> Unit = {},
    onMenuDownload: () -> Unit = {},
    cardStyle: Boolean = false,
) {
    val colors = Ui.colors
    val desktop = bridge.system.state.collectDerived { it.isDesktop }.value
    val density = LocalDensity.current
    val rowSource = remember { MutableInteractionSource() }
    val rowHovered by rowSource.collectIsHoveredAsState()
    var menuOpen by remember(song.key) { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(DpOffset.Zero) }
    val holdReveals = reorderable && revealOnHold
    val reorderStart by androidx.compose.runtime.rememberUpdatedState(onReorderStart)

    BoxWithConstraints(modifier.fillMaxWidth().height(Ui.rowHeight)) {
        val w = maxWidth
        val h = Ui.rowHeight
        // ---- trailing slot geometry (right to left) --------------------------------
        val wash = maxOf(0.dp, contentInset - 4.dp)
        val removeShown = removable && (!reorderable || controlsRevealed)
        val gripShown = reorderable && controlsRevealed
        val moreShown = desktop && menuEnabled && hasMenu && !selectMode && !gripShown && !dragging
        val rightEdge = w - contentInset
        val removeX = rightEdge - 40.dp
        val slot2Right = if (removable) removeX else rightEdge
        val slot2X = slot2Right - 44.dp
        val downloadRight = if (gripShown || moreShown || (desktop && hasMenu && !dragging)) slot2X else slot2Right
        val downloadShown = showDownloadButton && !selectMode
        val downloadX = downloadRight - 36.dp
        val likeRight = if (downloadShown) downloadX else downloadRight
        val likeX = likeRight - 36.dp
        val controlsLeft = if (showLikeButton) likeX else likeRight
        val durationShown = showDuration && song.durationMs > 0 && w >= Ui.compactMax
        val durationRight = controlsLeft - if (controlsLeft < rightEdge) 8.dp else 0.dp
        val durationX = durationRight - 48.dp
        val textX = contentInset + 48.dp + 14.dp
        val emphasized = if (selectMode) selected else highlighted
        val badgeRight = if (durationShown) durationX - 12.dp else durationRight - 4.dp
        val tagWidth = minOf(
            maxOf(36.dp, (tag.length * 12 + 16).dp),
            112.dp,
            maxOf(0.dp, badgeRight - textX - 100.dp),
        )
        val tagShown = tag.isNotEmpty() && !removable && tagWidth >= 32.dp
        val tagX = maxOf(0.dp, badgeRight - tagWidth)
        val textRight = when {
            tagShown -> tagX - 12.dp
            durationShown -> durationX - 16.dp
            else -> durationRight - 8.dp
        }
        val textWidth = maxOf(0.dp, textRight - textX)

        // ---- wash -------------------------------------------------------------------
        val washAlpha by animateFloatAsState(
            if (dragging || emphasized) 1f else 0f,
            tween(Ui.motionFast, easing = Ui.easeEnter),
            label = "songRowWash",
        )
        val washShape = remember(cardStyle) { RoundedCornerShape(if (cardStyle) 16.dp else Ui.radiusMd) }
        val cardBoundsModifier = if (cardStyle) {
            Modifier.fillMaxSize()
        } else {
            Modifier.offset(wash, 4.dp).size(maxOf(0.dp, w - wash * 2), h - 8.dp)
        }
        if (cardStyle) {
            Box(Modifier.fillMaxSize().background(colors.surfaceRaised, washShape))
        }
        Box(
            cardBoundsModifier
                .alpha(washAlpha)
                .background(if (dragging) colors.surfaceRaised else colors.accentSoft, washShape)
                .then(if (dragging) Modifier.border(2.dp, colors.accent, washShape) else Modifier),
        )

        // ---- cover and overlays -----------------------------------------------------
        Box(Modifier.offset(contentInset, (h - 48.dp) / 2).size(48.dp)) {
            val coverShape = RoundedCornerShape(Ui.radiusSm)
            val thumb = song.coverThumbPath
            Box(Modifier.size(48.dp).background(colors.surfaceSunken, coverShape), contentAlignment = Alignment.Center) {
                if (!highlighted && thumb.isEmpty()) Glyph("music_note", size = 22.dp, color = colors.textTertiary)
            }
            run {
                val coverAlpha = remember { Animatable(if (thumb.isNotEmpty()) 1f else 0f) }
                LaunchedEffect(thumb) {
                    coverAlpha.animateTo(if (thumb.isNotEmpty()) 1f else 0f, tween(Ui.motionBase, easing = Ui.easeEnter))
                }
                val model = remember(thumb) { coverModel(thumb) }
                if (model != null) {
                    AsyncImage(
                        model,
                        null,
                        Modifier.size(48.dp).clip(coverShape).graphicsLayer { alpha = coverAlpha.value },
                        contentScale = ContentScale.Fit,
                    )
                }
            }
            if (highlighted && !selectMode) {
                Box(
                    Modifier.size(48.dp).background(
                        if (thumb.isEmpty()) Color.Transparent else colors.surfaceAlpha(0.6f),
                        coverShape,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph("equalizer", size = 24.dp, color = colors.accent)
                }
            }
            if (offlineReady && !selectMode) {
                Box(
                    Modifier
                        .offset(48.dp - 16.dp + 2.dp, 48.dp - 16.dp + 2.dp)
                        .size(16.dp)
                        .background(colors.accent, CircleShape)
                        .border(1.5.dp, colors.background, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph("check", size = 11.dp, color = colors.onAccent)
                }
            }
            if (selectMode) {
                Box(
                    Modifier
                        .offset(48.dp - 20.dp + 2.dp, 48.dp - 20.dp + 2.dp)
                        .size(20.dp)
                        .background(if (selected) colors.accent else colors.surfaceAlpha(0.7f), CircleShape)
                        .border(1.5.dp, if (selected) colors.background else colors.textSecondary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Glyph("check", size = 13.dp, color = colors.onAccent)
                }
            }
        }

        // ---- text ---------------------------------------------------------------------
        BasicText(
            song.title,
            Modifier.offset(textX, h / 2 - 21.dp).width(textWidth),
            style = uiText(Ui.textBody, bold = emphasized, color = if (emphasized) colors.hint else colors.textPrimary).let {
                if (dev.t1m3.qplayer.app.LocalClaudeDesign.current) it.copy(fontFamily = dev.t1m3.qplayer.app.design.LocalClaudeSerif.current) else it
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        val hasArtistLink = song.artistIdsCsv.isNotEmpty() || song.artistLinkId.isNotEmpty()
        val linkEnabled = desktop && !selectMode && hasArtistLink
        val artistSource = remember { MutableInteractionSource() }
        val artistHovered by artistSource.collectIsHoveredAsState()
        val artistStyle = uiText(
            Ui.textCaption,
            color = if (hasArtistLink && linkEnabled && artistHovered) colors.hint else colors.textSecondary,
        )
        BasicText(
            song.artist,
            Modifier.offset(textX, h / 2 + 3.dp).width(textWidth),
            style = artistStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        if (durationShown) {
            BasicText(
                Ui.formatTime(song.durationMs),
                Modifier.offset(durationX, h / 2 - 9.dp).width(48.dp),
                style = uiText(Ui.textCaption, color = colors.textTertiary).copy(textAlign = TextAlign.End),
                maxLines = 1,
            )
        }
        if (tagShown) {
            Box(
                Modifier
                    .offset(tagX, (h - 20.dp) / 2)
                    .size(tagWidth, 20.dp)
                    .background(colors.surfaceSunken, CircleShape)
                    .border(1.dp, colors.hairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    tag,
                    Modifier.width(maxOf(0.dp, tagWidth - 16.dp)),
                    style = uiText(Ui.textMicro, color = colors.textSecondary).copy(textAlign = TextAlign.Center),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // ---- row tap / hold (clipped to the wash) ----------------------------------------
        val longPressEnabled = holdReveals || (menuEnabled && hasMenu)
        val hold: (androidx.compose.ui.geometry.Offset) -> Unit = { p ->
            when {
                selectMode -> onSelectionToggle()
                holdReveals -> onRevealToggle()
                menuEnabled && hasMenu -> {
                    menuOffset = with(density) { DpOffset(wash + p.x.toDp(), 4.dp + p.y.toDp()) }
                    menuOpen = true
                }
            }
        }
        Box(
            Modifier
                .offset(wash, 4.dp)
                .size(maxOf(0.dp, w - wash * 2), h - 8.dp)
                .stateLayer(rowSource, colors.textPrimary, washShape, enabled = !dragging)
                .rippleGestures(
                    rowSource,
                    enabled = !dragging,
                    longPressEnabled = longPressEnabled,
                    onLongPress = hold,
                    onContextMenu = hold,
                ) { if (selectMode) onSelectionToggle() else onClick() },
        )

        // ---- desktop artist link (only over the painted text) ---------------------------
        if (linkEnabled) {
            val measurer = rememberTextMeasurer()
            val artistWidth = remember(song.artist, artistStyle.fontSize, artistStyle.fontFamily) {
                with(density) { measurer.measure(song.artist, artistStyle, maxLines = 1).size.width.toDp() }
            }
            Box(
                Modifier
                    .offset(textX, h / 2 + 3.dp)
                    .size(min(textWidth.value, artistWidth.value).dp, 18.dp)
                    .hoverable(artistSource)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(artistSource, indication = null) {
                        bridge.navigation.openSongArtists(song)
                    },
            )
        }

        // ---- trailing controls ---------------------------------------------------------
        if (gripShown) {
            Box(
                Modifier
                    .offset(maxOf(0.dp, slot2X), (h - 44.dp) / 2)
                    .size(44.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            reorderStart(((h - 44.dp) / 2).toPx() + down.position.y)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Glyph("drag_handle", size = 22.dp, color = colors.textSecondary)
            }
        }
        if (moreShown) {
            val moreSource = remember { MutableInteractionSource() }
            val moreHovered by moreSource.collectIsHoveredAsState()
            val moreAlpha by animateFloatAsState(
                if (rowHovered || moreHovered || menuOpen) 1f else 0f,
                tween(Ui.motionFast, easing = Ui.easeEnter),
                label = "songRowMore",
            )
            val moreX = maxOf(0.dp, slot2X + 2.dp)
            GlyphIconButton(
                "more_horiz",
                onClick = {
                    menuOffset = DpOffset(moreX, (h - 40.dp) / 2 + 40.dp)
                    menuOpen = true
                },
                modifier = Modifier.offset(moreX, (h - 40.dp) / 2).alpha(moreAlpha),
                contentColor = colors.textSecondary,
                interactionSource = moreSource,
            )
        }
        if (removable) {
            val removeSource = remember { MutableInteractionSource() }
            val removeHovered by removeSource.collectIsHoveredAsState()
            val removePressed by removeSource.collectIsPressedAsState()
            Box(
                Modifier
                    .offset(maxOf(0.dp, removeX), (h - 40.dp) / 2)
                    .size(40.dp)
                    .alpha(if (removeShown) 1f else 0f)
                    .then(
                        if (removeShown) {
                            Modifier
                                .hoverable(removeSource)
                                .clickable(removeSource, indication = null, onClick = onRemove)
                        } else Modifier,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (removeHovered) Box(Modifier.size(40.dp).background(colors.surfaceHover, CircleShape))
                Glyph("close", size = 22.dp, color = if (removePressed) colors.accent else colors.textSecondary)
            }
        }
        if (showLikeButton) {
            GlyphIconButton(
                if (liked) "favorite" else "favorite_border",
                onClick = onLikeToggle,
                modifier = Modifier.offset(maxOf(0.dp, likeX), (h - 36.dp) / 2),
                enabled = likeable,
                width = 36.dp,
                height = 36.dp,
                contentColor = if (liked) colors.like else colors.textSecondary,
            )
        }
        if (downloadShown) {
            GlyphIconButton(
                "download",
                onClick = onDownload,
                modifier = Modifier.offset(maxOf(0.dp, downloadX), (h - 36.dp) / 2),
                width = 36.dp,
                height = 36.dp,
                contentColor = colors.textSecondary,
            )
        }

        if (hasMenu) {
            SongContextMenu(
                bridge = bridge,
                song = song,
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                point = menuOffset,
                inOwnedPlaylist = inOwnedPlaylist,
                inCacheList = inCacheList,
                inQueue = inQueue,
                queueIndex = queueIndex,
                onDownloadChosen = onMenuDownload,
            )
        }
    }
}

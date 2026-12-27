package dev.t1m3.qplayer.app.pages.detail

import dev.t1m3.qplayer.app.components.textInputFocus
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import kotlin.math.roundToInt

/** Where the hero title ends in content coordinates (QML `heroTitleBottom`). */
internal fun heroTitleBottom(width: Dp, subtitle: String, meta: String): Dp {
    val compact = width < Ui.compactMax
    return if (compact) {
        val titleLine = (Ui.textTitle1.value * 1.3f).roundToInt()
        Ui.headerHeight + 8.dp + Ui.heroCoverCompact + 18.dp + (titleLine * 2).dp
    } else {
        Ui.headerHeight + 8.dp + Ui.heroCoverWide - Ui.iconButton - 18.dp -
            (if (meta.isNotEmpty()) 20.dp else 0.dp) - (if (subtitle.isNotEmpty()) 24.dp else 0.dp)
    }
}

/** QML `titleProgress`: the RouteHeader title fades in over 28 dp as the hero title slides under it. */
internal fun titleProgress(contentY: Dp, titleBottom: Dp): Float =
    ((contentY - (titleBottom - Ui.headerHeight - 16.dp)) / 28.dp).coerceIn(0f, 1f)

/** `MouseArea { anchors.fill: parent }`: swallows taps on empty areas. */
internal fun Modifier.swallowTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** The 64 dp header area that stops taps from reaching hero controls scrolled underneath. */
@Composable
internal fun HeaderTapBlocker() {
    Box(Modifier.fillMaxWidth().height(Ui.headerHeight).swallowTaps())
}

/** miuix `LoadingIndicator`: 20 dp, stroke 2, primary. */
@Composable
internal fun LoadingIndicator(modifier: Modifier = Modifier) {
    InfiniteProgressIndicator(modifier = modifier, color = Ui.colors.accent, size = 20.dp, strokeWidth = 2.dp)
}

/** Detail-page list opacity: 0 while loading, 260 ms OutCubic. */
@Composable
internal fun listAlpha(hidden: Boolean): Float {
    val a by animateFloatAsState(if (hidden) 0f else 1f, tween(Ui.motionSlow, easing = Ui.easeEnter))
    return a
}

/**
 * The in-playlist filter field (PlaylistDetail / LocalPlaylist): radius 28, surfaceRaised,
 * `playlist.searchInside`, a search glyph; full width compact, at most 420 wide.
 */
@Composable
internal fun FilterField(
    bridge: PlayerBridge,
    text: String,
    onTextChange: (String) -> Unit,
    enabled: Boolean,
    width: Dp,
    modifier: Modifier = Modifier,
    label: String = bridge.text("playlist.searchInside"),
    clearable: Boolean = false,
) {
    val colors = Ui.colors
    TextField(
        value = text,
        onValueChange = onTextChange,
        modifier = modifier.textInputFocus().width(width),
        colors = TextFieldDefaults.textFieldColors(backgroundColor = colors.surfaceRaised, labelColor = colors.textSecondary),
        cornerRadius = Ui.radiusXl,
        label = label,
        enabled = enabled,
        singleLine = true,
        leadingIcon = {
            Glyph("search", Modifier.padding(start = 16.dp, end = 8.dp), size = 22.dp, color = colors.textSecondary)
        },
        trailingIcon = if (clearable && enabled && text.isNotEmpty()) {
            {
                val clearLabel = bridge.text("common.clearSearch")
                GlyphIconButton(
                    icon = "close",
                    onClick = { onTextChange("") },
                    modifier = Modifier.semantics { contentDescription = clearLabel },
                )
            }
        } else null,
    )
}

/** Filter field width: `compact ? w − 2g : min(420, w − 2g)`. */
internal fun filterWidth(width: Dp): Dp {
    val g = Ui.gutter(width)
    val full = (width - g * 2).coerceAtLeast(0.dp)
    return if (width < Ui.compactMax) full else minOf(420.dp, full)
}

/** Cover rect of the [HeroHeader] at [width]: (x, y, size). */
internal fun heroCoverRect(width: Dp): Triple<Dp, Dp, Dp> {
    val compact = width < Ui.compactMax
    val size = if (compact) Ui.heroCoverCompact else Ui.heroCoverWide
    val x = if (compact) (width - size) / 2 else Ui.gutter(width)
    return Triple(x, Ui.headerHeight + 8.dp, size)
}

/**
 * Hover veil over the hero cover: `surfaceAlpha(0.65)`, radius 20, 140 ms fade, 36 dp
 * `edit` glyph; pointing hand; click → [onClick]. [content] hosts an anchored menu.
 */
@Composable
internal fun CoverEditOverlay(
    width: Dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit = {},
) {
    val (x, y, size) = heroCoverRect(width)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val alpha by animateFloatAsState(if (hovered) 1f else 0f, tween(Ui.motionFast, easing = Ui.easeEnter))
    Box(
        Modifier
            .offset(x, y)
            .size(size)
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
                .clip(RoundedCornerShape(Ui.radiusLg)).background(Ui.colors.surfaceAlpha(0.65f)),
            contentAlignment = Alignment.Center,
        ) {
            Glyph("edit", size = 36.dp, color = Ui.colors.textPrimary)
        }
        content()
    }
}

/**
 * The floating batch bar while selecting: min(560, w − 2g) × 56, radius 28,
 * surfaceRaised with a hairline border; count text and done_all / heart_minus / download /
 * delete. Download opens one quality dialog for every selected online song.
 */
@Composable
internal fun SelectBar(
    bridge: PlayerBridge,
    count: Int,
    allLiked: Boolean,
    showDelete: Boolean,
    onSelectAll: () -> Unit,
    onUnlike: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val shape = RoundedCornerShape(Ui.radiusXl)
    Row(
        modifier
            .height(56.dp)
            .clip(shape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.hairline, shape)
            .swallowTaps()
            .padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            bridge.text("playlist.selectCount", count),
            Modifier.weight(1f).padding(end = 8.dp),
            style = uiText(Ui.textCallout, bold = true, color = colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.height(Ui.iconButton), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            GlyphIconButton("done_all", onSelectAll)
            if (allLiked) GlyphIconButton("heart_minus", onUnlike)
            GlyphIconButton("download", onDownload, enabled = count > 0)
            if (showDelete) {
                val enabled = count > 0
                GlyphIconButton(
                    "delete",
                    onDelete,
                    enabled = enabled,
                    contentColor = if (enabled) colors.danger else Color.Unspecified,
                )
            }
        }
    }
}

/** Select bar geometry from the QML: width and bottom offset. */
internal fun selectBarWidth(width: Dp): Dp = minOf(560.dp, width - Ui.gutter(width) * 2).coerceAtLeast(0.dp)

/** "No matches" line under the header: textBody secondary, centred. */
@Composable
internal fun NoMatchesText(bridge: PlayerBridge, modifier: Modifier = Modifier) {
    BasicText(
        bridge.text("playlist.noMatches"),
        modifier,
        style = uiText(Ui.textBody, color = Ui.colors.textSecondary)
            .copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
    )
}

/**
 * Follow-menu entries: every local playlist with its follow state, then a separator
 * and "new playlist".
 */
internal suspend fun followMenuEntries(bridge: PlayerBridge, sourceId: String): List<MenuEntry> {
    val library = bridge.library
    val lists = library.state.value.localPlaylists
    val items = ArrayList<MenuEntry>(lists.size + 2)
    for (pl in lists) {
        val pid = pl.id
        val followed = library.isSourcePlaylistFollowed(pid, sourceId)
        items += MenuEntry.Item(
            text = pl.name,
            icon = "queue_music",
            selected = followed,
            action = {
                if (followed) library.unfollowSourcePlaylist(pid, sourceId)
                else library.followSourcePlaylist(pid, sourceId)
            },
        )
    }
    if (lists.isNotEmpty()) items += MenuEntry.Separator
    items += MenuEntry.Item(
        text = bridge.text("playlist.local.newPlaylist"),
        icon = "playlist_add",
        action = { library.followSourcePlaylistInNewLocalPlaylist(sourceId) },
    )
    return items
}

/** Compact title block text: title (textTitle1 / textDisplay bold) and a callout caption 2 dp below. */
@Composable
internal fun TitleCaption(title: String, caption: String, compact: Boolean, modifier: Modifier = Modifier) {
    val colors = Ui.colors
    Column(modifier) {
        BasicText(
            title,
            style = uiText(if (compact) Ui.textTitle1 else Ui.textDisplay, bold = true, color = colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        BasicText(
            caption,
            style = uiText(Ui.textCallout, color = colors.textSecondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

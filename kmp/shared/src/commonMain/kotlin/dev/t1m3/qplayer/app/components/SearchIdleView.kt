package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import kotlin.math.ceil

private val ChipHeight = 36.dp
private val ChipPadStart = 14.dp
private val ChipClose = 34.dp
private val HotRowHeight = 48.dp
private const val CollapsedRows = 2

/**
 * The QML `SearchIdleView`, the search page body while the query is empty:
 * - recent searches as removable chips (36 dp, `surfaceRaised` pills; the close area turns
 *   danger on hover and removes the entry), wrapping into rows and collapsed to two rows
 *   behind an expand / collapse toggle (rotating arrow, 200 ms), under a "history" header
 *   with a clear action;
 * - the hot-search ranking, 48 dp rows, column-major in two columns from 560 dp of
 *   content, accent bold numerals for the top three;
 * - an [EmptyState] when both are empty.
 *
 * Choosing a chip or a hot row calls [onKeywordChosen]. [pad] is the side padding,
 * [scrollState] the scroller (its value is the QML `contentY`).
 */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun SearchIdleView(
    bridge: PlayerBridge,
    onKeywordChosen: (String) -> Unit,
    modifier: Modifier = Modifier,
    pad: Dp = Ui.space4,
    bottomContentInset: Dp = 0.dp,
    scrollState: ScrollState = rememberScrollState(),
) {
    val colors = Ui.colors
    val history by bridge.search.state.collectDerived { it.history }
    val hot by bridge.search.state.collectDerived { it.hotSearches }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val choose: (String) -> Unit = { if (it.isNotEmpty()) onKeywordChosen(it) }
    val chipStyle = uiText(Ui.textCallout, color = colors.textPrimary)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier) {
        val contentW = maxOf(0.dp, maxWidth - pad * 2)
        val hasHistory = history.isNotEmpty()
        if (!hasHistory && hot.isEmpty()) {
            EmptyState(
                icon = "search",
                title = bridge.text("nav.search"),
                message = bridge.text("search.empty.desc"),
            )
        }

        // ---- chip flow (QML chipLayout) -------------------------------------------------
        val labelWidths = remember(history, chipStyle, density) {
            history.map { with(density) { measurer.measure(it, chipStyle, maxLines = 1).size.width.toDp() } }
        }
        val xs = ArrayList<Dp>(history.size)
        val ys = ArrayList<Dp>(history.size)
        val ws = ArrayList<Dp>(history.size)
        var x = 0.dp
        var row = 0
        for (i in history.indices) {
            val cw = minOf(contentW, labelWidths[i] + ChipPadStart + ChipClose)
            if (x > 0.dp && x + cw > contentW) {
                row++
                x = 0.dp
            }
            xs += x
            ys += (ChipHeight + Ui.space2) * row
            ws += cw
            x += cw + Ui.space2
        }
        val rows = if (hasHistory) row + 1 else 0
        val canExpand = rows > CollapsedRows
        val shownRows = if (expanded) rows else minOf(rows, CollapsedRows)
        val chipsH = if (shownRows > 0) ChipHeight * shownRows + Ui.space2 * (shownRows - 1) else 0.dp

        // ---- vertical rhythm ---------------------------------------------------------------
        val histHdrY = Ui.space1
        val chipsY = histHdrY + 40.dp + Ui.space1
        val toggleY = chipsY + chipsH + Ui.space1
        val toggleH = if (canExpand) 36.dp else 0.dp
        val histBlockH = if (hasHistory) toggleY + toggleH else 0.dp
        val hotHdrY = if (hasHistory) histBlockH + Ui.space4 else Ui.space1
        val hotRowsY = hotHdrY + 40.dp + Ui.space1
        val hotCols = if (contentW >= 560.dp) 2 else 1
        val hotPerCol = ceil(hot.size / hotCols.toFloat()).toInt().coerceAtLeast(1)
        val hotColGap = Ui.space6
        val hotColW = (contentW - hotColGap * (hotCols - 1)) / hotCols
        val totalH = (if (hot.isNotEmpty()) hotRowsY + HotRowHeight * ceil(hot.size / hotCols.toFloat()).toInt() else histBlockH) + Ui.space4

        Box(
            Modifier
                .fillMaxSize()
                .verticalScrollBar(scrollState, trackPadding = androidx.compose.foundation.layout.PaddingValues(bottom = bottomContentInset)).smoothWheel(scrollState).verticalScroll(scrollState),
        ) {
            Box(Modifier.fillMaxWidth().height(totalH + bottomContentInset)) {
                if (hasHistory) {
                    SectionHeader(
                        bridge.text("search.history"),
                        Modifier.offset(pad, histHdrY).width(contentW),
                        actionText = bridge.text("search.history.clear"),
                        onAction = { bridge.search.clearSearchHistory() },
                    )
                    Box(Modifier.offset(pad, chipsY).size(contentW, chipsH).clipToBounds()) {
                        history.forEachIndexed { i, keyword ->
                            HistoryChip(
                                keyword = keyword,
                                width = ws[i],
                                modifier = Modifier.offset(xs[i], ys[i]),
                                onOpen = { choose(keyword) },
                                onRemove = { bridge.search.removeSearchHistory(i) },
                            )
                        }
                    }
                    if (canExpand) {
                        ExpandToggle(
                            label = bridge.text(if (expanded) "common.collapse" else "search.expandMore"),
                            expanded = expanded,
                            modifier = Modifier.offset(pad - Ui.space2, toggleY),
                            onClick = { expanded = !expanded },
                        )
                    }
                }
                if (hot.isNotEmpty()) {
                    SectionHeader(bridge.text("search.hot"), Modifier.offset(pad, hotHdrY).width(contentW))
                    hot.forEachIndexed { i, keyword ->
                        val col = i / hotPerCol
                        val r = i % hotPerCol
                        HotRow(
                            rank = i,
                            keyword = keyword,
                            modifier = Modifier
                                .offset(pad - Ui.space2 + (hotColW + hotColGap) * col, hotRowsY + HotRowHeight * r)
                                .size(hotColW + Ui.space2 * 2, HotRowHeight),
                            onClick = { choose(keyword) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryChip(keyword: String, width: Dp, modifier: Modifier, onOpen: () -> Unit, onRemove: () -> Unit) {
    val colors = Ui.colors
    val openSource = remember { MutableInteractionSource() }
    val openHovered by openSource.collectIsHoveredAsState()
    val openPressed by openSource.collectIsPressedAsState()
    val removeSource = remember { MutableInteractionSource() }
    val removeHovered by removeSource.collectIsHoveredAsState()
    val washAlpha by animateFloatAsState(
        if (openHovered || openPressed) 1f else 0f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "chipWash",
    )
    Box(modifier.size(width, ChipHeight)) {
        Box(Modifier.matchParentSize().background(colors.surfaceRaised, CircleShape))
        Box(Modifier.matchParentSize().alpha(washAlpha).background(if (openPressed) colors.surfacePressed else colors.surfaceHover, CircleShape))
        BasicText(
            keyword,
            Modifier
                .align(Alignment.CenterStart)
                .offset(ChipPadStart, 0.dp)
                .width(maxOf(0.dp, width - ChipPadStart - ChipClose)),
            style = uiText(Ui.textCallout, color = colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Glyph(
            "close",
            Modifier.align(Alignment.CenterStart).offset(width - ChipClose + (ChipClose - 4.dp - 16.dp) / 2, 0.dp),
            size = 16.dp,
            color = if (removeHovered) colors.danger else colors.textTertiary,
        )
        Box(
            Modifier
                .size(maxOf(0.dp, width - ChipClose), ChipHeight)
                .hoverable(openSource)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(openSource, indication = null, onClick = onOpen),
        )
        Box(
            Modifier
                .offset(maxOf(0.dp, width - ChipClose), 0.dp)
                .size(ChipClose, ChipHeight)
                .hoverable(removeSource)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(removeSource, indication = null, onClick = onRemove),
        )
    }
}

@Composable
private fun ExpandToggle(label: String, expanded: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val washAlpha by animateFloatAsState(if (hovered) 1f else 0f, tween(Ui.motionFast, easing = Ui.easeEnter), label = "toggleWash")
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(Ui.motionBase, easing = Ui.easeEnter), label = "toggleArrow")
    Box(
        modifier
            .height(36.dp)
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, onClick = onClick),
    ) {
        Box(Modifier.matchParentSize().alpha(washAlpha).background(colors.surfaceHover, RoundedCornerShape(Ui.radiusSm)))
        androidx.compose.foundation.layout.Row(
            Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.layout.Spacer(Modifier.width(Ui.space2))
            Glyph("expand_more", Modifier.rotate(rotation), size = 18.dp, color = colors.textSecondary)
            androidx.compose.foundation.layout.Spacer(Modifier.width(Ui.space1))
            BasicText(label, style = uiText(Ui.textCallout, color = colors.textSecondary), maxLines = 1)
            androidx.compose.foundation.layout.Spacer(Modifier.width(Ui.space3))
        }
    }
}

@Composable
private fun HotRow(rank: Int, keyword: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val washAlpha by animateFloatAsState(
        if (hovered || pressed) 1f else 0f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "hotWash",
    )
    val top = rank < 3
    Box(
        modifier
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, onClick = onClick),
    ) {
        Box(Modifier.matchParentSize().alpha(washAlpha).background(if (pressed) colors.surfacePressed else colors.surfaceHover, RoundedCornerShape(Ui.radiusSm)))
        androidx.compose.foundation.layout.Row(
            Modifier.matchParentSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.layout.Spacer(Modifier.width(Ui.space2))
            BasicText(
                (rank + 1).toString(),
                Modifier.width(28.dp),
                style = uiText(Ui.textHeadline, bold = true, color = if (top) colors.accent else colors.textTertiary),
                maxLines = 1,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.width(Ui.space2))
            BasicText(
                keyword,
                Modifier.weight(1f),
                style = uiText(Ui.textBody, bold = top, color = colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.width(Ui.space2))
        }
    }
}

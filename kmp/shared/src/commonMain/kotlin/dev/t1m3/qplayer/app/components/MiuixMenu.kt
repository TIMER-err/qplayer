package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

/** One row of a [MiuixMenu] model (the QML `{text, icon, trailingText, trailingIcon, type, action, enabled, subItems}`). */
@Immutable
sealed interface MenuEntry {
    /**
     * A selectable row. [subItems] non-empty makes it open a cascading submenu (with a
     * chevron) instead of running [action].
     */
    data class Item(
        val text: String,
        val icon: String = "",
        val trailingText: String = "",
        val trailingIcon: String = "",
        val enabled: Boolean = true,
        val subItems: List<MenuEntry> = emptyList(),
        val action: () -> Unit = {},
    ) : MenuEntry

    /** A 9 dp hairline separator. */
    data object Separator : MenuEntry
}

/**
 * The QPlayer-patched QML miuix `Menu`: a popup [maxWidth] (264) wide, at most [maxHeight]
 * (420) tall (it scrolls past that), padded 6 top and bottom, on a radius-18
 * `surfaceContainer` card with a 1 dp outline-variant border and a soft drop shadow
 * ([outlined]: radius 14, the playlist-card variant). Rows are 44 dp with an inset
 * radius-10 hover/press highlight, 20 dp secondary icons, 15 sp labels, trailing text /
 * icon, and a chevron for submenus, which cascade from the row's right edge.
 *
 * Place it inside the anchor's layout (e.g. a Box around the anchor): [offset] is from the
 * anchor's top-left, as QML `open(anchor, x, y)`; the popup is clamped 8 dp inside the
 * window. Opens with scale 0.92→1 (180 ms) and fade (140 ms) from its top-left, closes
 * in 120 ms (InCubic) and stays drawn until then. Closes on an outside press, Esc/back,
 * or as soon as the anchor moves (a scroll underneath). Up/Down/Enter navigate.
 * Choosing an item runs its action, then [onDismissRequest].
 */
@Composable
fun MiuixMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    entries: List<MenuEntry>,
    offset: DpOffset = DpOffset.Zero,
    outlined: Boolean = false,
    maxWidth: Dp = 264.dp,
    maxHeight: Dp = 420.dp,
) {
    val dismiss by rememberUpdatedState(onDismissRequest)
    var anchorPos by remember { mutableStateOf(Offset.Unspecified) }
    var openedAt by remember { mutableStateOf(Offset.Unspecified) }
    LaunchedEffect(expanded) { openedAt = if (expanded) anchorPos else Offset.Unspecified }
    // Zero-size probe inside the anchor's layout: reads the anchor's (its parent's) window
    // origin, whatever the anchor's content alignment, and closes the menu when it moves.
    Box(
        Modifier.size(0.dp).onGloballyPositioned { coords ->
            val p = (coords.parentLayoutCoordinates ?: coords).positionInWindow()
            anchorPos = p
            val o = openedAt
            if (expanded && o != Offset.Unspecified && (abs(p.x - o.x) > 1f || abs(p.y - o.y) > 1f)) dismiss()
        },
    ) {
        val origin = openedAt.takeIf { it != Offset.Unspecified } ?: anchorPos
        MenuLevel(
            expanded = expanded,
            entries = entries,
            offset = offset,
            outlined = outlined,
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            onDismissRequest = { dismiss() },
            closeAll = { dismiss() },
            anchor = if (origin == Offset.Unspecified) null else IntOffset(origin.x.toInt(), origin.y.toInt()),
        )
    }
}

@Composable
private fun MenuLevel(
    expanded: Boolean,
    entries: List<MenuEntry>,
    offset: DpOffset,
    outlined: Boolean,
    maxWidth: Dp,
    maxHeight: Dp,
    onDismissRequest: () -> Unit,
    closeAll: () -> Unit,
    anchor: IntOffset? = null,
) {
    var showing by remember { mutableStateOf(false) }
    val scale = remember { Animatable(0.92f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        if (expanded) {
            showing = true
            coroutineScope {
                launch { scale.animateTo(1f, tween(180, easing = Ui.easeEnter)) }
                launch { alpha.animateTo(1f, tween(140, easing = Ui.easeEnter)) }
            }
        } else if (showing) {
            coroutineScope {
                launch { alpha.animateTo(0f, tween(120, easing = Ui.easeLeave)) }
                launch { scale.animateTo(0.95f, tween(120, easing = Ui.easeLeave)) }
            }
            showing = false
        }
    }
    if (!showing && !expanded) return

    val density = LocalDensity.current
    val provider = remember(offset, density, anchor) {
        MenuPositionProvider(
            with(density) { IntOffset(offset.x.roundToPx(), offset.y.roundToPx()) },
            with(density) { 8.dp.roundToPx() },
            anchor,
        )
    }
    val scheme = MiuixTheme.colorScheme
    val radius = if (outlined) 14.dp else 18.dp
    val shape = RoundedCornerShape(radius)
    var currentIndex by remember { mutableIntStateOf(-1) }
    var openSub by remember { mutableIntStateOf(-1) }
    LaunchedEffect(expanded) { if (expanded) { currentIndex = -1; openSub = -1 } }
    val focus = remember { FocusRequester() }
    val itemActions = remember(entries) { arrayOfNulls<() -> Unit>(entries.size) }

    fun move(step: Int) {
        if (entries.isEmpty()) return
        var index = currentIndex
        repeat(entries.size) {
            index = (index + step + entries.size) % entries.size
            val e = entries[index]
            if (e is MenuEntry.Item && e.enabled) {
                currentIndex = index
                return
            }
        }
    }

    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        BoxWithConstraints {
            val margin = 16.dp
            val width = min(maxWidth, maxOf(0.dp, this.maxWidth - margin))
            val height = min(maxHeight, maxOf(0.dp, this.maxHeight - margin))
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Box(
                Modifier
                    .width(width)
                    .heightIn(max = height)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                        this.alpha = alpha.value
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                    .dropShadow(shape, Shadow(radius = 24.dp, color = Color.Black, offset = DpOffset(0.dp, 3.dp), alpha = 0.28f))
                    .background(scheme.surfaceContainer, shape)
                    .border(1.dp, scheme.dividerLine, shape)
                    .clip(shape)
                    .focusRequester(focus)
                    .focusable()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.Escape -> { onDismissRequest(); true }
                            Key.DirectionDown -> { move(1); true }
                            Key.DirectionUp -> { move(-1); true }
                            Key.Enter, Key.NumPadEnter -> { itemActions.getOrNull(currentIndex)?.invoke(); true }
                            else -> false
                        }
                    },
            ) {
                MenuColumn(
                    entries = entries,
                    expanded = expanded,
                    currentIndex = currentIndex,
                    openSub = openSub,
                    outlined = outlined,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    itemActions = itemActions,
                    onOpenSub = { openSub = it },
                    closeAll = closeAll,
                )
            }
        }
    }
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
private fun MenuColumn(
    entries: List<MenuEntry>,
    expanded: Boolean,
    currentIndex: Int,
    openSub: Int,
    outlined: Boolean,
    maxWidth: Dp,
    maxHeight: Dp,
    itemActions: Array<(() -> Unit)?>,
    onOpenSub: (Int) -> Unit,
    closeAll: () -> Unit,
) {
    val scroll = rememberScrollState()
    val scheme = MiuixTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScrollBar(scroll).smoothWheel(scroll).verticalScroll(scroll)
            .padding(vertical = 6.dp),
    ) {
        entries.forEachIndexed { index, entry ->
            when (entry) {
                MenuEntry.Separator -> Box(Modifier.fillMaxWidth().height(9.dp)) {
                    Box(
                        Modifier
                            .padding(start = 14.dp, end = 14.dp, top = 4.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(scheme.dividerLine),
                    )
                }
                is MenuEntry.Item -> {
                    val hasSub = entry.subItems.isNotEmpty()
                    var itemWidth by remember { mutableIntStateOf(0) }
                    val activate: () -> Unit = {
                        if (expanded && entry.enabled) {
                            if (hasSub) onOpenSub(index) else {
                                entry.action()
                                closeAll()
                            }
                        }
                    }
                    itemActions[index] = activate
                    Box(Modifier.fillMaxWidth().height(44.dp).onSizeChanged { itemWidth = it.width }) {
                        MenuItemRow(entry, hasSub, selected = currentIndex == index, onActivate = activate)
                        if (hasSub) {
                            val density = LocalDensity.current
                            MenuLevel(
                                expanded = expanded && openSub == index,
                                entries = entry.subItems,
                                offset = with(density) { DpOffset(itemWidth.toDp() - 6.dp, (-6).dp) },
                                outlined = false,
                                maxWidth = maxWidth,
                                maxHeight = maxHeight,
                                onDismissRequest = { if (openSub == index) onOpenSub(-1) },
                                closeAll = closeAll,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuItemRow(entry: MenuEntry.Item, hasSub: Boolean, selected: Boolean, onActivate: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    val highlight by androidx.compose.animation.core.animateFloatAsState(
        if (entry.enabled && selected) 0.08f else 0f,
        tween(150, easing = Ui.easeEnter),
        label = "menuSelection",
    )
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .matchParentSize()
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .clip(shape)
                .background(scheme.onSurface.copy(alpha = highlight * scheme.onSurface.alpha))
                .stateLayer(source, scheme.onSurface, shape, entry.enabled)
                .rippleGestures(source, entry.enabled, onClick = onActivate),
        )
        Row(
            Modifier.fillMaxSize().padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dim = if (entry.enabled) 1f else 0.38f
            if (entry.icon.isNotEmpty()) {
                Glyph(entry.icon, Modifier.alpha(dim), size = 20.dp, color = scheme.onSurfaceContainerVariant)
                Spacer(Modifier.width(12.dp))
            }
            BasicText(
                entry.text,
                Modifier.weight(1f).alpha(dim),
                style = uiText(15.sp, color = scheme.onSurface),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.trailingText.isNotEmpty()) {
                Spacer(Modifier.width(12.dp))
                BasicText(
                    entry.trailingText,
                    Modifier.alpha(dim),
                    style = uiText(14.sp, color = scheme.onSurfaceContainerVariant),
                    maxLines = 1,
                )
            }
            if (hasSub || entry.trailingIcon.isNotEmpty()) {
                Spacer(Modifier.width(12.dp))
                Glyph(
                    if (hasSub) "chevron_right" else entry.trailingIcon,
                    Modifier.alpha(if (entry.enabled) 0.8f else 0.3f),
                    size = 18.dp,
                    color = scheme.onSurfaceContainerVariant,
                )
            }
        }
    }
}

/**
 * Places the popup at the anchor origin ([anchor] in window px, else the popup host's
 * bounds) + [offset], clamped [margin] px inside the window.
 */
private class MenuPositionProvider(
    private val offset: IntOffset,
    private val margin: Int,
    private val anchor: IntOffset?,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val origin = anchor ?: anchorBounds.topLeft
        val x = (origin.x + offset.x)
            .coerceAtMost(windowSize.width - popupContentSize.width - margin)
            .coerceAtLeast(margin)
        val y = (origin.y + offset.y)
            .coerceAtMost(windowSize.height - popupContentSize.height - margin)
            .coerceAtLeast(margin)
        return IntOffset(x, y)
    }
}

package dev.t1m3.qplayer.app.dialogs

import dev.t1m3.qplayer.app.components.ScrollBarColumn
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.rememberScrollState
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.ShellBackHandler
import dev.t1m3.qplayer.app.shell.swallowInput
import kotlinx.coroutines.flow.collectLatest
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The window insets every dialog keeps clear of (`topInset: settings.topInset`,
 * `bottomInset: settings.bottomInset` on each QML `Dialog`). [AppDialogs] publishes the
 * shell's insets here; dialogs render in the root miuix Scaffold layer, outside the
 * caller's layout, so they cannot take them from the caller.
 */
internal object DialogInsets {
    var top: Dp by mutableStateOf(0.dp)
    var bottom: Dp by mutableStateOf(0.dp)
}

private const val MaxWidthDp = 420
private const val OutsideMarginDp = 12
private const val PaddingDp = 24
private const val CornerRadiusDp = 32
private const val ActionGapDp = 12
private const val ButtonHeightDp = 48
private const val EnterMs = 350
private const val ExitMs = 260
private const val ResizeMs = 240

/**
 * The QML miuix `Dialog` (`miuix/Core/Dialog.qml`), rendered in the root miuix Scaffold's
 * overlay host (the QML reparented its overlay to the window root):
 *
 * - `windowDimming` scrim fading with the panel; a scrim tap closes when [closeOnScrim].
 * - Panel: at most 420 wide, 12 from the window edges, padding 24, radius 32, miuix
 *   `background`. Windows of at least 840×480 centre it (scale 0.8→1 and fade); smaller
 *   ones attach it to the bottom and slide it up. 350 ms OutCubic in, 260 ms InCubic out.
 *   Height is capped at the free height ([maxHeightFraction] of it when centred); content
 *   height changes animate over 240 ms OutCubic once open.
 * - Body (scrolls, with a miuix scrollbar): 28 dp primary [icon], 18 sp Medium [title],
 *   16 sp [text], then [content], 12 apart and centred.
 * - Actions pinned below the body, 12 apart: the full-width tonal neutral button, then
 *   reject (tonal, [rejectIcon]) and accept (filled) side by side, 48 tall, stacked (reject
 *   first) when their natural widths do not fit.
 *
 * [show] drives the open/close motion; the dialog asks to close through [onDismissRequest]
 * (after a button's own callback, on a scrim tap when [closeOnScrim], on Back when
 * [closeOnEscape]). While on screen it consumes Back at [backPriority] even when
 * [closeOnEscape] is false. [onClosed] runs once the exit motion ends (QML `closed`).
 */
@Composable
fun MiuixDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    title: String = "",
    text: String = "",
    icon: String = "",
    acceptText: String = "",
    rejectText: String = "",
    neutralText: String = "",
    rejectIcon: String = "",
    showAcceptButton: Boolean = true,
    showRejectButton: Boolean = true,
    showNeutralButton: Boolean = false,
    closeOnScrim: Boolean = true,
    closeOnEscape: Boolean = true,
    maxHeightFraction: Float = 2f / 3f,
    backPriority: BackPriority = BackPriority.Overlay,
    onAccept: () -> Unit = {},
    onReject: () -> Unit = {},
    onNeutral: () -> Unit = {},
    onClosed: () -> Unit = {},
    footerNotice: String = "",
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val progress = remember { Animatable(0f) }
    var mounted by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var actionConsumed by remember { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismissRequest)
    val closed by rememberUpdatedState(onClosed)
    val scrimCloses by rememberUpdatedState(closeOnScrim)

    LaunchedEffect(show) {
        if (show) {
            closing = false
            actionConsumed = false
            mounted = true
            progress.animateTo(1f, tween(EnterMs, easing = Ui.easeEnter))
        } else if (mounted) {
            closing = true
            progress.animateTo(0f, tween(ExitMs, easing = Ui.easeLeave))
            mounted = false
            closing = false
            actionConsumed = false
            closed()
        }
    }

    // Blocks a second tap delivered in the same burst (double tap, tap + Enter). It is
    // released on the next frame, not held until the dialog closes: dialogs that stay
    // shown after an action — `show = true` hosts removed from composition instead, or
    // a retry that leaves the dialog up — must keep their buttons working.
    LaunchedEffect(actionConsumed) {
        if (actionConsumed) {
            withFrameNanos { }
            actionConsumed = false
        }
    }

    fun invokeOnce(action: () -> Unit) {
        if (closing || !show || actionConsumed) return
        actionConsumed = true
        action()
        dismiss()
    }

    ShellBackHandler(backPriority, enabled = mounted) {
        if (closeOnEscape) dismiss()
    }

    if (!mounted) return

    val hostVisible = remember { mutableStateOf(false) }
    SideEffect { hostVisible.value = true }
    MiuixPopupUtils.DialogLayout(
        visible = hostVisible,
        enterTransition = EnterTransition.None,
        exitTransition = ExitTransition.None,
        enableWindowDim = false,
        enableAutoLargeScreen = false,
    ) {
        val density = LocalDensity.current
        val dimming = MiuixTheme.colorScheme.windowDimming
        val panelColor = MiuixTheme.colorScheme.background
        val imeBottom = with(density) { WindowInsets.ime.getBottom(this).toDp() }
        val topInset = DialogInsets.top
        val bottomInset = max(DialogInsets.bottom.value, imeBottom.value).dp

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val windowW = maxWidth
            val windowH = maxHeight
            val largeScreen = windowW >= 840.dp && windowH >= 480.dp
            val available = (windowH - topInset - bottomInset - (OutsideMarginDp * 2).dp).coerceAtLeast(0.dp)
            val cap = if (largeScreen) available * maxHeightFraction.coerceIn(0.4f, 1f) else available
            val panelW = min(MaxWidthDp.toFloat(), (windowW - (OutsideMarginDp * 2).dp).value).coerceAtLeast(0f).dp

            // Scrim: swallows every pointer event (wheel included); a tap closes when allowed.
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(dimming, alpha = progress.value.coerceIn(0f, 1f)) }
                    .pointerInput(Unit) {
                        val slop = viewConfiguration.touchSlop
                        awaitPointerEventScope {
                            var downAt: Offset? = null
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull()
                                if (change != null) {
                                    val start = downAt
                                    when {
                                        change.changedToDownIgnoreConsumed() -> downAt = change.position
                                        change.changedToUpIgnoreConsumed() -> {
                                            downAt = null
                                            if (start != null && (change.position - start).getDistance() <= slop && scrimCloses) {
                                                dismiss()
                                            }
                                        }
                                        start != null && (change.position - start).getDistance() > slop -> downAt = null
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            )

            val scroll = rememberScrollState()
            val heightAnim = remember { Animatable(0f) }
            var targetHeight by remember { mutableIntStateOf(-1) }
            val viewportPx = remember { mutableFloatStateOf(Float.MAX_VALUE) }
            LaunchedEffect(Unit) {
                var settled = false
                snapshotFlow { targetHeight }.collectLatest { target ->
                    if (target < 0) return@collectLatest
                    if (settled && progress.value >= 1f && !closing) {
                        heightAnim.animateTo(target.toFloat(), tween(ResizeMs, easing = Ui.easeEnter))
                    } else {
                        heightAnim.snapTo(target.toFloat())
                    }
                    settled = true
                }
            }

            val windowHPx = with(density) { windowH.toPx() }
            val topPx = with(density) { topInset.toPx() }
            val bottomPx = with(density) { bottomInset.toPx() }
            val marginPx = with(density) { OutsideMarginDp.dp.toPx() }
            val availablePx = with(density) { available.toPx() }

            Layout(
                content = {
                    ScrollBarColumn(
                        state = scroll,
                        modifier = Modifier.drawWithContent {
                            clipRect(bottom = viewportPx.floatValue) { this@drawWithContent.drawContent() }
                        },
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (icon.isNotEmpty()) {
                            Glyph(
                                icon,
                                Modifier.align(Alignment.CenterHorizontally),
                                size = 28.dp,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                        if (title.isNotEmpty()) {
                            BasicText(
                                title,
                                Modifier.fillMaxWidth(),
                                style = TextStyle(
                                    fontFamily = LocalUiFontFamily.current,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    color = MiuixTheme.colorScheme.onBackground,
                                ),
                            )
                        }
                        if (text.isNotEmpty()) {
                            BasicText(
                                text,
                                Modifier.fillMaxWidth(),
                                style = TextStyle(
                                    fontFamily = LocalUiFontFamily.current,
                                    fontSize = 16.sp,
                                    textAlign = TextAlign.Center,
                                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                ),
                            )
                        }
                        if (content != null) {
                            Column(Modifier.fillMaxWidth(), content = content)
                        }
                    }
                    // Always one node, so the layout below has its second measurable.
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (footerNotice.isNotEmpty()) {
                            BasicText(
                                footerNotice,
                                Modifier.fillMaxWidth(),
                                style = TextStyle(
                                    fontFamily = LocalUiFontFamily.current,
                                    fontSize = 14.sp,
                                    color = Ui.colors.danger,
                                ),
                            )
                        }
                        DialogActions(
                            acceptText = acceptText,
                            rejectText = rejectText,
                            neutralText = neutralText,
                            rejectIcon = rejectIcon,
                            showAccept = showAcceptButton,
                            showReject = showRejectButton,
                            showNeutral = showNeutralButton,
                            onAccept = { invokeOnce(onAccept) },
                            onReject = { invokeOnce(onReject) },
                            onNeutral = { invokeOnce(onNeutral) },
                        )
                    }
                },
                modifier = Modifier
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(
                            Constraints(
                                maxWidth = panelW.roundToPx(),
                                maxHeight = cap.roundToPx(),
                            ),
                        )
                        layout(windowW.roundToPx(), windowH.roundToPx()) {
                            val p = progress.value
                            val x = (windowW.roundToPx() - placeable.width) / 2
                            val y = if (largeScreen) {
                                topPx + (availablePx - placeable.height) / 2f + marginPx
                            } else {
                                windowHPx - bottomPx - marginPx - placeable.height + (1f - p) * windowHPx
                            }
                            placeable.place(x, y.roundToInt())
                        }
                    }
                    .graphicsLayer {
                        if (largeScreen) {
                            val p = progress.value
                            scaleX = 0.8f + 0.2f * p
                            scaleY = scaleX
                            alpha = p.coerceIn(0f, 1f)
                        }
                    }
                    .squircleSurface(color = panelColor, cornerRadius = CornerRadiusDp.dp)
                    .swallowInput(),
            ) { measurables, constraints ->
                val padding = PaddingDp.dp.roundToPx()
                val width = constraints.maxWidth
                val contentW = max(0, width - padding * 2)
                val actions = measurables[1].measure(Constraints(minWidth = contentW, maxWidth = contentW))
                val gap = if (actions.height > 0) ActionGapDp.dp.roundToPx() else 0
                val chrome = padding * 2 + actions.height + gap
                val body = measurables[0].measure(
                    Constraints(
                        minWidth = contentW,
                        maxWidth = contentW,
                        maxHeight = max(0, constraints.maxHeight - chrome),
                    ),
                )
                val target = body.height + chrome
                if (targetHeight != target) targetHeight = target
                val animating = heightAnim.value > 0f && progress.value >= 1f && !closing
                val height = if (animating) heightAnim.value.roundToInt() else target
                viewportPx.floatValue = max(0, height - chrome).toFloat()
                layout(width, height) {
                    body.place(padding, padding)
                    actions.place(padding, height - padding - actions.height)
                }
            }
        }
    }
}

/** The action column of the QML `Dialog`: neutral on top, then the reject/accept row. */
@Composable
private fun DialogActions(
    acceptText: String,
    rejectText: String,
    neutralText: String,
    rejectIcon: String,
    showAccept: Boolean,
    showReject: Boolean,
    showNeutral: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onNeutral: () -> Unit,
) {
    if (!showNeutral && !showAccept && !showReject) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ActionGapDp.dp)) {
        if (showNeutral) {
            MiuixButton(neutralText, onNeutral, Modifier.fillMaxWidth(), type = ButtonType.FilledTonal)
        }
        if (showAccept || showReject) {
            Layout(
                content = {
                    if (showReject) {
                        MiuixButton(
                            rejectText,
                            onReject,
                            Modifier.height(ButtonHeightDp.dp),
                            icon = rejectIcon,
                            type = ButtonType.FilledTonal,
                        )
                    }
                    if (showAccept) {
                        MiuixButton(acceptText, onAccept, Modifier.height(ButtonHeightDp.dp))
                    }
                },
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val gap = ActionGapDp.dp.roundToPx()
                val buttonH = ButtonHeightDp.dp.roundToPx()
                val both = measurables.size == 2
                val stacked = both && width < measurables.sumOf { it.maxIntrinsicWidth(buttonH) } + gap
                val buttonW = if (both && !stacked) max(0, (width - gap) / 2) else width
                val placeables = measurables.map { it.measure(Constraints.fixed(buttonW, buttonH)) }
                val height = if (stacked) buttonH * 2 + gap else buttonH
                layout(width, height) {
                    placeables.forEachIndexed { i, p ->
                        when {
                            i == 0 -> p.place(0, 0)
                            stacked -> p.place(0, buttonH + gap)
                            else -> p.place(buttonW + gap, 0)
                        }
                    }
                }
            }
        }
    }
}

/** Fires [block] when [value] changes after the first composition (a QML `on…Changed`). */
@Composable
internal fun OnEvent(value: Long, block: () -> Unit) {
    val current by rememberUpdatedState(block)
    val seen = remember { longArrayOf(value) }
    LaunchedEffect(value) {
        if (value != seen[0]) {
            seen[0] = value
            current()
        }
    }
}

/** Fires [block] with the new value when [value] changes after the first composition. */
@Composable
internal fun <T> OnChange(value: T, block: (T) -> Unit) {
    val current by rememberUpdatedState(block)
    val seen = remember { arrayOf<Any?>(value) }
    LaunchedEffect(value) {
        if (value != seen[0]) {
            seen[0] = value
            current(value)
        }
    }
}

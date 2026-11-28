package dev.t1m3.qplayer.app.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min

private val ContourPadding = 5.dp
private val TabSpacing = 5.dp
private val TabMinWidth = 62.dp

/**
 * Natural tab widths of the QML miuix `TabRowWithContour` with `equalWidth: false`: each
 * tab is its bold 14 sp label + 24, at least 62. Measured in the bold state so selecting a
 * tab never changes its width.
 */
@Composable
internal fun rememberTabWidths(tabs: List<String>): List<Dp> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val family = LocalUiFontFamily.current
    return remember(tabs, density, family) {
        val style = TextStyle(fontFamily = family, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        tabs.map { label ->
            val px = measurer.measure(label, style, softWrap = false, maxLines = 1).size.width
            with(density) { max(TabMinWidth, (ceil(px.toFloat()) + 24.dp.toPx()).toDp()) }
        }
    }
}

/** `TabRow._contentWidth`: the tabs plus spacing plus the 5 dp contour on both sides. */
internal fun tabContentWidth(widths: List<Dp>): Dp {
    if (widths.isEmpty()) return ContourPadding * 2
    var sum = 0.dp
    widths.forEach { sum += it }
    return sum + TabSpacing * (widths.size - 1) + ContourPadding * 2
}

/**
 * The QML miuix `TabRowWithContour` as QPlayer configured it (`equalWidth: false`,
 * `selectOnClick: false`): natural-width tabs centred in the row on a rounded
 * [backgroundColor] contour, a sliding [selectedBackgroundColor] indicator (200 ms linear),
 * 14 sp labels bold when selected; scrolls horizontally when wider than the row and brings
 * the selected tab to the centre (200 ms OutCubic).
 */
@Composable
internal fun SettingTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = Ui.radiusSm,
    backgroundColor: Color,
    selectedBackgroundColor: Color,
    selectedContentColor: Color,
    contentColor: Color,
) {
    val widths = rememberTabWidths(tabs)
    val content = tabContentWidth(widths)
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val indicatorX = remember { Animatable(0f) }
    val placed = remember { booleanArrayOf(false) }
    val starts = remember(widths) {
        var x = 0.dp
        widths.map { w -> x.also { x += w + TabSpacing } }
    }
    val valid = selectedIndex in tabs.indices
    BoxWithConstraints(modifier) {
        val rowWidth = maxWidth
        val offset = max(0.dp, (rowWidth - content) / 2)
        LaunchedEffect(selectedIndex, starts, rowWidth) {
            if (!valid) return@LaunchedEffect
            val target = with(density) { starts[selectedIndex].toPx() }
            if (!placed[0]) {
                placed[0] = true
                indicatorX.snapTo(target)
            } else {
                indicatorX.animateTo(target, tween(200, easing = LinearEasing))
            }
        }
        LaunchedEffect(selectedIndex, starts, rowWidth) {
            if (!valid) return@LaunchedEffect
            val itemX = with(density) { (ContourPadding + starts[selectedIndex]).toPx() }
            val itemW = with(density) { widths[selectedIndex].toPx() }
            val target = (itemX - (with(density) { rowWidth.toPx() } - itemW) / 2).toInt()
                .coerceIn(0, scroll.maxValue)
            scroll.animateScrollTo(target, tween(200, easing = Ui.easeEnter))
        }
        Box(
            Modifier
                .offset(x = offset)
                .width(min(rowWidth, content))
                .fillMaxHeight()
                .background(backgroundColor, RoundedCornerShape(cornerRadius + ContourPadding)),
        )
        Box(Modifier.fillMaxSize().horizontalScroll(scroll)) {
            Box(
                Modifier
                    .padding(start = offset)
                    .width(content)
                    .fillMaxHeight()
                    .padding(ContourPadding),
            ) {
                if (valid) {
                    Box(
                        Modifier
                            .offset { androidx.compose.ui.unit.IntOffset(indicatorX.value.toInt(), 0) }
                            .width(widths[selectedIndex])
                            .fillMaxHeight()
                            .background(selectedBackgroundColor, RoundedCornerShape(cornerRadius)),
                    )
                }
                Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(TabSpacing)) {
                    tabs.forEachIndexed { index, label ->
                        val selected = index == selectedIndex
                        Box(
                            Modifier
                                .width(widths[index])
                                .fillMaxHeight()
                                .clickable(remember { MutableInteractionSource() }, indication = null) {
                                    onTabSelected(index)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                label,
                                Modifier.padding(horizontal = 12.dp),
                                style = uiText(
                                    14.sp,
                                    color = if (selected) selectedContentColor else contentColor,
                                ).copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    textAlign = TextAlign.Center,
                                ),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

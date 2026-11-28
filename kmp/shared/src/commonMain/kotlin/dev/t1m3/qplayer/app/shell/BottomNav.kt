package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem

/** `BottomNav.barHeight`: the floating glass pill keeps its own safe-area gap. */
fun bottomNavBarHeight(bottomInset: Dp, liquidGlass: Boolean): Dp =
    if (liquidGlass) 64.dp + liquidGlassBottomPadding(bottomInset) else 65.dp + bottomInset

/** `LiquidGlassNavigation.bottomPadding`. */
private fun liquidGlassBottomPadding(bottomInset: Dp): Dp =
    if (bottomInset > 0.dp) bottomInset + 8.dp else 36.dp

/**
 * Compact bottom navigation (`BottomNav.qml`): the miuix navigation bar, nearly opaque
 * with its own top hairline, or the liquid glass bar when [liquidGlass] is on.
 *
 * @param currentIndex the displayed root tab (`app.page`)
 * @param backdrop the recorded page layer the glass refracts
 * @param onNavigate a tab was activated; the shell switches to it
 */
@Composable
fun BottomNav(
    items: List<NavItem>,
    currentIndex: Int,
    bottomInset: Dp,
    liquidGlass: Boolean,
    backdrop: Backdrop?,
    onNavigate: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (liquidGlass) {
        LiquidGlassNavigation(items, currentIndex, bottomInset, backdrop, onNavigate, modifier)
        return
    }
    val colors = Ui.colors
    // Nothing blurs behind the ordinary bar, so it stays nearly opaque; the colour
    // covers the item row and the inset strip under it alike.
    Box(
        modifier.fillMaxWidth().height(bottomNavBarHeight(bottomInset, false))
            .background(colors.background.copy(alpha = 0.97f)),
    ) {
        NavigationBar(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopStart).padding(top = 1.dp),
            color = Color.Transparent,
            showDivider = false,
            defaultWindowInsetsPadding = false,
            mode = NavigationBarDisplayMode.IconAndText,
        ) {
            val itemColors = NavigationBarDefaults.navigationBarItemColors(
                unselectedContentColor = colors.textPrimary,
                selectedContentColor = colors.accent,
            )
            items.forEachIndexed { index, item ->
                NavigationBarItem(
                    selected = index == currentIndex,
                    onClick = { onNavigate(index) },
                    icon = NavIcons.forGlyph(item.icon),
                    label = item.text,
                    colors = itemColors,
                )
            }
        }
        // Own 1 px top border instead of miuix's divider.
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

/**
 * The liquid glass bottom bar (`LiquidGlassNavigation.qml`, a port of miuix's
 * `IosLiquidGlassNavigationBar`): a 64 dp capsule inset 24 dp at the sides above the
 * safe-area gap, with drag-to-switch, drawn by miuix-glass.
 */
@Composable
fun LiquidGlassNavigation(
    items: List<NavItem>,
    currentIndex: Int,
    bottomInset: Dp,
    backdrop: Backdrop?,
    onNavigate: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val glassItems = remember(items) {
        items.map { GlassNavigationItem(icon = NavIcons.forGlyph(it.icon), label = it.text) }
    }
    Box(modifier.fillMaxWidth().height(bottomNavBarHeight(bottomInset, true))) {
        GlassNavigationBar(
            items = glassItems,
            selectedIndex = currentIndex,
            onSelect = onNavigate,
            backdrop = backdrop,
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = liquidGlassBottomPadding(bottomInset)),
            defaultWindowInsetsPadding = false,
            height = 64.dp,
        )
    }
}

package dev.t1m3.qplayer.app.shell

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.resources.Res
import dev.t1m3.qplayer.app.resources.app_icon
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi

/** Row pitch of every rail list. */
private val PITCH = 48.dp

/**
 * Wide-layout sidebar (`AppNavigationRail.qml`): a labelled 232 dp sidebar from
 * 840 dp, an 80 dp icon rail from 600 dp.
 *
 * brand (mobile only; desktop has its own title bar) / root destinations /
 * 更多: recent, downloads, plugin player actions, sleep timer / pinned footer:
 * (desktop lyric), account, settings. The middle part scrolls.
 *
 * @param items the root destinations
 * @param expanded labelled sidebar (≥ 840 dp) instead of the icon rail
 * @param topInset / bottomInset window insets the rail lays out against
 */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun AppNavigationRail(
    nav: ShellNavigator,
    actions: AppActions,
    items: List<NavItem>,
    expanded: Boolean,
    topInset: Dp,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
) {
    val bridge = nav.bridge
    val colors = Ui.colors
    val system by bridge.system.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val hostWindow = system.hostWindow.available
    val brandHeight = if (hostWindow) topInset + 8.dp else topInset + 64.dp
    val overlay = nav.currentOverlay
    val footerHeight = (if (actions.desktopLyricAvailable) 48.dp else 0.dp) + 48.dp * 2 + 16.dp

    BoxWithConstraints(modifier.fillMaxHeight().background(colors.background)) {
        val railWidth = maxWidth
        // 1 px hairline on the right edge.
        Box(Modifier.offset(x = railWidth - 1.dp).width(1.dp).fillMaxHeight().background(colors.hairline))

        // ---- brand ------------------------------------------------------------
        if (!hostWindow) {
            val logoX = if (expanded) 24.dp else (railWidth - 32.dp) / 2
            Image(
                painter = painterResource(Res.drawable.app_icon),
                contentDescription = null,
                modifier = Modifier.offset(x = logoX, y = topInset + 16.dp).size(32.dp),
            )
            if (expanded) {
                var labelHeight by remember { mutableIntStateOf(0) }
                val density = LocalDensity.current
                BasicText(
                    text = "QPlayer",
                    style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary),
                    softWrap = false,
                    maxLines = 1,
                    modifier = Modifier
                        .onSizeChanged { labelHeight = it.height }
                        .offset(
                            x = logoX + 32.dp + 12.dp,
                            y = topInset + 16.dp + (32.dp - with(density) { labelHeight.toDp() }) / 2,
                        ),
                )
            }
        }

        // ---- scrolling destinations ------------------------------------------------
        val scrollHeight = (maxHeight - footerHeight - bottomInset - brandHeight).coerceAtLeast(0.dp)
        val scroll = rememberScrollState()
        val rootCount = items.size
        val tools = actions.items
        val labelHeight = if (expanded) 36.dp else 17.dp
        val rootListY = 4.dp
        val labelY = rootListY + PITCH * rootCount + 8.dp
        val toolListY = labelY + labelHeight
        val contentHeight = PITCH * rootCount + labelHeight + PITCH * tools.size + 12.dp

        Box(
            Modifier.offset(y = brandHeight).width(railWidth).height(scrollHeight)
                .verticalScrollBar(scroll).smoothWheel(scroll).verticalScroll(scroll),
        ) {
            Box(Modifier.fillMaxWidth().height(contentHeight)) {
                // One highlight for every destination, root pages and tools alike, so
                // the entries behave as one list. Drawn first so the items paint on top.
                val selectionIndex = when {
                    overlay == null -> nav.nextPage
                    else -> tools.indexOfFirst { it.route != null && it.route == overlay }
                        .let { if (it >= 0) rootCount + it else -1 }
                }
                // Last destination the pill marked: while a route page hides it, it stays
                // parked and only fades.
                val shown = remember { IntArray(1) }
                if (selectionIndex >= 0) shown[0] = selectionIndex
                val shownIndex = shown[0]
                val targetY = if (shownIndex < rootCount) {
                    rootListY + PITCH * shownIndex + 2.dp
                } else {
                    toolListY + PITCH * (shownIndex - rootCount) + 2.dp
                }
                val pillY by animateDpAsState(targetY, tween(160, easing = Ui.easeEnter))
                val pillAlpha by animateFloatAsState(
                    if (selectionIndex >= 0) 1f else 0f,
                    tween(140, easing = Ui.easeEnter),
                )
                val pillWidth = if (expanded) railWidth - 24.dp else 56.dp
                if (pillAlpha > 0.01f) {
                    Box(
                        Modifier
                            .offset(x = if (expanded) 12.dp else (railWidth - pillWidth) / 2, y = pillY)
                            .size(pillWidth.coerceAtLeast(0.dp), 40.dp)
                            .graphicsLayer { alpha = pillAlpha }
                            .clip(RoundedCornerShape(Ui.radiusMd))
                            .background(colors.accentSoft),
                    )
                }

                items.forEachIndexed { index, item ->
                    SidebarItem(
                        icon = item.icon,
                        text = item.text,
                        selected = overlay == null && nav.nextPage == index,
                        expanded = expanded,
                        pillDrawnByParent = true,
                        onClick = { nav.switchToIndex(index) },
                        modifier = Modifier.offset(y = rootListY + PITCH * index),
                    )
                }

                if (expanded) {
                    BasicText(
                        text = bridge.text("nav.moreSection"),
                        style = uiText(Ui.textCaption, bold = true, color = colors.textTertiary),
                        softWrap = false,
                        maxLines = 1,
                        modifier = Modifier.offset(x = 26.dp, y = labelY + 12.dp),
                    )
                } else {
                    Box(
                        Modifier.offset(x = 24.dp, y = labelY + 8.dp)
                            .size((railWidth - 48.dp).coerceAtLeast(0.dp), 1.dp)
                            .background(colors.hairline),
                    )
                }

                tools.forEachIndexed { index, tool ->
                    SidebarItem(
                        icon = tool.icon,
                        text = tool.text,
                        selected = tool.route != null && overlay == tool.route,
                        expanded = expanded,
                        pillDrawnByParent = true,
                        onClick = { nav.runAppAction(tool) },
                        modifier = Modifier.offset(y = toolListY + PITCH * index),
                    )
                }
            }
        }

        // ---- pinned footer -----------------------------------------------------------
        Box(
            Modifier.offset(y = maxHeight - footerHeight - bottomInset)
                .width(railWidth).height(footerHeight),
        ) {
            Box(
                Modifier.offset(x = 16.dp)
                    .size((railWidth - 32.dp).coerceAtLeast(0.dp), 1.dp)
                    .background(colors.hairline),
            )
            var y = 8.dp
            if (actions.desktopLyricAvailable) {
                SidebarItem(
                    icon = actions.desktopLyricItem.icon,
                    text = actions.desktopLyricItem.text,
                    selected = settings.bool("desktopLyricEnabled"),
                    expanded = expanded,
                    onClick = { nav.runAppAction(actions.desktopLyricItem) },
                    modifier = Modifier.offset(y = y),
                )
                y += PITCH
            }
            SidebarItem(
                icon = actions.accountItem.icon,
                text = actions.accountItem.text,
                selected = overlay == RouteType.Account,
                expanded = expanded,
                onClick = { nav.runAppAction(actions.accountItem) },
                modifier = Modifier.offset(y = y),
            )
            SidebarItem(
                icon = actions.settingsItem.icon,
                text = actions.settingsItem.text,
                selected = overlay == RouteType.Settings || overlay == RouteType.PluginSettings,
                expanded = expanded,
                onClick = { nav.runAppAction(actions.settingsItem) },
                modifier = Modifier.offset(y = y + PITCH),
            )
        }
    }
}

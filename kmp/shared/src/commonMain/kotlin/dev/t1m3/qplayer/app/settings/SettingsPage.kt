package dev.t1m3.qplayer.app.settings

import dev.t1m3.qplayer.app.components.smoothWheel
import dev.t1m3.qplayer.app.components.ScrollBarBox
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import dev.t1m3.qplayer.app.shell.SidebarItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun categoryIcon(name: String): String = when (name) {
    "appearance" -> "palette"
    "pages" -> "dashboard"
    "playback" -> "play_circle"
    "lyric" -> "lyrics"
    "overlayLyric" -> "subtitles"
    "desktopLyric" -> "desktop_windows"
    "local" -> "storage"
    "plugins" -> "extension"
    "about" -> "info"
    else -> "settings"
}

/**
 * The app settings route (`SettingsPage.qml`). Categories and rows come from the core's
 * settings catalog. From 840 dp it is master-detail (232 dp category list, readable
 * detail column with a large title); narrower it shows a contour category tab row.
 * Switching category fades the panel out (90 ms), swaps and scrolls to the top, then
 * fades it in while it rises 24 dp (200 ms). The font and colour pickers are app-level
 * dialogs driven by the settings state.
 */
@Composable
fun SettingsPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val settings by bridge.settings.state.collectAsState()
    val colors = Ui.colors
    val categories = settings.categories
    var selected by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable { mutableStateOf("") }
    val nextCategory = selected.takeIf { it in categories } ?: categories.firstOrNull().orEmpty()
    val currentCategory = shown.takeIf { it in categories } ?: nextCategory
    val opacity = remember { Animatable(1f) }
    val shift = remember { Animatable(0f) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val switchJob = remember { arrayOfNulls<Job>(1) }

    fun selectCategory(name: String) {
        if (name.isEmpty() || name == nextCategory) return
        selected = name
        switchJob[0]?.cancel()
        switchJob[0] = scope.launch {
            opacity.animateTo(0f, tween(Ui.motionInstant, easing = Ui.easeEnter))
            shown = name
            scroll.scrollTo(0)
            shift.snapTo(24f)
            launch { opacity.animateTo(1f, tween(Ui.motionBase, easing = Ui.easeEnter)) }
            shift.animateTo(0f, tween(Ui.motionBase, easing = Ui.easeEnter))
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.background)
            // Catch-all so taps on empty areas don't fall through to the page beneath.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        val wide = maxWidth >= Ui.expandedMin
        val gutter = Ui.gutter(maxWidth)
        val navX = max(4.dp, gutter - 12.dp)
        val navWidth = Ui.sidebarWide
        val tabsHeight = 45.dp
        val detailX = if (wide) navX + navWidth else 0.dp
        val detailWidth = max(0.dp, maxWidth - detailX)
        val detailTop = if (wide) Ui.headerHeight else Ui.headerHeight + tabsHeight + Ui.space2
        val panelLeft = if (wide) Ui.space4 else gutter
        val panelAvailable = max(0.dp, detailWidth - panelLeft - gutter)
        val panelWidth = min(Ui.readableMax, panelAvailable)
        val topPad = if (wide) Ui.space1 else Ui.space3

        if (wide) {
            val navScroll = rememberScrollState()
            val navTop = Ui.headerHeight + Ui.space1
            val navHeight = max(0.dp, maxHeight - navTop)
            val contentHeight = 44.dp * categories.size + Ui.space4 + host.bottomContentInset
            val selectionIndex = categories.indexOf(nextCategory)
            val shownSelection = remember { IntArray(1) }
            if (selectionIndex >= 0) shownSelection[0] = selectionIndex
            val shownIndex = shownSelection[0]
            val pillY by animateDpAsState(44.dp * shownIndex + 2.dp, tween(160, easing = Ui.easeEnter))
            val pillAlpha by animateFloatAsState(
                if (selectionIndex >= 0) 1f else 0f,
                tween(140, easing = Ui.easeEnter),
            )
            val pillWidth = (navWidth - 24.dp).coerceAtLeast(0.dp)
            Box(
                Modifier
                    .offset(x = navX, y = navTop)
                    .width(navWidth)
                    .height(navHeight)
                    .smoothWheel(navScroll)
                    .verticalScroll(navScroll),
            ) {
                Box(Modifier.fillMaxWidth().height(contentHeight)) {
                    if (pillAlpha > 0.01f) {
                        Box(
                            Modifier
                                .offset(x = 12.dp, y = pillY)
                                .size(pillWidth, 40.dp)
                                .graphicsLayer { alpha = pillAlpha }
                                .clip(RoundedCornerShape(Ui.radiusMd))
                                .background(colors.accentSoft),
                        )
                    }
                    categories.forEachIndexed { index, name ->
                        SidebarItem(
                            icon = categoryIcon(name),
                            text = bridge.text("settings.category.$name"),
                            selected = name == nextCategory,
                            expanded = true,
                            pillDrawnByParent = true,
                            onClick = { selectCategory(name) },
                            modifier = Modifier.offset(y = 44.dp * index),
                        )
                    }
                }
            }
        } else {
            SettingTabRow(
                tabs = categories.map { bridge.text("settings.category.$it") },
                selectedIndex = categories.indexOf(nextCategory),
                onTabSelected = { selectCategory(categories[it]) },
                modifier = Modifier
                    .offset(x = gutter, y = Ui.headerHeight)
                    .width(max(0.dp, maxWidth - gutter * 2))
                    .height(tabsHeight),
                cornerRadius = Ui.radiusSm,
                backgroundColor = colors.surfaceRaised,
                selectedBackgroundColor = colors.accentSoft,
                selectedContentColor = colors.accent,
                contentColor = colors.textSecondary,
            )
        }

        ScrollBarBox(
            state = scroll,
            modifier = Modifier
                .offset(x = detailX, y = detailTop)
                .width(detailWidth)
                .height(max(0.dp, maxHeight - detailTop)),
            trackPadding = PaddingValues(bottom = host.bottomContentInset),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(topPad))
                SettingsPanel(
                    category = currentCategory,
                    groups = settings.groups[currentCategory].orEmpty(),
                    settings = settings,
                    bridge = bridge,
                    showTitle = wide,
                    modifier = Modifier
                        .padding(start = panelLeft + (panelAvailable - panelWidth) / 2)
                        .width(panelWidth)
                        .graphicsLayer {
                            alpha = opacity.value
                            translationY = shift.value * density
                        },
                )
                if (currentCategory == "appearance") {
                    Box(Modifier.padding(start = panelLeft + (panelAvailable - panelWidth) / 2)) {
                        dev.t1m3.qplayer.app.shell.LocalMusicAiEntry.current?.invoke(true)
                    }
                }
                Spacer(Modifier.height(Ui.space8 + host.bottomContentInset))
            }
        }

        RouteHeader(
            title = bridge.text("settings.title"),
            onBack = { host.popPage() },
            elevated = scroll.value > 1,
            actions = {
                GlyphIconButton("bug_report", onClick = { host.openDebugLog() })
            },
        )
    }
    SettingsBackupUnlockDialog(bridge)
}

package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.MiuixMenu
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * Large-title header of the root destinations (`RootHeader.qml`), 64 dp, with the
 * global actions on the right: Tempera, mobile volume and, on compact widths, the
 * overflow menu fed by [actions].
 */
@Composable
fun RootHeader(
    nav: ShellNavigator,
    title: String,
    actions: AppActions,
    modifier: Modifier = Modifier,
) {
    val bridge = nav.bridge
    val colors = Ui.colors
    val system by bridge.system.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    BoxWithConstraints(modifier.fillMaxWidth().height(Ui.headerHeight)) {
        val compact = maxWidth < Ui.compactMax
        val gutter = Ui.gutter(maxWidth)
        Row(
            Modifier.fillMaxSize().padding(start = gutter, end = max(4.dp, gutter - 9.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(end = 12.dp)) {
                BasicText(
                    text = title,
                    style = uiText(if (compact) Ui.textTitle1 else Ui.textDisplay, bold = true, color = colors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                )
            }
            Row(
                Modifier.height(Ui.iconButton),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (LocalAiDjPage.current != null) {
                    MiuixButton(
                        bridge.text("ai.dj"),
                        onClick = { nav.pushPage(RouteType.AiDj) },
                        icon = "graphic_eq",
                        type = ButtonType.Text,
                    )
                }
                if (system.temperaAvailable) {
                    val temperaLabel = bridge.text("settings.group.tempera")
                    GlyphIconButton(
                        icon = "auto_awesome",
                        onClick = { bridge.lyrics.setTemperaOpen(true) },
                        modifier = Modifier.semantics { contentDescription = temperaLabel },
                    )
                }
                if (!system.isDesktop) {
                    val volume = settings.appVolume
                    GlyphIconButton(
                        icon = when {
                            volume == 0 -> "volume_off"
                            volume < 50 -> "volume_down"
                            else -> "volume_up"
                        },
                        onClick = { nav.openDialog(AppDialog.Volume) },
                    )
                }
                // The header's own width, not the window's: a non-maximized desktop window
                // is "wide" yet its rail trims tools (AppNavigationRail take(...)), and this
                // menu is where the trimmed ones stay reachable.
                if (compact) {
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        GlyphIconButton(icon = "more_vert", onClick = { menuOpen = true })
                        MiuixMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            entries = actions.menuEntries().map { entry ->
                                MenuEntry.Item(text = entry.text, icon = entry.icon, action = { nav.runAppAction(entry) })
                            },
                        )
                    }
                }
            }
        }
    }
}


val LocalAiConfigDialog = androidx.compose.runtime.staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

val LocalDailyMusicPhrase = androidx.compose.runtime.staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

val LocalHomeAiDailyShelf = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (androidx.compose.ui.unit.Dp) -> Unit)?> { null }

val LocalHomeClaudeAlbumPosters = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (PageHost, androidx.compose.ui.unit.Dp) -> Unit)?> { null }

val LocalHomeClaudePlaylistCard = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (dev.t1m3.qplayer.app.bridge.PlaylistItem, () -> Unit, androidx.compose.ui.Modifier) -> Unit)?> { null }

val LocalAiDjPage = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (PageHost) -> Unit)?> { null }

val LocalClaudeArtistPage = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (PageHost, androidx.compose.ui.Modifier) -> Unit)?> { null }

/**
 * 桌面端侧边栏向左平滑拓宽窗口控制器：
 * - `begin(expand, deltaPx)` 在点击展开/收起时锁定窗口右边界基准；
 * - `step(progress)` 随动画进度 `0f..1f` 逐帧同步窗口左缘与宽度（最大化或左缘无空间时自动跳过，由布局顺滑挤压主页面）。
 */
class SidebarWindowExpanderHost(
    val begin: (expand: Boolean, deltaPx: Int) -> Unit,
    val step: (progress: Float) -> Unit,
)

val LocalSidebarWindowExpander = androidx.compose.runtime.staticCompositionLocalOf<SidebarWindowExpanderHost?> { null }

/** 将当前侧边栏右边界实时同步给宿主窗口标题栏，使高斯模糊严格只覆盖侧边栏及其正上方标题栏区域。 */
val LocalSidebarRightReporter = androidx.compose.runtime.staticCompositionLocalOf<((androidx.compose.ui.unit.Dp) -> Unit)?> { null }

package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixMenu
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.playbackGlass
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.blur.Backdrop

/**
 * Large-title header of the root destinations (`RootHeader.qml`), 64 dp, with the
 * global actions on the right: Tempera, mobile volume and, on compact widths, the
 * overflow menu fed by [actions].
 *
 * With [glass] on the actions merge into one 54 dp liquid glass capsule pinned in the
 * header (the same material as the chrome); with it off they stay separate icon buttons.
 */
@Composable
fun RootHeader(
    nav: ShellNavigator,
    title: String,
    actions: AppActions,
    modifier: Modifier = Modifier,
    glass: Boolean = false,
    glassStyle: Int = 0,
    backdrop: Backdrop? = null,
) {
    val bridge = nav.bridge
    val colors = Ui.colors
    val system by bridge.system.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val compact = maxWidth < Ui.compactMax
        val gutter = Ui.gutter(maxWidth)
        val control = if (glass) 48.dp else Ui.iconButton
        val actionButtons: @Composable () -> Unit = {
            if (system.temperaAvailable) {
                val temperaLabel = bridge.text("settings.group.tempera")
                GlyphIconButton(
                    icon = "auto_awesome",
                    onClick = { bridge.lyrics.setTemperaOpen(true) },
                    width = control,
                    height = control,
                    iconSize = 24.dp,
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
                    width = control,
                    height = control,
                    iconSize = 24.dp,
                )
            }
            if (compact) {
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    GlyphIconButton(
                        icon = "more_vert",
                        onClick = { menuOpen = true },
                        width = control,
                        height = control,
                        iconSize = 24.dp,
                    )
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
        val hasActions = system.temperaAvailable || !system.isDesktop || compact
        if (glass) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, start = gutter, end = max(4.dp, gutter - 9.dp)),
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
                LocalMusicAiEntry.current?.invoke(false)
                if (hasActions) {
                    val shape = RoundedCornerShape(Ui.radiusFull)
                    val showGlass by remember(nav) { derivedStateOf { nav.rootScrollProgress > 0.001f } }
                    Box(Modifier.height(control)) {
                        if (showGlass) {
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .playbackGlass(
                                        backdrop = backdrop,
                                        shape = shape,
                                        glassEffectStyle = glassStyle,
                                        alpha = { nav.rootScrollProgress.coerceIn(0f, 1f) },
                                    ),
                            )
                        }
                        Row(
                            Modifier.height(control).clip(shape),
                            horizontalArrangement = Arrangement.spacedBy(0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            content = { actionButtons() },
                        )
                    }
                }
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(Ui.headerHeight)
                    .padding(start = gutter, end = max(4.dp, gutter - 9.dp)),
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
                    content = { actionButtons() },
                )
            }
        }
    }
}


val LocalMusicAiEntry = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (Boolean) -> Unit)?> { null }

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

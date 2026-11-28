package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MenuEntry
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
                if (system.temperaAvailable) {
                    GlyphIconButton(icon = "auto_awesome", onClick = { bridge.lyrics.setTemperaOpen(true) })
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
                            offset = DpOffset(0.dp, Ui.iconButton),
                        )
                    }
                }
            }
        }
    }
}

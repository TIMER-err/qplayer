package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Glyph
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider.Align
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Immutable
sealed interface MenuEntry {
    data class Item(
        val text: String,
        val icon: String = "",
        val enabled: Boolean = true,
        val selected: Boolean = false,
        val submenu: Submenu? = null,
        val action: () -> Unit = {},
    ) : MenuEntry

    data object Separator : MenuEntry

    data class Submenu(val backLabel: String, val entries: List<MenuEntry>)
}

/** Lets a host that handles its own window keys route Escape to miuix before its fallback. */
val LocalMiuixMenuVisibility = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

/** Place in the trigger's layout. [point] anchors a context menu to a local press position. */
@Composable
fun MiuixMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    entries: List<MenuEntry>,
    point: DpOffset? = null,
) {
    val show = expanded && entries.isNotEmpty()
    var lastEntries by remember { mutableStateOf<List<MenuEntry>>(emptyList()) }
    var submenu by remember { mutableStateOf<MenuEntry.Submenu?>(null) }
    if (show) {
        SideEffect { lastEntries = entries }
        val menuVisibility = LocalMiuixMenuVisibility.current
        if (menuVisibility != null) {
            DisposableEffect(menuVisibility) {
                menuVisibility(true)
                onDispose { menuVisibility(false) }
            }
        }
    }
    if (!show && lastEntries.isEmpty()) return

    val rootEntries = if (show) entries else lastEntries
    val popup: @Composable () -> Unit = {
        OverlayListPopup(
            show = show,
            popupPositionProvider = if (point == null) ListPopupDefaults.DropdownPositionProvider
                else ListPopupDefaults.ContextMenuPositionProvider,
            alignment = if (point == null) Align.End else Align.TopStart,
            enableWindowDim = false,
            onDismissRequest = onDismissRequest,
            onDismissFinished = {
                submenu = null
                lastEntries = emptyList()
            },
        ) {
            // miuix's cascading children cannot contain divider groups. Keep the groups and
            // Back in one library popup rather than mounting a second input target.
            val page = submenu
            val rows = remember(page, rootEntries) {
                if (page == null) rootEntries else buildList(page.entries.size + 2) {
                    add(MenuEntry.Item(page.backLabel, "arrow_back"))
                    add(MenuEntry.Separator)
                    addAll(page.entries)
                }
            }
            key(page) {
                ListPopupColumn {
                    rows.forEachIndexed { index, entry ->
                        when (entry) {
                            MenuEntry.Separator -> HorizontalDivider()
                            is MenuEntry.Item -> {
                                val nextPage = entry.submenu
                                DropdownImpl(
                                    item = DropdownItem(
                                        text = entry.text,
                                        enabled = entry.enabled,
                                        icon = if (entry.icon.isEmpty()) null else { modifier ->
                                            val colors = MiuixTheme.colorScheme
                                            Glyph(
                                                entry.icon,
                                                modifier,
                                                color = if (entry.enabled) colors.onSurfaceContainer
                                                    else colors.disabledOnSecondaryVariant,
                                            )
                                        },
                                    ),
                                    optionSize = rows.size,
                                    isSelected = entry.selected,
                                    index = index,
                                    hasSubmenu = nextPage != null,
                                    onSelectedIndexChange = {
                                        if (show) {
                                            when {
                                                page != null && index == 0 -> submenu = null
                                                nextPage != null -> submenu = nextPage
                                                else -> {
                                                    entry.action()
                                                    onDismissRequest()
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (point == null) {
        popup()
    } else {
        Box(Modifier.absoluteOffset(point.x, point.y).size(1.dp)) { popup() }
    }
}

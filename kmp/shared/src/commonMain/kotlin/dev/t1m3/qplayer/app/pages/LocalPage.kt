package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.ScrollBarLazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.bridge.PlayMode
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.pages.detail.FilterField
import dev.t1m3.qplayer.app.pages.detail.filterWidth
import dev.t1m3.qplayer.app.pages.root.ChoiceChip
import dev.t1m3.qplayer.app.pages.root.PageTextField
import dev.t1m3.qplayer.app.pages.root.rootTabVisible
import dev.t1m3.qplayer.app.pages.root.textWidth
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RootTab
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToLong

private val ChipHeight = 32.dp
private val ActionsY = 34.dp
private val FilterY = ActionsY + Ui.iconButton + Ui.space3
private val ChipsY = FilterY + 56.dp + Ui.space3

private fun folderOf(t: SongItem): String {
    if (t.filePath.isEmpty()) return ""
    val p = t.filePath.replace('\\', '/')
    val idx = p.lastIndexOf('/')
    return if (idx >= 0) p.substring(0, idx) else ""
}

private fun folderName(path: String): String {
    val idx = path.lastIndexOf('/')
    return if (idx >= 0 && idx < path.length - 1) path.substring(idx + 1) else path
}

/** Root tab "本地" (`pages/LocalPage.qml`); only built with the `showLocalTab` setting. */
@Composable
fun LocalPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val colors = Ui.colors
    val allTracks by bridge.localLibrary.state.collectDerived { it.tracks }
    val libraryCount by bridge.localLibrary.state.collectDerived { it.libraryCount }
    val hasMusicFolder by bridge.settings.state.collectDerived { it.has("musicFolder") }
    val visible = rootTabVisible(host, RootTab.Local)

    var sortMode by remember { mutableIntStateOf(0) }
    var sortDesc by remember { mutableStateOf(false) }
    var groupMode by remember { mutableIntStateOf(0) }
    var groupValue by remember { mutableStateOf("") }
    var filterText by remember { mutableStateOf("") }
    var valuePickerOpen by remember { mutableStateOf(false) }

    val unknownArtist = bridge.text("local.unknownArtist")
    fun artistOf(t: SongItem) = t.artist.ifEmpty { unknownArtist }

    val groupValues = remember(groupMode, allTracks, unknownArtist) {
        if (groupMode == 0) emptyList()
        else allTracks.asSequence()
            .map { if (groupMode == 1) artistOf(it) else folderOf(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .toList()
    }
    LaunchedEffect(groupValues) {
        if (groupValue.isNotEmpty() && groupValue !in groupValues) groupValue = ""
    }

    val query = filterText.trim()
    val displayTracks = remember(allTracks, groupMode, groupValue, sortMode, sortDesc, query, unknownArtist) {
        var list = allTracks.filter { t ->
            val groupMatch = when {
                groupMode == 1 && groupValue.isNotEmpty() -> artistOf(t) == groupValue
                groupMode == 2 && groupValue.isNotEmpty() -> folderOf(t) == groupValue
                else -> true
            }
            if (!groupMatch) return@filter false
            if (query.isEmpty()) return@filter true
            t.title.contains(query, ignoreCase = true) ||
                t.artist.contains(query, ignoreCase = true) ||
                t.album.contains(query, ignoreCase = true) ||
                t.filePath.substringAfterLast('/').substringAfterLast('\\').contains(query, ignoreCase = true)
        }
        if (sortMode != 0) {
            list = when (sortMode) {
                1 -> list.sortedBy { it.title.lowercase() }
                2 -> list.sortedBy { it.artist.lowercase() }
                3 -> list.sortedBy { it.album.lowercase() }
                else -> list.sortedBy { it.durationMs }
            }
            if (sortDesc) list = list.reversed()
        }
        list
    }

    val summaryText = run {
        val total = displayTracks.sumOf { it.durationMs }
        val minutes = (total / 60000.0).roundToLong()
        val duration = if (minutes >= 60) bridge.text("local.duration.hours", minutes / 60, minutes % 60)
        else bridge.text("local.duration.minutes", minutes)
        bridge.text("local.summary", displayTracks.size, duration)
    }

    fun playAll() {
        if (displayTracks.isEmpty()) return
        if (bridge.playback.state.value.playMode == PlayMode.SHUFFLE) bridge.playback.setPlayMode(PlayMode.LIST_LOOP)
        bridge.localLibrary.playSelection(displayTracks, 0)
    }
    fun shufflePlay() {
        if (displayTracks.isEmpty()) return
        bridge.playback.setPlayMode(PlayMode.SHUFFLE)
        bridge.localLibrary.playSelection(displayTracks, displayTracks.indices.random())
    }
    fun selectSort(index: Int) {
        if (index == sortMode && index != 0) {
            sortDesc = !sortDesc
            return
        }
        sortMode = index
        sortDesc = false
    }
    fun selectGroup(index: Int) {
        if (index == groupMode) {
            if (index != 0) valuePickerOpen = true
            return
        }
        groupMode = index
        groupValue = ""
        if (index != 0) valuePickerOpen = true
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = maxWidth
        val pageHeight = maxHeight
        val gutter = Ui.gutter(width)
        val listInset = max(0.dp, gutter - 12.dp)
        val contentWidth = max(0.dp, width - gutter * 2)
        val singleRow = contentWidth >= 960.dp
        val headerHeight = ChipsY + (if (singleRow) ChipHeight else ChipHeight * 2 + Ui.space2) + Ui.space4

        val sortLabels = listOf(
            "local.sort.default",
            "local.sort.title",
            "local.sort.artist",
            "local.sort.album",
            "local.sort.duration",
        ).map { bridge.text(it) }
        val groupLabels = listOf("local.group.all", "local.group.artist", "local.group.folder").map { bridge.text(it) }

        @Composable
        fun RowScope.sortChips() {
            Glyph("swap_vert", size = 20.dp, color = colors.textTertiary)
            sortLabels.forEachIndexed { i, label ->
                Spacer(Modifier.width(Ui.space2))
                val active = i == sortMode
                ChoiceChip(
                    label = label, active = active, onClick = { selectSort(i) },
                    height = ChipHeight, hPad = Ui.space3, minWidth = 48.dp,
                    trailingGlyph = if (active && i != 0) (if (sortDesc) "arrow_downward" else "arrow_upward") else null,
                )
            }
        }

        @Composable
        fun RowScope.groupChips() {
            Glyph("filter_list", size = 20.dp, color = colors.textTertiary)
            groupLabels.forEachIndexed { i, label ->
                Spacer(Modifier.width(Ui.space2))
                ChoiceChip(
                    label = label, active = i == groupMode, onClick = { selectGroup(i) },
                    height = ChipHeight, hPad = Ui.space3, minWidth = 48.dp,
                )
            }
            if (groupMode != 0) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val available = max(0.dp, maxWidth - Ui.space2)
                    if (available >= 72.dp) {
                        GroupValueChip(
                            text = if (groupValue.isNotEmpty()) (if (groupMode == 2) folderName(groupValue) else groupValue)
                            else bridge.text(if (groupMode == 1) "local.pick.artist" else "local.pick.folder"),
                            chosen = groupValue.isNotEmpty(),
                            maxWidth = available,
                            modifier = Modifier.padding(start = Ui.space2),
                            onClick = { valuePickerOpen = true },
                        )
                    }
                }
            }
        }

        if (libraryCount > 0) {
            VirtualSongList(
                bridge = bridge,
                songs = if (visible) displayTracks else emptyList(),
                modifier = Modifier.fillMaxSize().padding(horizontal = listInset),
                state = rememberVirtualListState(),
                header = {
                    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                        BasicText(
                            summaryText,
                            modifier = Modifier.offset(y = Ui.space1).fillMaxWidth(),
                            style = uiText(Ui.textCallout, color = colors.textSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(Modifier.offset(y = ActionsY).height(Ui.iconButton)) {
                            MiuixButton(
                                text = bridge.text("list.playAll"), onClick = ::playAll,
                                modifier = Modifier.height(Ui.iconButton), icon = "play_arrow",
                                type = ButtonType.Filled, enabled = displayTracks.isNotEmpty(), cornerRadius = Ui.radiusFull,
                            )
                            Spacer(Modifier.width(Ui.space2))
                            MiuixButton(
                                text = bridge.text("list.shuffle"), onClick = ::shufflePlay,
                                modifier = Modifier.height(Ui.iconButton), icon = "shuffle",
                                type = ButtonType.FilledTonal, enabled = displayTracks.isNotEmpty(), cornerRadius = Ui.radiusFull,
                            )
                        }
                        Box(Modifier.offset(y = FilterY).fillMaxWidth()) {
                            FilterField(
                                bridge = bridge,
                                text = filterText,
                                onTextChange = { filterText = it },
                                enabled = true,
                                width = filterWidth(width),
                                label = bridge.text("local.search.hint"),
                            )
                        }
                        if (singleRow) {
                            Row(
                                Modifier.offset(y = ChipsY).fillMaxWidth().height(ChipHeight),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                sortChips()
                                Spacer(Modifier.width(Ui.space4))
                                Box(Modifier.width(1.dp).height(ChipHeight - 12.dp).background(colors.hairline))
                                Spacer(Modifier.width(Ui.space4))
                                groupChips()
                            }
                        } else {
                            Column(Modifier.offset(y = ChipsY).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space2)) {
                                Row(
                                    Modifier.fillMaxWidth().height(ChipHeight).horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) { sortChips() }
                                Row(Modifier.fillMaxWidth().height(ChipHeight), verticalAlignment = Alignment.CenterVertically) { groupChips() }
                            }
                        }
                    }
                },
                headerHeight = headerHeight,
                bottomContentInset = host.bottomContentInset,
                highlightCurrent = true,
                highlightByFilePath = true,
                songMenu = true,
                onActivated = { bridge.localLibrary.playSelection(displayTracks, it) },
            )
        }

        if (libraryCount > 0 && displayTracks.isEmpty()) {
            BasicText(
                bridge.text("local.noMatches"),
                modifier = Modifier.offset(x = gutter, y = headerHeight + Ui.space8).width(contentWidth),
                style = uiText(Ui.textBody, color = colors.textSecondary).copy(textAlign = TextAlign.Center),
            )
        }

        if (libraryCount == 0) {
            EmptyState(
                icon = "folder_open",
                title = bridge.text("nav.local"),
                message = bridge.text(if (hasMusicFolder) "local.empty.desktop" else "local.empty.android"),
                modifier = Modifier.fillMaxWidth().height(max(0.dp, pageHeight - host.bottomContentInset)),
            )
        }

        ValuePickerDialog(
            show = valuePickerOpen,
            title = bridge.text(if (groupMode == 1) "local.pick.artist" else "local.pick.folder"),
            values = groupValues,
            current = groupValue,
            allLabel = bridge.text("local.group.all"),
            searchLabel = bridge.text("nav.search"),
            cancelText = bridge.text("common.cancel"),
            listHeight = min(280.dp, max(104.dp, pageHeight - 300.dp)),
            onChoose = {
                groupValue = it
                valuePickerOpen = false
            },
            onDismiss = { valuePickerOpen = false },
        )
    }
}

/** The chosen artist/folder chip after the group chips. */
@Composable
private fun GroupValueChip(text: String, chosen: Boolean, maxWidth: Dp, modifier: Modifier, onClick: () -> Unit) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val style = uiText(Ui.textCallout, bold = chosen, color = if (chosen) colors.accent else colors.textSecondary)
    val width = min(maxWidth, max(72.dp, textWidth(text, style) + Ui.space3 + 28.dp))
    val shape = RoundedCornerShape(ChipHeight / 2)
    Box(
        modifier
            .width(width)
            .height(ChipHeight)
            .background(if (hovered) colors.surfacePressed else colors.surfaceRaised, shape)
            .border(1.dp, if (chosen) colors.accent else colors.hairline, shape)
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, onClick = onClick),
    ) {
        BasicText(
            text,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = Ui.space3, end = 28.dp),
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Glyph(
            "expand_more",
            Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
            size = 18.dp,
            color = if (chosen) colors.accent else colors.textSecondary,
        )
    }
}

/** The artist/folder value picker: search field, "all" arrow row and the windowed value buttons. */
@Composable
private fun ValuePickerDialog(
    show: Boolean,
    title: String,
    values: List<String>,
    current: String,
    allLabel: String,
    searchLabel: String,
    cancelText: String,
    listHeight: Dp,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(show) { if (show) filter = "" }
    val filtered = remember(values, filter) {
        val q = filter.lowercase()
        if (q.isEmpty()) values else values.filter { it.lowercase().contains(q) }
    }
    MiuixDialog(
        show = show,
        onDismissRequest = onDismiss,
        title = title,
        rejectText = cancelText,
        showAcceptButton = false,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space2)) {
            PageTextField(value = filter, onValueChange = { filter = it }, label = searchLabel, leadingIcon = "search")
            ArrowRow(allLabel) { onChoose("") }
            val listState = rememberLazyListState()
            LaunchedEffect(filtered.size) {
                if (listState.firstVisibleItemIndex >= filtered.size) listState.scrollToItem(0)
            }
            ScrollBarLazyColumn(
                Modifier.fillMaxWidth().height(listHeight),
                state = listState,
            ) {
                items(filtered.size, key = { filtered[it] }) { i ->
                    val value = filtered[i]
                    Box(Modifier.fillMaxWidth().height(52.dp)) {
                        MiuixButton(
                            text = value,
                            onClick = { onChoose(value) },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            type = if (value == current) ButtonType.FilledTonal else ButtonType.Text,
                            cornerRadius = Ui.radiusMd,
                        )
                    }
                }
            }
        }
    }
}

/** The miuix `SuperArrow` row: title and a trailing chevron, the whole row clickable. */
@Composable
private fun ArrowRow(title: String, onClick: () -> Unit) {
    val colors = Ui.colors
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            title,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.headline1.copy(color = colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Glyph("chevron_right", size = 20.dp, color = colors.textTertiary)
    }
}

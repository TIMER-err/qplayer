package dev.t1m3.qplayer.app.dialogs

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.settings.SettingCard
import dev.t1m3.qplayer.app.settings.SettingRowFrame
import dev.t1m3.qplayer.app.shell.PageHost
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi

/**
 * `FontPickerDialog.qml`: the font choice for the app (`fontPicker.target` empty) or a
 * secondary source such as the desktop lyrics. One grouped list (follow app font /
 * bundled / system / installed families / import) with the current choice checked, and a
 * second dialog with a searchable list of installed families. Follows `fontPicker.open`;
 * closing the first dialog closes the core's picker.
 */
@Composable
internal fun FontPickerDialog(host: PageHost) {
    val bridge = host.bridge
    val picker by bridge.settings.state.collectDerived { it.fontPicker }
    val families by bridge.settings.state.collectDerived { it.availableFontFamilies }
    var pickerShown by remember { mutableStateOf(false) }
    var familyShown by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }

    val targetKey = picker.target
    val secondary = targetKey.isNotEmpty()
    val bundledValue = if (secondary) "bundled" else ""
    val current = picker.currentFamily
    val customFamily = current != "" && current != "system" && current != bundledValue
    val choose = { value: String -> bridge.settings.setFontSelectionFor(targetKey, value) }

    OnChange(picker.open) { open ->
        if (open) {
            search = ""
            pickerShown = true
        } else {
            familyShown = false
            pickerShown = false
        }
    }

    MiuixDialog(
        show = pickerShown,
        onDismissRequest = { pickerShown = false },
        icon = "text_fields",
        title = bridge.text("font.picker.title"),
        showAcceptButton = false,
        rejectText = bridge.text("common.cancel"),
        onClosed = { bridge.settings.closeFontPicker() },
    ) {
        SettingCard {
            if (secondary) {
                SettingRowFrame(
                    title = bridge.text("font.picker.followMain"),
                    icon = "link",
                    indicator = if (current == "") "check" else "",
                    indicatorColor = Ui.colors.accent,
                    onClick = {
                        choose("")
                        pickerShown = false
                    },
                )
            }
            SettingRowFrame(
                title = bridge.text("font.picker.bundled"),
                icon = "font_download",
                separator = secondary,
                indicator = if (current == bundledValue) "check" else "",
                indicatorColor = Ui.colors.accent,
                onClick = {
                    choose(bundledValue)
                    pickerShown = false
                },
            )
            SettingRowFrame(
                title = bridge.text("font.picker.system"),
                icon = "computer",
                separator = true,
                indicator = if (current == "system") "check" else "",
                indicatorColor = Ui.colors.accent,
                onClick = {
                    choose("system")
                    pickerShown = false
                },
            )
            SettingRowFrame(
                title = bridge.text("font.picker.installed"),
                summary = if (customFamily) current else bridge.text("font.picker.installed.summary"),
                icon = "format_list_bulleted",
                iconColor = if (customFamily) Ui.colors.accent else Ui.colors.textSecondary,
                separator = true,
                indicator = "chevron_right",
                onClick = { familyShown = true },
            )
            SettingRowFrame(
                title = bridge.text("font.picker.import"),
                summary = bridge.text("font.picker.import.summary"),
                icon = "upload_file",
                separator = true,
                indicator = "chevron_right",
                onClick = {
                    bridge.settings.openFontImport()
                    pickerShown = false
                },
            )
        }
    }

    MiuixDialog(
        show = familyShown,
        onDismissRequest = { familyShown = false },
        title = bridge.text("font.picker.installed"),
        showAcceptButton = false,
        rejectText = bridge.text("common.back"),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space3)) {
            DialogTextField(
                value = search,
                onValueChange = { search = it },
                label = bridge.text("font.picker.search"),
                leadingIcon = "search",
            )
            val query = search.lowercase()
            val filtered = remember(families, query) {
                if (query.isEmpty()) families else families.filter { it.lowercase().contains(query) }
            }
            val windowHeight = LocalWindowInfo.current.containerDpSize.height
            FontFamilyList(
                families = if (familyShown) filtered else emptyList(),
                current = current,
                query = query,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(minOf(260.dp, maxOf(88.dp, windowHeight - 240.dp))),
                onChoose = {
                    choose(it)
                    familyShown = false
                },
            )
        }
    }
}

/** The raised, scrollable list of installed families: 48 dp rows inset 4 from the panel. */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
private fun FontFamilyList(
    families: List<String>,
    current: String,
    query: String,
    modifier: Modifier,
    onChoose: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    // Typing scrolls the results back to the top.
    LaunchedEffect(query) { listState.scrollToItem(0) }
    Box(modifier.background(Ui.colors.surfaceRaised, RoundedCornerShape(Ui.radiusLg))) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .smoothWheel(listState)
                .padding(4.dp)
                .verticalScrollBar(listState),
            state = listState,
        ) {
            itemsIndexed(families, key = { index, family -> "$index:$family" }) { _, family ->
                FontFamilyRow(family, selected = family == current, onChoose = { onChoose(family) })
            }
        }
    }
}

@Composable
private fun FontFamilyRow(family: String, selected: Boolean, onChoose: () -> Unit) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .onKeyEvent {
                if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.Spacebar)) {
                    onChoose()
                    true
                } else {
                    false
                }
            }
            .focusable(interactionSource = source)
            .hoverable(source)
            .clickable(source, indication = null, onClick = onChoose)
            .pointerHoverIcon(PointerIcon.Hand),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(vertical = 2.dp)
                .background(
                    when {
                        selected -> colors.accentSoft
                        focused || hovered -> colors.surfaceHover
                        else -> Color.Transparent
                    },
                    RoundedCornerShape(Ui.radiusMd),
                ),
        )
        BasicText(
            family,
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = Ui.space3, end = 44.dp),
            style = uiText(Ui.textBody, bold = selected, color = if (selected) colors.accent else colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (selected) {
            Glyph(
                "check",
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = Ui.space3),
                size = 20.dp,
                color = colors.accent,
            )
        }
    }
}

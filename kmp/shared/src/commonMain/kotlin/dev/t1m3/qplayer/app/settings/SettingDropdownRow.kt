package dev.t1m3.qplayer.app.settings

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.components.stateLayer
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * `SettingDropdownRow.qml`: the current choice sits on the right with `unfold_more`;
 * tapping the row opens the miuix SuperDropdown popup (288 wide, radius 16, right-aligned
 * below the row or above it when there is no room, scale 0.9 → 1 from the top-right).
 */
@Composable
fun SettingDropdownRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val labels = spec.options.map { bridge.tr(it) }
    val current = settings.int(spec.key, -1)
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = bridge.tr(spec.title),
            summary = bridge.tr(spec.desc),
            separator = separator,
            value = labels.getOrElse(current) { "" },
            indicator = "unfold_more",
            onClick = { if (labels.isNotEmpty()) open = true },
        )
        if (open) {
            SuperDropdownPopup(
                items = labels,
                currentIndex = current,
                onSelect = { bridge.settings.setValue(spec.key, it) },
                onClosed = { open = false },
            )
        }
    }
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
private fun SuperDropdownPopup(
    items: List<String>,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
    onClosed: () -> Unit,
) {
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val margin = with(density) { 8.dp.roundToPx() }
    val provider = remember(margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val w = popupContentSize.width
                val h = popupContentSize.height
                val x = (anchorBounds.right - w).coerceAtMost(windowSize.width - w - margin).coerceAtLeast(margin)
                val below = anchorBounds.bottom + h <= windowSize.height - margin
                val y = (if (below) anchorBounds.bottom else anchorBounds.top - h)
                    .coerceAtMost(windowSize.height - h - margin).coerceAtLeast(margin)
                return IntOffset(x, y)
            }
        }
    }
    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            progress.animateTo(0f, tween(150, easing = Ui.easeLeave))
            onClosed()
        }
    }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(220, easing = Ui.easeEnter)) }
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) {
        // Reveal the selection, centred where possible.
        if (currentIndex > 0 && scroll.maxValue > 0) {
            scroll.scrollTo((scroll.maxValue * currentIndex / (items.size - 1).coerceAtLeast(1)))
        }
    }
    val scheme = MiuixTheme.colorScheme
    Popup(popupPositionProvider = provider, onDismissRequest = { close() }, properties = PopupProperties(focusable = true)) {
        Box(
            Modifier
                .width(288.dp)
                .heightIn(max = 420.dp)
                .graphicsLayer {
                    val s = 0.9f + 0.1f * progress.value
                    scaleX = s
                    scaleY = s
                    alpha = progress.value
                    transformOrigin = TransformOrigin(1f, 0f)
                }
                .shadow(6.dp, RoundedCornerShape(16.dp), ambientColor = scheme.onBackground.copy(alpha = 0.12f), spotColor = scheme.onBackground.copy(alpha = 0.12f))
                .background(scheme.surfaceContainer, RoundedCornerShape(16.dp)),
        ) {
            Column(Modifier.verticalScrollBar(scroll).smoothWheel(scroll).verticalScroll(scroll)) {
                items.forEachIndexed { index, text ->
                    val selected = index == currentIndex
                    val source = remember { MutableInteractionSource() }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .stateLayer(source, scheme.onBackground)
                            .hoverable(source)
                            .clickable(source, indication = null) {
                                onSelect(index)
                                close()
                            }
                            .padding(
                                top = if (index == 0) 20.dp else 12.dp,
                                bottom = if (index == items.lastIndex) 20.dp else 12.dp,
                            ),
                    ) {
                        BasicText(
                            text,
                            Modifier.padding(start = 20.dp, end = 52.dp).heightIn(min = 20.dp).align(Alignment.CenterStart),
                            style = uiText(16.sp, color = if (selected) scheme.primary else scheme.onSurfaceContainer)
                                .copy(fontWeight = FontWeight.Medium),
                        )
                        if (selected) {
                            Glyph("check", Modifier.align(Alignment.CenterEnd).padding(end = 20.dp), size = 20.dp, color = scheme.primary)
                        }
                    }
                }
            }
        }
    }
}

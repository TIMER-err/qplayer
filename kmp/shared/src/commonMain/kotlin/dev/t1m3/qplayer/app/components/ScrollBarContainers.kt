package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.ScrollBarAdapter
import top.yukonga.miuix.kmp.basic.VerticalScrollBar
import top.yukonga.miuix.kmp.basic.rememberScrollBarAdapter
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi

private val NoPadding = PaddingValues()

@OptIn(ExperimentalScrollBarApi::class)
@Composable
internal fun ScrollBarBox(
    state: ScrollState,
    modifier: Modifier = Modifier,
    trackPadding: PaddingValues = NoPadding,
    content: @Composable BoxScope.() -> Unit,
) {
    ScrollBarViewport(modifier, state, rememberScrollBarAdapter(state), trackPadding) {
        Box(Modifier.smoothWheel(state).verticalScroll(state), content = content)
    }
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
internal fun ScrollBarColumn(
    state: ScrollState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = NoPadding,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    ScrollBarViewport(modifier, state, rememberScrollBarAdapter(state), NoPadding) {
        Column(
            Modifier.smoothWheel(state).verticalScroll(state).then(
                if (contentPadding == NoPadding) Modifier else Modifier.padding(contentPadding),
            ),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
internal fun ScrollBarLazyColumn(
    modifier: Modifier,
    state: LazyListState,
    trackPadding: PaddingValues = NoPadding,
    contentPadding: PaddingValues = NoPadding,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    ScrollBarViewport(modifier, state, rememberScrollBarAdapter(state), trackPadding) {
        LazyColumn(
            modifier = Modifier.smoothWheel(state),
            state = state,
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            userScrollEnabled = userScrollEnabled,
            content = content,
        )
    }
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
private fun ScrollBarViewport(
    modifier: Modifier,
    state: ScrollableState,
    adapter: ScrollBarAdapter,
    trackPadding: PaddingValues,
    content: @Composable () -> Unit,
) {
    val canScroll by remember(state) { derivedStateOf { state.canScrollForward || state.canScrollBackward } }
    Box(modifier, propagateMinConstraints = true) {
        content()
        if (canScroll) {
            // 0.9.4's scrollbar is a sibling of the content. Do not let it size the viewport.
            Box(Modifier.matchParentSize()) {
                VerticalScrollBar(adapter, Modifier.align(Alignment.CenterEnd).fillMaxHeight(), trackPadding = trackPadding)
            }
        }
    }
}

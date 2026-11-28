package dev.t1m3.qplayer.app.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.StateFlow

/**
 * One field of a bridge domain state, observed so that only a change of that field
 * recomposes the reader. Playback publishes every 50 ms while playing; rows and lists
 * read e.g. `currentMediaId` without recomposing on every position tick.
 */
@Composable
fun <T, R> StateFlow<T>.collectDerived(selector: (T) -> R): State<R> {
    val state = collectAsState()
    val select by rememberUpdatedState(selector)
    return remember(state) { derivedStateOf { select(state.value) } }
}

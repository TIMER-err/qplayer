package dev.t1m3.qplayer.app.components

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged

/**
 * Whether a text field holds focus. A focused text field does not consume the Space
 * KeyDown (it inserts the character from the typed event), so window-level shortcuts
 * like Space = play/pause check this instead of relying on the event being consumed.
 */
object TextInputFocus {
    @Volatile
    private var focusedCount = 0

    val active: Boolean get() = focusedCount > 0

    internal fun update(delta: Int) {
        focusedCount = (focusedCount + delta).coerceAtLeast(0)
    }
}

/** Marks a text field so [TextInputFocus.active] is true while it has focus. */
fun Modifier.textInputFocus(): Modifier = composed {
    val state = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (state[0]) TextInputFocus.update(-1)
            state[0] = false
        }
    }
    onFocusChanged { focus ->
        if (focus.isFocused != state[0]) {
            state[0] = focus.isFocused
            TextInputFocus.update(if (focus.isFocused) 1 else -1)
        }
    }
}

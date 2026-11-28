package dev.t1m3.qplayer.app.shell

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * QML `enabled: false` on a subtree: pointer events are consumed before any child
 * sees them, so nothing inside reacts.
 */
internal fun Modifier.blockInput(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

/**
 * A QML full-size `MouseArea {}`: the surface is a hit target, so pointer input never
 * reaches what lies underneath. It consumes nothing, so its own children still work.
 */
internal fun Modifier.swallowInput(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

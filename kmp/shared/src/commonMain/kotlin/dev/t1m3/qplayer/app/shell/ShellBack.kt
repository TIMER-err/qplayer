package dev.t1m3.qplayer.app.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Back-press consumers outside the shell, in the order `Main.qml`'s `handleBack()`
 * asked them. The shell runs its own steps (queue sheet, song-artist picker, Tempera,
 * debug log, route stack, root tab, exit) between and after these.
 *
 * - [Dialog]: credential and plugin dialogs (`credentialDialogs.handleBack()`,
 *   `pluginDialogs.handleBack()`), which consume Back even when not dismissible.
 * - [Overlay]: any other open dialog, dropdown or menu (`dismissActiveDialog()`).
 * - [MiniPlayer]: the MiniPlayer's volume popup (`mini.handleBack()`).
 * - [LyricOverlay]: the lyric page's offset panel (`lyricOverlay.handleBack()`).
 */
enum class BackPriority { Dialog, Overlay, MiniPlayer, LyricOverlay }

/** Registered back consumers; the most recently registered enabled one of a priority wins. */
@Stable
class ShellBackRegistry {
    private class Entry(val priority: BackPriority) {
        var enabled: Boolean = false
        var onBack: () -> Unit = {}
    }

    private val entries = ArrayList<Entry>()

    internal fun create(priority: BackPriority): Any = Entry(priority)

    internal fun add(handle: Any) {
        entries += handle as Entry
    }

    internal fun update(handle: Any, enabled: Boolean, onBack: () -> Unit) {
        val entry = handle as Entry
        entry.enabled = enabled
        entry.onBack = onBack
    }

    internal fun unregister(handle: Any) {
        entries.remove(handle)
    }

    /** Runs the topmost enabled consumer of [priority]; false when none is enabled. */
    fun dispatch(priority: BackPriority): Boolean {
        for (i in entries.indices.reversed()) {
            val entry = entries[i]
            if (entry.priority == priority && entry.enabled) {
                entry.onBack()
                return true
            }
        }
        return false
    }
}

val LocalShellBack = staticCompositionLocalOf<ShellBackRegistry?> { null }

/**
 * Lets a component consume a system back press (Android back, desktop Esc) at its
 * [priority] in the shell's back order while [enabled].
 */
@Composable
fun ShellBackHandler(priority: BackPriority, enabled: Boolean = true, onBack: () -> Unit) {
    val registry = LocalShellBack.current ?: return
    val currentOnBack by rememberUpdatedState(onBack)
    val handle = remember(registry, priority) { registry.create(priority) }
    SideEffect { registry.update(handle, enabled) { currentOnBack() } }
    DisposableEffect(registry, handle) {
        registry.add(handle)
        onDispose { registry.unregister(handle) }
    }
}

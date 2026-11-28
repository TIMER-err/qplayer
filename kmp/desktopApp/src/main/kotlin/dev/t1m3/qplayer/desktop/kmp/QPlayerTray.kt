package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.nucleusframework.composenativetray.tray.api.Tray
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Tray icon and menu. The icon is a prebuilt PNG (ICO on Windows), so nothing is
 * rasterized through an offscreen Compose scene when the tray starts or updates.
 */
@Composable
fun QPlayerTray(bridge: PlayerBridge, onShow: () -> Unit, onQuit: () -> Unit) {
    // Only what the tray shows: position ticks must not rebuild the native menu.
    val playback = bridge.playback
    val playing by remember(playback) { playback.state.map { it.playing }.distinctUntilChanged() }
        .collectAsState(playback.state.value.playing)
    val title by remember(playback) { playback.state.map { it.title }.distinctUntilChanged() }
        .collectAsState(playback.state.value.title)

    @Suppress("DEPRECATION") // The path overload is the only one that skips icon rasterization.
    Tray(
        iconPath = TrayIcons.png,
        windowsIconPath = TrayIcons.ico,
        tooltip = title.ifEmpty { "QPlayer" },
        primaryAction = onShow,
    ) {
        Item(label = bridge.text(if (playing) "tray.pause" else "tray.play")) { playback.toggle() }
        Item(label = bridge.text("tray.previous")) { playback.prev() }
        Item(label = bridge.text("tray.next")) { playback.next() }
        Divider()
        Item(label = bridge.text("tray.show")) { onShow() }
        Item(label = bridge.text("tray.quit")) { onQuit() }
    }
}

/** Tray hosts read icons from disk, while native-image resources live inside the binary. */
private object TrayIcons {
    val png: String by lazy { extract("qplayer.png") }
    val ico: String by lazy { extract("qplayer.ico") }

    private fun extract(name: String): String {
        val target = Files.createTempFile("qplayer-tray-", "-$name")
        target.toFile().deleteOnExit()
        val input = TrayIcons::class.java.getResourceAsStream("/tray/$name")
            ?: error("missing tray icon resource $name")
        input.use { Files.copy(it, target, StandardCopyOption.REPLACE_EXISTING) }
        return target.toAbsolutePath().toString()
    }
}

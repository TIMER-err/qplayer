package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.nucleusframework.composenativetray.menu.api.TrayMenuBuilder
import dev.nucleusframework.composenativetray.tray.api.NativeTray
import dev.nucleusframework.core.runtime.Platform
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

    val tray = remember { NativeTray() }
    val tooltip = title.ifEmpty { "QPlayer" }
    val play = bridge.text(if (playing) "tray.pause" else "tray.play")
    val previous = bridge.text("tray.previous")
    val next = bridge.text("tray.next")
    val show = bridge.text("tray.show")
    val quit = bridge.text("tray.quit")
    val menu: TrayMenuBuilder.() -> Unit = {
        Item(label = play) { playback.toggle() }
        Item(label = previous) { playback.prev() }
        Item(label = next) { playback.next() }
        Divider()
        Item(label = show) { onShow() }
        Item(label = quit) { onQuit() }
    }
    // The Tray composable parses its path as a resource URI. NativeTray accepts
    // the extracted file directly, including Windows drive letters and backslashes.
    LaunchedEffect(tray, tooltip, onShow, menu) {
        tray.update(iconPath = TrayIcon.path, tooltip = tooltip, primaryAction = onShow, menuContent = menu)
    }
    DisposableEffect(tray) { onDispose(tray::dispose) }
}

/** Tray hosts read icons from disk, while native-image resources live inside the binary. */
private object TrayIcon {
    val path: String by lazy {
        val name = if (Platform.Current == Platform.Windows) "qplayer.ico" else "qplayer.png"
        val input = TrayIcon::class.java.getResourceAsStream("/tray/$name")
            ?: error("missing tray icon resource $name")
        val target = input.use {
            Files.createTempFile("qplayer-tray-", "-$name").also { file ->
                file.toFile().deleteOnExit()
                Files.copy(it, file, StandardCopyOption.REPLACE_EXISTING)
            }
        }
        target.toAbsolutePath().toString()
    }
}

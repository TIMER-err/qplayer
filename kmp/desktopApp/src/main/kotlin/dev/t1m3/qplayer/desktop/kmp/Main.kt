package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.rememberWindowState
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.application.nucleusApplication
import dev.nucleusframework.window.TitleBar
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.JsonSettingsStore
import dev.t1m3.qplayer.app.QPlayerApp
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.desktop.library.DesktopMetadataReader
import dev.t1m3.qplayer.desktop.security.DesktopCredentialProtection
import dev.t1m3.qplayer.kmp.audio.MiniaudioAudioBackend
import dev.t1m3.qplayer.library.CoverScaler
import dev.t1m3.qplayer.lyric.LyricFontHost
import dev.t1m3.qplayer.lyric.skia.BundledLyricFonts
import dev.t1m3.qplayer.lyric.skia.SkiaLyricFontHost
import dev.t1m3.qplayer.plugin.PluginCompatibility
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.store.AppDirs
import java.io.File
import top.yukonga.miuix.kmp.basic.Text

fun main(args: Array<String>) {
    // Compose 1.12 desktop still posts work to AWT's event queue (skiko's
    // MainUIDispatcher), even under Tao. Headless AWT runs that queue without an
    // X server, so the app needs neither X11 nor XWayland. Set before any AWT use.
    System.setProperty("java.awt.headless", "true")
    AppDirs.migrateLegacyLayout()
    // Library scans downscale covers with Compose's Skia binding.
    CoverScaler.install(SkikoCoverScaler)
    DesktopCredentialProtection.install()
    val version = System.getProperty("qplayer.app.version", "dev")
    // Plugins are version-checked while the controller starts them.
    PluginCompatibility.setHostVersion(version)
    // Lyric fonts must be in place before settings load applies the font selection.
    BundledLyricFonts.install()
    LyricFontHost.install(SkiaLyricFontHost())

    val controller = PlayerController(MiniaudioAudioBackend(), DesktopMetadataReader())
    controller.setHostPlatform("desktop")
    controller.setCurrentVersion(version)
    val settings = SettingsCore()
    settings.setDefault("musicFolder", File(System.getProperty("user.home", "."), "Music").absolutePath)
    settings.setDefault("cacheFolder", AppDirs.cacheBase())
    val bridge = ControllerBridge(controller, settings, JsonSettingsStore(), SettingsCatalog.DESKTOP)
    val lyricScene = SkiaLyricScene(controller, settings)

    nucleusApplication(args) {
        var windowVisible by remember { mutableStateOf(true) }

        QPlayerTray(
            bridge = bridge,
            onShow = { windowVisible = true },
            onQuit = {
                bridge.close()
                lyricScene.dispose()
                exitApplication()
            },
        )

        // Closing the window keeps playback in the tray; quit lives in the tray menu.
        DecoratedWindow(
            onCloseRequest = { windowVisible = false },
            visible = windowVisible,
            title = "QPlayer",
            state = rememberWindowState(size = DpSize(1100.dp, 720.dp)),
            minimumSize = DpSize(420.dp, 560.dp),
        ) {
            TitleBar {
                Text(
                    text = "QPlayer",
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 12.dp),
                )
            }
            QPlayerApp(bridge, lyricScene.scene)
        }
    }
}

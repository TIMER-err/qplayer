package dev.t1m3.qplayer.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import dev.t1m3.qplayer.app.bridge.DarkMode
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.LocalUiColors
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import dev.t1m3.qplayer.app.design.uiColors
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Seed when Monet is on but no cover has been analysed yet (Material baseline purple). */
private const val DEFAULT_SEED = 0xFF6750A4.toInt()

/**
 * The app's miuix theme (`Main.qml`'s `Theme.dynamicColors` / `StyleManager.isDarkTheme`
 * bindings): light/dark from the `darkMode` setting (System follows the OS), and with
 * `monet` on a palette derived from the current cover's seed colour. Provides the `Ui`
 * colour roles and the UI font on top, and reports the OS theme to the core, which
 * resolves `darkMode = System` for the parts it draws itself.
 *
 * Emits no layout, so a host can put window chrome (the desktop title bar) inside it
 * next to [QPlayerApp].
 *
 * @param fontFamily the UI face from the host (`rememberUiFontFamily`)
 */
@Composable
fun QPlayerTheme(bridge: PlayerBridge, fontFamily: FontFamily, content: @Composable () -> Unit) {
    val settings by bridge.settings.state.collectAsState()
    val appearance = settings.appearance
    val systemDark = isSystemInDarkTheme()
    LaunchedEffect(systemDark) { bridge.settings.setSystemDark(systemDark) }
    val dark = when (appearance.darkMode) {
        DarkMode.System -> systemDark
        DarkMode.Light -> false
        DarkMode.Dark -> true
    }
    val mode = when {
        appearance.monet -> if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight
        else -> if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light
    }
    val seed = appearance.seedArgb ?: DEFAULT_SEED
    val controller = remember(mode, seed) {
        ThemeController(colorSchemeMode = mode, keyColor = Color(seed))
    }
    MiuixTheme(controller = controller) {
        CompositionLocalProvider(
            LocalUiColors provides uiColors(dark, appearance.monet),
            LocalUiFontFamily provides fontFamily,
            content = content,
        )
    }
}

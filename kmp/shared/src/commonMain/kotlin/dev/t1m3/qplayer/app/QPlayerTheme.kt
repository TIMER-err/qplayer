package dev.t1m3.qplayer.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Seed when Monet is on but no cover has been analysed yet (Material baseline purple). */
private const val DEFAULT_SEED = 0xFF6750A4.toInt()

/**
 * The app's miuix theme: light/dark from the `darkMode` setting (System follows the
 * OS), and with `monet` on a palette derived from the current cover's seed colour.
 * Reports the OS theme to the core, which resolves `darkMode = System` for the parts
 * it draws itself (the lyric page).
 */
@Composable
fun QPlayerTheme(appearance: Appearance, onSystemDark: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    LaunchedEffect(systemDark) { onSystemDark(systemDark) }
    val mode = when (appearance.darkMode) {
        DarkMode.System -> if (appearance.monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
        DarkMode.Light -> if (appearance.monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        DarkMode.Dark -> if (appearance.monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
    }
    val seed = appearance.seedArgb ?: DEFAULT_SEED
    val controller = remember(mode, seed) {
        ThemeController(colorSchemeMode = mode, keyColor = Color(seed))
    }
    MiuixTheme(controller = controller, content = content)
}

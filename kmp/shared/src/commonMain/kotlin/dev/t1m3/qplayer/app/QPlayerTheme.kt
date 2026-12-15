package dev.t1m3.qplayer.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.t1m3.qplayer.app.resources.*
import org.jetbrains.compose.resources.Font
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import dev.t1m3.qplayer.app.bridge.DarkMode
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.IosPagePalette
import dev.t1m3.qplayer.app.design.LocalUiColors
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import dev.t1m3.qplayer.app.design.uiColors
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Seed when Monet is on but no cover has been analysed yet (Material baseline purple). */
internal val LocalClaudeDesign = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Public accessor for the bundled Anthropic Mono typeface so desktop modules can render Anthropic mono metadata. */
@Composable
fun claudeMonoFontFamily(): FontFamily = dev.t1m3.qplayer.app.design.claudeMono()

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
fun QPlayerTheme(
    bridge: PlayerBridge,
    fontFamily: FontFamily,
    iosPalette: IosPagePalette? = null,
    content: @Composable () -> Unit,
) {
    val settings by bridge.settings.state.collectAsState()
    val appearance = settings.appearance
    val systemDark = isSystemInDarkTheme()
    LaunchedEffect(systemDark) { bridge.settings.setSystemDark(systemDark) }
    val dark = iosPalette?.dark ?: when (appearance.darkMode) {
        DarkMode.System -> systemDark
        DarkMode.Light -> false
        DarkMode.Dark -> true
    }
    val claude = iosPalette == null && settings.int("desktopInterfaceMode") == 2
    val mode = when {
        !claude && iosPalette == null && appearance.monet -> if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight
        else -> if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light
    }
    val seed = if (iosPalette == null) appearance.seedArgb ?: DEFAULT_SEED else DEFAULT_SEED
    val controller = remember(mode, seed, claude) {
        if (claude) ThemeController(colorSchemeMode = mode,
            lightColors = top.yukonga.miuix.kmp.theme.lightColorScheme(
                primary = Color(0xFF141413), onPrimary = Color.White, surface = Color(0xFFF3F4EF),
                surfaceContainer = Color(0xFFFFFFFF), secondaryVariant = Color(0xFFE7E8E3), onSurface = Color(0xFF141413)),
            darkColors = top.yukonga.miuix.kmp.theme.darkColorScheme(
                primary = Color(0xFFF1EEE5), onPrimary = Color(0xFF141413), surface = Color(0xFF1F1E1B),
                surfaceContainer = Color(0xFF292823), secondaryVariant = Color(0xFF34332E), onSurface = Color(0xFFF1EEE5)))
        else
        ThemeController(colorSchemeMode = mode, keyColor = Color(seed))
    }
    MiuixTheme(controller = controller) {
        val base = uiColors(dark, !claude && iosPalette == null && appearance.monet)
        val colors = if (claude) base.copy(
            background = if (dark) Color(0xFF1F1E1B) else Color(0xFFF3F4EF),
            sidebar = if (dark) Color(0xFF252420) else Color(0xFFF3F4EF),
            surfaceRaised = if (dark) Color(0xFF2C2B26) else Color(0xFFFFFFFF),
            surfaceSunken = if (dark) Color(0xFF282722) else Color(0xFFEAEBE5),
            textPrimary = if (dark) Color(0xFFF1EEE5) else Color(0xFF141413),
            textSecondary = if (dark) Color(0xFFBAB5A9) else Color(0xFF63645E),
            accent = if (dark) Color(0xFFF1EEE5) else Color(0xFF141413),
            onAccent = if (dark) Color(0xFF141413) else Color.White,
            accentSoft = if (dark) Color(0xFF34332E) else Color(0xFFDBDBD9),
            hairline = if (dark) Color(0xFF3E3B33) else Color(0xFFE2E3DC),
            hint = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB),
            brandAccent = if (dark) Color(0xFFE08667) else Color(0xFFD97757),
        ) else if (iosPalette == null) base else base.copy(
            background = iosPalette.background,
            sidebar = iosPalette.sidebar,
            surfaceRaised = if (dark) Color(0xFF2C2C2E) else Color(0xFFF2F2F4),
            textPrimary = if (dark) Color.White else Color(0xFF1D1D1F),
            textSecondary = if (dark) Color(0xFFB6B5BB) else Color(0xFF626267),
            accent = if (dark) Color(0xFF64D2FF) else Color(0xFF0066CC),
            onAccent = if (dark) Color.Black else Color.White,
            accentSoft = if (dark) Color(0x1FFFFFFF) else Color(0x0D000000),
        )
        CompositionLocalProvider(
            LocalClaudeDesign provides claude,
            dev.t1m3.qplayer.app.design.LocalClaudeSerif provides dev.t1m3.qplayer.app.design.claudeSerif(),
            LocalUiColors provides colors,
            LocalUiFontFamily provides if (claude) dev.t1m3.qplayer.app.design.claudeSans() else fontFamily,
            content = content,
        )
    }
}

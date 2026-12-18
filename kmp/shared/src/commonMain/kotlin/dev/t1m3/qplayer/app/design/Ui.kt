package dev.t1m3.qplayer.app.design

import dev.t1m3.qplayer.app.resources.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Design tokens, ported one-to-one from the QML UI's `design/Ui.qml`: spacing,
 * radii, type scale, metrics, motion and the colour roles derived from the miuix
 * scheme. Take every size, duration and colour from here.
 *
 * QML sizes were logical pixels after the UI scale; they map to dp/sp one to one.
 */
object Ui {
    // ---- breakpoints (window width) -----------------------------------------
    val compactMax: Dp = 600.dp
    val expandedMin: Dp = 840.dp

    /** Page side padding for a content width. */
    fun gutter(width: Dp): Dp = when {
        width >= expandedMin -> 32.dp
        width >= compactMax -> 24.dp
        else -> 16.dp
    }

    val readableMax: Dp = 920.dp

    // ---- spacing ------------------------------------------------------------
    val space1: Dp = 4.dp
    val space2: Dp = 8.dp
    val space3: Dp = 12.dp
    val space4: Dp = 16.dp
    val space5: Dp = 20.dp
    val space6: Dp = 24.dp
    val space8: Dp = 32.dp
    val space10: Dp = 40.dp

    // ---- radii --------------------------------------------------------------
    val radiusXs: Dp = 6.dp
    val radiusSm: Dp = 10.dp
    val radiusMd: Dp = 14.dp
    val radiusLg: Dp = 20.dp
    val radiusXl: Dp = 28.dp
    val radiusFull: Dp = 999.dp

    // ---- type scale ---------------------------------------------------------
    val textDisplay: TextUnit = 32.sp
    val textTitle1: TextUnit = 26.sp
    val textTitle2: TextUnit = 20.sp
    val textHeadline: TextUnit = 16.sp
    val textBody: TextUnit = 15.sp
    val textCallout: TextUnit = 14.sp
    val textCaption: TextUnit = 12.sp
    val textMicro: TextUnit = 11.sp

    /** The QML UI used exactly two weights; "bold" was DemiBold, drawn bold. */
    val weightBold: FontWeight = FontWeight.SemiBold
    val weightRegular: FontWeight = FontWeight.Normal

    // ---- metrics ------------------------------------------------------------
    val headerHeight: Dp = 64.dp
    val iconButton: Dp = 40.dp
    val iconSize: Dp = 22.dp
    val rowHeight: Dp = 64.dp
    val pillHeight: Dp = 36.dp
    val sidebarWide: Dp = 232.dp
    val sidebarNarrow: Dp = 80.dp
    val playerBarHeight: Dp = 76.dp
    val heroCoverWide: Dp = 200.dp
    val heroCoverCompact: Dp = 148.dp

    // ---- motion (ms) ----------------------------------------------------------
    const val motionInstant: Int = 90
    const val motionFast: Int = 140
    const val motionBase: Int = 200
    const val motionSlow: Int = 260
    const val motionEmphasized: Int = 420

    // Qt easing curves as CSS cubic-béziers (easings.net), the closest Compose form.
    val easeEnter: Easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)       // OutCubic
    val easeLeave: Easing = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)       // InCubic
    val easeMove: Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)        // InOutCubic
    val easeEmphasize: Easing = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)    // OutQuart
    val easePop: Easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)      // OutBack
    val easeLoop: Easing = LinearEasing

    // ---- colours --------------------------------------------------------------
    val colors: UiColors
        @Composable @ReadOnlyComposable get() = LocalUiColors.current

    /** "m:ss"; "0:00" for a non-positive time. */
    fun formatTime(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val total = ms / 1000L
        return "${total / 60L}:${(total % 60L).toString().padStart(2, '0')}"
    }
}

/** Fixed desktop iOS surfaces, shared by the window chrome and detail screens. */
enum class IosPagePalette(val background: Color, val sidebar: Color, val dark: Boolean) {
    Browse(Color(0xFFFAF9F5), Color(0xFFF4F2EC), false),
    Artist(Color(0xFF161616), Color(0xFF1F1F20), true),
    Album(Color(0xFF151213), Color(0xFF211E20), true),
}

/** Colour roles of `Ui.qml`, resolved against the current miuix scheme and dark state. */
@Immutable
data class UiColors(
    val dark: Boolean,
    val monet: Boolean = true,
    val background: Color,
    val surfaceRaised: Color,
    val surfaceSunken: Color,
    val surfaceHover: Color,
    val surfacePressed: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val danger: Color,
    val like: Color,
    val scrim: Color,
    /** miuix QML `inverseSurface` / `inverseOnSurface`, used by toasts. */
    val inverseSurface: Color,
    val inverseOnSurface: Color,
    val sidebar: Color = background,
    /** Subtle indicator / micro-hint color (blue in Claude mode, defaults to accent). */
    val hint: Color = accent,
    /** Signature warm brand accent (terracotta orange in Claude mode, defaults to accent). */
    val brandAccent: Color = accent,
) {
    /** `Ui.accentAlpha(a)`: the accent at alpha [a], for gradients. */
    fun accentAlpha(a: Float): Color = accent.copy(alpha = a)

    /** `Ui.surfaceAlpha(a)`: the page background at alpha [a]. */
    fun surfaceAlpha(a: Float): Color = background.copy(alpha = a)
}

@Composable
@ReadOnlyComposable
internal fun uiColors(dark: Boolean, monet: Boolean): UiColors {
    val c = MiuixTheme.colorScheme
    return UiColors(
        dark = dark,
        monet = monet,
        background = c.surface,
        surfaceRaised = c.surfaceContainer,
        surfaceSunken = if (dark) Color(0x14FFFFFF) else Color(0x0A000000),
        surfaceHover = if (dark) Color(0x14FFFFFF) else Color(0x0D000000),
        surfacePressed = if (dark) Color(0x24FFFFFF) else Color(0x17000000),
        hairline = if (dark) Color(0x1FFFFFFF) else Color(0x14000000),
        textPrimary = c.onSurface,
        textSecondary = c.onSurfaceVariantSummary,
        textTertiary = c.onSurfaceVariantActions,
        accent = c.primary,
        onAccent = c.onPrimary,
        accentSoft = c.primary.copy(alpha = if (dark) 0.22f else 0.12f),
        danger = c.error,
        like = Color(0xFFFF4D6D),
        scrim = if (dark) Color(0x99000000) else Color(0x52000000),
        inverseSurface = if (dark) Color(0xFFF2F2F2) else Color(0xFF242424),
        inverseOnSurface = if (dark) Color(0xFF242424) else Color(0xFFF2F2F2),
    )
}

val LocalUiColors = staticCompositionLocalOf<UiColors> { error("Ui colours are provided by QPlayerTheme") }

/**
 * The UI text face: the bundled PingFang SC (Regular and Medium) once the host has
 * provided it, the platform default until then.
 */
val LocalUiFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

/** A `Ui.qml`-style text style: one of the type-scale sizes, regular or bold. */
@Composable
@ReadOnlyComposable
fun uiText(size: TextUnit, bold: Boolean = false, color: Color = Color.Unspecified): TextStyle = TextStyle(
    fontFamily = if (dev.t1m3.qplayer.app.LocalClaudeDesign.current && size >= 20.sp) LocalClaudeSerif.current else LocalUiFontFamily.current,
    fontSize = size,
    fontWeight = if (bold) Ui.weightBold else Ui.weightRegular,
    color = color,
)


internal val LocalClaudeSerif = staticCompositionLocalOf<FontFamily> { FontFamily.Serif }

@Composable
internal fun claudeSans(): FontFamily = FontFamily(
    org.jetbrains.compose.resources.Font(Res.font.claude_sans_regular, FontWeight.Normal, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_sans_italic, FontWeight.Normal, androidx.compose.ui.text.font.FontStyle.Italic),
    org.jetbrains.compose.resources.Font(Res.font.claude_sans_medium, FontWeight.Medium, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_sans_semibold, FontWeight.SemiBold, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_sans_bold, FontWeight.Bold, androidx.compose.ui.text.font.FontStyle.Normal),
)

@Composable
internal fun claudeSerif(): FontFamily = FontFamily(
    org.jetbrains.compose.resources.Font(Res.font.claude_serif_regular, FontWeight.Normal, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_serif_italic, FontWeight.Normal, androidx.compose.ui.text.font.FontStyle.Italic),
    org.jetbrains.compose.resources.Font(Res.font.claude_serif_semibold, FontWeight.Medium, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_serif_semibold, FontWeight.SemiBold, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_serif_bold, FontWeight.Bold, androidx.compose.ui.text.font.FontStyle.Normal),
)

@Composable
internal fun claudeMono(): FontFamily = FontFamily(
    org.jetbrains.compose.resources.Font(Res.font.claude_mono_regular, FontWeight.Normal, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_mono_medium, FontWeight.Medium, androidx.compose.ui.text.font.FontStyle.Normal),
    org.jetbrains.compose.resources.Font(Res.font.claude_mono_medium, FontWeight.Bold, androidx.compose.ui.text.font.FontStyle.Normal),
)

// Lens adapted from miuix v0.9.4's example/shared/src/commonMain/kotlin/component/liquid/Lens.kt.
// Copyright 2026, compose-miuix-ui contributors
// Based on Kyant0/AndroidLiquidGlass. SPDX-License-Identifier: Apache-2.0

package dev.t1m3.qplayer.app.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.Appearance
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.shell.swallowInput
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.colorControls
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.runtimeShaderEffect
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

private val GlassShadow = Shadow(radius = 8.dp, color = Color.Black.copy(alpha = 0.22f))

@Composable
internal fun Modifier.playbackGlass(
    backdrop: Backdrop?,
    shape: Shape,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    val surface = MiuixTheme.colorScheme.surfaceContainer
    if (backdrop == null || !isRuntimeShaderSupported()) return background(surface, shape)
    val tint = surface.copy(alpha = 0.4f)
    val rim = if (Ui.colors.dark) Highlight.GlassStrokeSmallDark else Highlight.GlassStrokeSmallLight
    return dropShadow(shape, GlassShadow).drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = effects@{
            if (size.isEmpty()) return@effects
            val refraction = 24.dp.toPx()
            padding = maxOf(padding, refraction)
            colorControls(brightness = 0f, contrast = 1f, saturation = 1.5f)
            blur(4.dp.toPx())
            capsuleLens(refraction)
        },
        layerBlock = layerBlock,
        highlight = { rim },
        onDrawSurface = { drawRect(tint) },
    )
}

@Composable
@ReadOnlyComposable
internal fun playbackPanelScrimAlpha(): Float = if (Ui.colors.dark) 0.28f else 0.36f

private const val PANEL_DEFAULT_SEED = 0xFF6750A4.toInt()
private val SmokedGlassBase = Color(0xFF111318)
private val SmokedGlassFallback = Color(0xFF14161B)
private val LightGlassBase = Color(0xFFF6F7FA)
private val LightGlassFallback = Color(0xFFF7F8FB)

/**
 * Adapts Miuix & [UiColors] frameless translucent tokens inside playback overlay panels
 * to the active global Light/Dark mode while preserving the album-art Monet seed.
 */
@Composable
internal fun PlaybackPanelTheme(
    appearance: Appearance,
    content: @Composable () -> Unit,
) {
    val dark = Ui.colors.dark
    val mode = when {
        dark && appearance.monet -> ColorSchemeMode.MonetDark
        dark -> ColorSchemeMode.Dark
        appearance.monet -> ColorSchemeMode.MonetLight
        else -> ColorSchemeMode.Light
    }
    val seed = appearance.seedArgb ?: PANEL_DEFAULT_SEED
    val controller = remember(mode, seed) {
        ThemeController(colorSchemeMode = mode, keyColor = Color(seed))
    }
    MiuixTheme(controller = controller) {
        val base = uiColors(dark = dark)
        val panelColors = remember(base, dark) {
            if (dark) {
                base.copy(
                    background = Color(0xFF121418),
                    surfaceRaised = Color.White.copy(alpha = 0.06f),
                    surfaceSunken = Color.White.copy(alpha = 0.04f),
                    surfaceHover = Color.White.copy(alpha = 0.09f),
                    surfacePressed = Color.White.copy(alpha = 0.14f),
                    hairline = Color.White.copy(alpha = 0.06f),
                    textPrimary = Color.White.copy(alpha = 0.94f),
                    textSecondary = Color.White.copy(alpha = 0.62f),
                    textTertiary = Color.White.copy(alpha = 0.38f),
                )
            } else {
                base.copy(
                    background = LightGlassBase,
                    surfaceRaised = Color.Black.copy(alpha = 0.045f),
                    surfaceSunken = Color.Black.copy(alpha = 0.035f),
                    surfaceHover = Color.Black.copy(alpha = 0.06f),
                    surfacePressed = Color.Black.copy(alpha = 0.11f),
                    hairline = Color.Black.copy(alpha = 0.06f),
                    textPrimary = Color(0xFF14161B).copy(alpha = 0.94f),
                    textSecondary = Color(0xFF14161B).copy(alpha = 0.62f),
                    textTertiary = Color(0xFF14161B).copy(alpha = 0.40f),
                )
            }
        }
        CompositionLocalProvider(LocalUiColors provides panelColors, content = content)
    }
}

/**
 * Airy frameless frosted glass for playback overlay cards/sheets: single-pass 14dp hardware blur
 * over a lazily recorded backdrop with adaptive translucent tint and no gradient sheen or border overdraw.
 */
@Composable
internal fun Modifier.playbackPanelBlur(
    backdrop: Backdrop?,
    shape: Shape,
    fallbackColor: Color = Color.Unspecified,
    tintColor: Color = Color.Unspecified,
    blurRadius: Dp = 14.dp,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    val dark = Ui.colors.dark
    val resolvedFallback = if (fallbackColor != Color.Unspecified) {
        fallbackColor
    } else if (dark) {
        SmokedGlassFallback.copy(alpha = 0.92f)
    } else {
        LightGlassFallback.copy(alpha = 0.94f)
    }
    val resolvedTint = if (tintColor != Color.Unspecified) {
        tintColor
    } else if (dark) {
        SmokedGlassBase.copy(alpha = 0.55f)
    } else {
        LightGlassBase.copy(alpha = 0.70f)
    }
    if (backdrop == null || !isRuntimeShaderSupported()) {
        val transformed = if (layerBlock != null) graphicsLayer(layerBlock) else this
        return transformed
            .clip(shape)
            .background(resolvedFallback, shape)
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = effects@{
            if (size.isEmpty()) return@effects
            blur(blurRadius.toPx())
        },
        layerBlock = layerBlock,
    )
        .background(resolvedTint, shape)
        .clip(shape)
}

@Composable
@ReadOnlyComposable
internal fun playbackPanelHairline(): Color = Ui.colors.hairline

/**
 * Shared floating glass drawer (landscape right) / bottom sheet (portrait) scaffold for playback
 * overlay panels, unifying scrim dismissal, floating rounded geometry, smoked blur, and header.
 */
@Composable
internal fun PlaybackDockedSheet(
    open: Boolean,
    title: String,
    topPad: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    bottomInset: Dp = 0.dp,
    backdrop: Backdrop? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.(landscape: Boolean, sheetWidth: Dp) -> Unit,
) {
    val k by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (open) Ui.motionSlow else Ui.motionBase,
            easing = if (open) Ui.easeEnter else Ui.easeLeave,
        ),
    )
    if (!open && k <= 0.005f) return

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val sheetW = if (landscape) (maxWidth * 0.44f).coerceIn(320.dp, 460.dp) else maxWidth
        val maxSheetH = (maxHeight - topPad - 24.dp).coerceAtLeast(240.dp)
        val sheetH = if (landscape) maxHeight else (maxHeight * 0.76f).coerceIn(320.dp.coerceAtMost(maxSheetH), maxSheetH)
        val corner = Ui.radiusXl
        val shape = if (landscape) {
            RoundedCornerShape(topStart = corner, topEnd = 0.dp, bottomStart = corner, bottomEnd = 0.dp)
        } else {
            RoundedCornerShape(topStart = corner, topEnd = corner, bottomStart = 0.dp, bottomEnd = 0.dp)
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = playbackPanelScrimAlpha() * k))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = open,
                    onClick = onDismiss,
                ),
        )

        val cardModifier = if (landscape) {
            Modifier
                .align(Alignment.TopEnd)
                .width(sheetW)
                .fillMaxHeight()
        } else {
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetH)
        }

        Column(
            cardModifier
                .playbackPanelBlur(
                    backdrop = backdrop,
                    shape = shape,
                    layerBlock = {
                        alpha = (k * 1.4f).coerceIn(0f, 1f)
                        if (landscape) {
                            translationX = sheetW.toPx() * (1f - k)
                        } else {
                            translationY = sheetH.toPx() * (1f - k)
                        }
                    },
                )
                .swallowInput(),
        ) {
            if (landscape && topPad > 0.dp) {
                Spacer(Modifier.height(topPad))
            } else if (!landscape) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .background(
                                if (Ui.colors.dark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.16f),
                                CircleShape,
                            ),
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(Ui.headerHeight)
                    .padding(start = 20.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        text = title,
                        style = uiText(Ui.textHeadline, bold = true, color = Ui.colors.textPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = subtitle,
                            style = uiText(Ui.textMicro, color = Ui.colors.textSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = headerActions,
                )
                Spacer(Modifier.width(8.dp))
                GlyphIconButton(
                    icon = "close",
                    onClick = onDismiss,
                    width = 34.dp,
                    height = 34.dp,
                    iconSize = 18.dp,
                    containerColor = if (Ui.colors.dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f),
                    contentColor = Ui.colors.textPrimary,
                )
            }

            PlaybackPanelDivider()
            content(landscape, sheetW)
        }
    }
}

@Composable
internal fun PlaybackPanelDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(0.5.dp)
            .background(playbackPanelHairline()),
    )
}

@Composable
internal fun PlaybackPanelSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(
            text = title,
            style = uiText(
                Ui.textCaption,
                bold = true,
                color = if (Ui.colors.dark) Color.White.copy(alpha = 0.72f) else Ui.colors.textSecondary,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        content()
    }
}

@Composable
internal fun PlaybackPanelChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val dark = Ui.colors.dark
    val shape = RoundedCornerShape(Ui.radiusFull)
    val bg = if (dark) {
        when {
            !enabled -> Color.White.copy(alpha = 0.03f)
            selected -> Color.White.copy(alpha = 0.90f)
            else -> Color.White.copy(alpha = 0.08f)
        }
    } else {
        when {
            !enabled -> Color.Black.copy(alpha = 0.03f)
            selected -> Color(0xFF181A20)
            else -> Color.Black.copy(alpha = 0.06f)
        }
    }
    val fg = if (dark) {
        when {
            !enabled -> Color.White.copy(alpha = 0.26f)
            selected -> Color(0xFF111318)
            else -> Color.White.copy(alpha = 0.86f)
        }
    } else {
        when {
            !enabled -> Color.Black.copy(alpha = 0.26f)
            selected -> Color.White
            else -> Color(0xFF14161B).copy(alpha = 0.88f)
        }
    }
    val hPad = if (compact) 12.dp else 14.dp
    val vPad = if (compact) 6.dp else 8.dp
    Box(
        Modifier
            .clip(shape)
            .background(bg, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = hPad, vertical = vPad),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = uiText(if (compact) Ui.textMicro else Ui.textCaption, bold = selected && enabled, color = fg),
            maxLines = 1,
        )
    }
}

// The glass surfaces are capsules. Both the bar and its indicator share the same lens.
internal fun BackdropEffectScope.capsuleLens(
    height: Float,
    amount: Float = height,
    depth: Boolean = false,
    dispersion: Float = 0f,
) {
    if (size.isEmpty() || height <= 0f || amount <= 0f) return
    padding = maxOf(padding, amount)
    val scale = downscaleFactor.coerceAtLeast(1)
    runtimeShaderEffect("QPlayerCapsuleLens", CapsuleLens, "content") {
        setFloatUniform("halfSize", size.width * 0.5f / scale, size.height * 0.5f / scale)
        setFloatUniform("padding", padding / scale)
        setFloatUniform("radius", size.minDimension * 0.5f / scale)
        setFloatUniform("refractionHeight", height / scale)
        setFloatUniform("refractionAmount", amount / scale)
        setFloatUniform("depthEffect", if (depth) 1f else 0f)
        setFloatUniform("dispersion", dispersion)
    }
}

private const val CapsuleLens = """
uniform shader content;
uniform float2 halfSize;
uniform float padding;
uniform float radius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float dispersion;

half4 main(float2 coord) {
    float2 centered = coord - padding - halfSize;
    float2 corner = abs(centered) - (halfSize - radius);
    float sd = length(max(corner, 0.0)) - radius + min(max(corner.x, corner.y), 0.0);
    if (-sd >= refractionHeight) return content.eval(coord);

    float x = 1.0 + min(sd, 0.0) / refractionHeight;
    float depth = (1.0 - sqrt(1.0 - x * x)) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 gradCorner = abs(centered) - (halfSize - gradRadius);
    float gx = step(gradCorner.y, gradCorner.x);
    float2 grad = max(gradCorner.x, gradCorner.y) > 0.0 ? normalize(max(gradCorner, 0.0)) : float2(gx, 1.0 - gx);
    grad *= sign(centered);
    if (depthEffect > 0.0) grad = normalize(grad + centered / max(length(centered), 0.001));
    float2 displacement = depth * grad;
    float2 refracted = coord - displacement;
    if (dispersion <= 0.0) return content.eval(refracted);

    float2 separation = -displacement * dispersion * (centered.x * centered.y) / (halfSize.x * halfSize.y);
    half4 red = content.eval(refracted + separation);
    half4 orange = content.eval(refracted + separation * (2.0 / 3.0));
    half4 yellow = content.eval(refracted + separation * (1.0 / 3.0));
    half4 green = content.eval(refracted);
    half4 cyan = content.eval(refracted - separation * (1.0 / 3.0));
    half4 blue = content.eval(refracted - separation * (2.0 / 3.0));
    half4 purple = content.eval(refracted - separation);
    return half4(
        (red.r + orange.r + yellow.r + purple.r * 0.5) / 3.5,
        (orange.g * 0.5 + yellow.g + green.g + cyan.g) / 3.5,
        (cyan.b + blue.b + purple.b) / 3.0,
        (red.a + orange.a + yellow.a + green.a + cyan.a + blue.a + purple.a) / 7.0
    );
}
"""

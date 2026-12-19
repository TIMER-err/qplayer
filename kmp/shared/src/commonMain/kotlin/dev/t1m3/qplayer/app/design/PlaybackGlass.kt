// Lens adapted from miuix v0.9.4's example/shared/src/commonMain/kotlin/component/liquid/Lens.kt.
// Copyright 2026, compose-miuix-ui contributors
// Based on Kyant0/AndroidLiquidGlass. SPDX-License-Identifier: Apache-2.0

package dev.t1m3.qplayer.app.design

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.colorControls
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.runtimeShaderEffect
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val GlassShadow = Shadow(radius = 8.dp, color = Color.Black.copy(alpha = 0.22f))
private val GaussianBlurShadow = Shadow(radius = 8.dp, color = Color.Black.copy(alpha = 0.12f))

/** Sample the page into the capsule and blur only that layer, below the transport controls. */
@Composable
internal fun Modifier.playbackBlur(backdrop: Backdrop, shape: Shape): Modifier {
    val colors = Ui.colors
    val tint = colors.surfaceRaised.copy(alpha = if (colors.dark) 0.62f else 0.72f)
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = { blur(18.dp.toPx()) },
        highlight = { null },
        onDrawSurface = { drawRect(tint) },
    )
}

@Composable
internal fun gaussianBlurTint(): Color {
    val base = when {
        Ui.colors.monet && Ui.colors.dark -> Ui.colors.surfaceRaised
        Ui.colors.monet -> MiuixTheme.colorScheme.surface
        Ui.colors.dark -> Color(0xFF323232)
        else -> Color.White
    }
    return base.copy(alpha = 0.7f)
}

@Composable
internal fun Modifier.playbackGlass(
    backdrop: Backdrop?,
    shape: Shape,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    glassEffectStyle: Int = 0,
    alpha: (() -> Float)? = null,
    corner: androidx.compose.ui.unit.Dp? = null,
): Modifier {
    val surface = MiuixTheme.colorScheme.surfaceContainer
    if (backdrop == null || !isRuntimeShaderSupported()) {
        return if (alpha == null) {
            background(surface, shape)
        } else {
            drawWithCache {
                val path = Path().apply {
                    addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache))
                }
                onDrawBehind {
                    val a = alpha().coerceIn(0f, 1f)
                    if (a > 0f) {
                        drawPath(path, surface.copy(alpha = surface.alpha * a))
                    }
                }
            }
        }
    }

    val gaussianBlur = glassEffectStyle == 1
    val tint = if (gaussianBlur) gaussianBlurTint() else surface.copy(alpha = 0.4f)

    val rim = if (!gaussianBlur) {
        if (Ui.colors.dark) Highlight.GlassStrokeSmallDark else Highlight.GlassStrokeSmallLight
    } else null

    val shadow = if (gaussianBlur) GaussianBlurShadow else GlassShadow
    val shadowAndLayer = if (alpha == null) {
        dropShadow(shape, shadow)
    } else {
        val graphicsContext = LocalGraphicsContext.current
        val shadowPainter = remember(graphicsContext, shape, shadow) {
            graphicsContext.shadowContext.createDropShadowPainter(shape, shadow)
        }
        this
            .drawWithCache {
                val path = Path().apply {
                    addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache))
                }
                onDrawBehind {
                    val a = alpha().coerceIn(0f, 1f)
                    if (a > 0f) {
                        clipPath(path, ClipOp.Difference) {
                            with(shadowPainter) { draw(size, alpha = a) }
                        }
                    }
                }
            }
            .graphicsLayer { this.alpha = alpha().coerceIn(0f, 1f) }
    }
    return shadowAndLayer.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = effects@{
            if (size.isEmpty()) return@effects
            val refraction = 24.dp.toPx()
            padding = maxOf(padding, refraction)
            colorControls(brightness = 0f, contrast = 1f, saturation = 1.5f)
            if (gaussianBlur) {
                blur(48.dp.toPx())
            } else {
                blur(4.dp.toPx())
                capsuleLens(refraction, cornerRadius = corner?.toPx())
            }
        },
        layerBlock = layerBlock,
        highlight = rim?.let { { it } },
        onDrawSurface = { drawRect(tint) },
    )
}

// The glass surfaces are capsules. Both the bar and its indicator share the same lens.
internal fun BackdropEffectScope.capsuleLens(
    height: Float,
    amount: Float = height,
    depth: Boolean = false,
    dispersion: Float = 0f,
    cornerRadius: Float? = null,
) {
    if (size.isEmpty() || height <= 0f || amount <= 0f) return
    padding = maxOf(padding, amount)
    val scale = downscaleFactor.coerceAtLeast(1)
    runtimeShaderEffect("QPlayerCapsuleLens", CapsuleLens, "content") {
        setFloatUniform("halfSize", size.width * 0.5f / scale, size.height * 0.5f / scale)
        setFloatUniform("padding", padding / scale)
        setFloatUniform("radius", (cornerRadius ?: (size.minDimension * .5f)) / scale)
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
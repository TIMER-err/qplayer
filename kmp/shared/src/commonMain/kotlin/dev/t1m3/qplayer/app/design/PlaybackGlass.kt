// Lens adapted from miuix v0.9.4's example/shared/src/commonMain/kotlin/component/liquid/Lens.kt.
// Copyright 2026, compose-miuix-ui contributors
// Based on Kyant0/AndroidLiquidGlass. SPDX-License-Identifier: Apache-2.0

package dev.t1m3.qplayer.app.design

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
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
private const val GaussianBlurStep = 40f

@Composable
internal fun Modifier.playbackGlass(
    backdrop: Backdrop?,
    shape: Shape,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    glassEffectStyle: Int = 0,
): Modifier {
    val surface = MiuixTheme.colorScheme.surfaceContainer
    if (backdrop == null || !isRuntimeShaderSupported()) return background(surface, shape)

    val gaussianBlur = glassEffectStyle == 1
    val effectiveBlurStep = if (gaussianBlur) GaussianBlurStep else 3f
    val tint = if (gaussianBlur) {
        val backgroundTint = when {
            Ui.colors.monet && Ui.colors.dark -> lerp(MiuixTheme.colorScheme.primaryContainer, Color.Black, 0.1f)
            Ui.colors.monet -> MiuixTheme.colorScheme.surface
            Ui.colors.dark -> Color(0xFF323232)
            else -> Color.White
        }
        backgroundTint.copy(alpha = 0.7f)
    } else {
        surface.copy(alpha = 0.4f)
    }

    val rim = if (!gaussianBlur) {
        if (Ui.colors.dark) Highlight.GlassStrokeSmallDark else Highlight.GlassStrokeSmallLight
    } else null

    val shadow = if (gaussianBlur) GaussianBlurShadow else GlassShadow
    return dropShadow(shape, shadow).drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = effects@{
            if (size.isEmpty()) return@effects
            val refraction = 24.dp.toPx()
            padding = maxOf(padding, refraction)
            colorControls(brightness = 0f, contrast = 1f, saturation = 1.5f)
            blur(effectiveBlurStep.dp.toPx())
            if (gaussianBlur) capsuleGaussianBlur(refraction)
            else capsuleLens(refraction)
        },
        layerBlock = layerBlock,
        highlight = if (rim != null) { { rim } } else null,
        onDrawSurface = { drawRect(tint) },
    )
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

internal fun BackdropEffectScope.capsuleGaussianBlur(
    height: Float,
    blurStep: Float = GaussianBlurStep,
) {
    if (size.isEmpty() || height <= 0f) return
    padding = maxOf(padding, height)
    val scale = downscaleFactor.coerceAtLeast(1)
    runtimeShaderEffect("QPlayerCapsuleGaussianBlur", CapsuleGaussianBlur, "content") {
        setFloatUniform("halfSize", size.width * 0.5f / scale, size.height * 0.5f / scale)
        setFloatUniform("padding", padding / scale)
        setFloatUniform("radius", size.minDimension * 0.5f / scale)
        setFloatUniform("blurStep", blurStep / scale)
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

private const val CapsuleGaussianBlur = """
uniform shader content;
uniform float2 halfSize;
uniform float padding;
uniform float radius;
uniform float blurStep;

float getCapsuleSd(float2 p, float2 halfSize, float padding, float radius) {
    float2 centered = p - padding - halfSize;
    float2 corner = abs(centered) - (halfSize - radius);
    return length(max(corner, 0.0)) - radius + min(max(corner.x, corner.y), 0.0);
}

half4 sampleSafe(float2 sampleCoord, float2 baseCoord, float2 halfSize, float padding, float radius) {
    // 如果采样坐标越出了胶囊边界 (sd > -1.0)，自动使用安全的基准坐标，杜绝采到胶囊外的图标或杂色
    if (getCapsuleSd(sampleCoord, halfSize, padding, radius) > -1.0) {
        return content.eval(baseCoord);
    }
    return content.eval(sampleCoord);
}

half4 main(float2 coord) {
    if (getCapsuleSd(coord, halfSize, padding, radius) > 0.0) return content.eval(coord);

    float2 step = float2(blurStep);

    half4 c00 = sampleSafe(coord + float2(-2.0 * step.x, -2.0 * step.y), coord, halfSize, padding, radius) * 0.00390625;
    half4 c01 = sampleSafe(coord + float2(-1.0 * step.x, -2.0 * step.y), coord, halfSize, padding, radius) * 0.015625;
    half4 c02 = sampleSafe(coord + float2( 0.0 * step.x, -2.0 * step.y), coord, halfSize, padding, radius) * 0.0234375;
    half4 c03 = sampleSafe(coord + float2( 1.0 * step.x, -2.0 * step.y), coord, halfSize, padding, radius) * 0.015625;
    half4 c04 = sampleSafe(coord + float2( 2.0 * step.x, -2.0 * step.y), coord, halfSize, padding, radius) * 0.00390625;

    half4 c10 = sampleSafe(coord + float2(-2.0 * step.x, -1.0 * step.y), coord, halfSize, padding, radius) * 0.015625;
    half4 c11 = sampleSafe(coord + float2(-1.0 * step.x, -1.0 * step.y), coord, halfSize, padding, radius) * 0.0625;
    half4 c12 = sampleSafe(coord + float2( 0.0 * step.x, -1.0 * step.y), coord, halfSize, padding, radius) * 0.09375;
    half4 c13 = sampleSafe(coord + float2( 1.0 * step.x, -1.0 * step.y), coord, halfSize, padding, radius) * 0.0625;
    half4 c14 = sampleSafe(coord + float2( 2.0 * step.x, -1.0 * step.y), coord, halfSize, padding, radius) * 0.015625;

    half4 c20 = sampleSafe(coord + float2(-2.0 * step.x,  0.0 * step.y), coord, halfSize, padding, radius) * 0.0234375;
    half4 c21 = sampleSafe(coord + float2(-1.0 * step.x,  0.0 * step.y), coord, halfSize, padding, radius) * 0.09375;
    half4 c22 = sampleSafe(coord + float2( 0.0 * step.x,  0.0 * step.y), coord, halfSize, padding, radius) * 0.140625;
    half4 c23 = sampleSafe(coord + float2( 1.0 * step.x,  0.0 * step.y), coord, halfSize, padding, radius) * 0.09375;
    half4 c24 = sampleSafe(coord + float2( 2.0 * step.x,  0.0 * step.y), coord, halfSize, padding, radius) * 0.0234375;

    half4 c30 = sampleSafe(coord + float2(-2.0 * step.x,  1.0 * step.y), coord, halfSize, padding, radius) * 0.015625;
    half4 c31 = sampleSafe(coord + float2(-1.0 * step.x,  1.0 * step.y), coord, halfSize, padding, radius) * 0.0625;
    half4 c32 = sampleSafe(coord + float2( 0.0 * step.x,  1.0 * step.y), coord, halfSize, padding, radius) * 0.09375;
    half4 c33 = sampleSafe(coord + float2( 1.0 * step.x,  1.0 * step.y), coord, halfSize, padding, radius) * 0.0625;
    half4 c34 = sampleSafe(coord + float2( 2.0 * step.x,  1.0 * step.y), coord, halfSize, padding, radius) * 0.015625;

    half4 c40 = sampleSafe(coord + float2(-2.0 * step.x,  2.0 * step.y), coord, halfSize, padding, radius) * 0.00390625;
    half4 c41 = sampleSafe(coord + float2(-1.0 * step.x,  2.0 * step.y), coord, halfSize, padding, radius) * 0.015625;
    half4 c42 = sampleSafe(coord + float2( 0.0 * step.x,  2.0 * step.y), coord, halfSize, padding, radius) * 0.0234375;
    half4 c43 = sampleSafe(coord + float2( 1.0 * step.x,  2.0 * step.y), coord, halfSize, padding, radius) * 0.015625;
    half4 c44 = sampleSafe(coord + float2( 2.0 * step.x,  2.0 * step.y), coord, halfSize, padding, radius) * 0.00390625;

    return c00 + c01 + c02 + c03 + c04 +
           c10 + c11 + c12 + c13 + c14 +
           c20 + c21 + c22 + c23 + c24 +
           c30 + c31 + c32 + c33 + c34 +
           c40 + c41 + c42 + c43 + c44;
}
"""

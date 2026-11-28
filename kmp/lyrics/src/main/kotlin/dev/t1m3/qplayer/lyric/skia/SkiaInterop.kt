package dev.t1m3.qplayer.lyric.skia

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Typeface

/**
 * Java entry points for the Skiko calls the renderers need that Java cannot name.
 *
 * Skiko's `Matrix33` and `ColorMatrix` are Kotlin value classes, so every function
 * taking one (including the nullable local-matrix parameter on every shader factory)
 * is compiled under a mangled JVM name. Here matrices are plain row-major
 * `float[9]` arrays, the layout `Matrix33.mat` uses.
 */
object SkiaInterop {

    /** Row-major identity, for callers that need a concrete matrix. */
    @JvmField
    val IDENTITY: FloatArray = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    // Builders reject a null child. A shared empty shader stands in when a builder
    // must drop its reference to a large image child.
    private val emptyChild: Shader by lazy { Shader.makeEmpty() }

    @JvmStatic
    fun scale(s: Float): FloatArray = floatArrayOf(s, 0f, 0f, 0f, s, 0f, 0f, 0f, 1f)

    @JvmStatic
    fun translate(dx: Float, dy: Float): FloatArray = floatArrayOf(1f, 0f, dx, 0f, 1f, dy, 0f, 0f, 1f)

    /** `a × b`: `b` applies first, as Skia's `makeConcat`. */
    @JvmStatic
    fun concat(a: FloatArray, b: FloatArray): FloatArray = m33(a).makeConcat(m33(b)).mat

    /** The canvas's current local-to-device transform as a 3x3 matrix. */
    @JvmStatic
    fun localToDevice(canvas: Canvas): FloatArray = canvas.localToDeviceAsMatrix33.mat

    @JvmStatic
    fun concat(canvas: Canvas, matrix: FloatArray) {
        canvas.concat(m33(matrix))
    }

    @JvmStatic
    fun setMatrix(canvas: Canvas, matrix: FloatArray) {
        canvas.setMatrix(m33(matrix))
    }

    /** Linear gradient with clamped ends and unpremultiplied sRGB interpolation,
     *  Skia's defaults for the classic `int[]` colour gradients. */
    @JvmStatic
    fun linearGradient(x0: Float, y0: Float, x1: Float, y1: Float,
                       colors: IntArray, positions: FloatArray?): Shader =
        Shader.makeLinearGradient(x0, y0, x1, y1, gradient(colors, positions))

    /** Radial counterpart of [linearGradient]. */
    @JvmStatic
    fun radialGradient(x: Float, y: Float, r: Float,
                       colors: IntArray, positions: FloatArray?): Shader =
        Shader.makeRadialGradient(x, y, r, gradient(colors, positions))

    private fun gradient(colors: IntArray, positions: FloatArray?): Gradient =
        Gradient(Gradient.Colors(Array(colors.size) { Color4f(colors[it]) }, positions,
            FilterTileMode.CLAMP, null), Gradient.Interpolation())

    @JvmStatic
    fun imageShader(image: Image, tileX: FilterTileMode, tileY: FilterTileMode,
                    sampling: SamplingMode, localMatrix: FloatArray?): Shader =
        image.makeShader(tileX, tileY, sampling, localMatrix?.let { m33(it) })

    @JvmStatic
    fun makeShader(builder: RuntimeShaderBuilder): Shader = builder.makeShader()

    /** Release the builder's reference to the named child's previous shader. */
    @JvmStatic
    fun clearChild(builder: RuntimeShaderBuilder, name: String) {
        builder.child(name, emptyChild)
    }

    /** 4x5 row-major RGBA colour matrix filter. */
    @JvmStatic
    fun colorMatrixFilter(m: FloatArray): ColorFilter = ColorFilter.makeMatrix(ColorMatrix(
        m[0], m[1], m[2], m[3], m[4], m[5], m[6], m[7], m[8], m[9],
        m[10], m[11], m[12], m[13], m[14], m[15], m[16], m[17], m[18], m[19]))

    @JvmStatic
    fun matrixTransformFilter(matrix: FloatArray, sampling: SamplingMode, input: ImageFilter?): ImageFilter =
        ImageFilter.makeMatrixTransform(m33(matrix), sampling, input)

    // ---- fonts -------------------------------------------------------------
    // FontStyle, FontWeight and FontMetrics are value classes too: weights here are
    // plain OS/2 values (100..900) and styles are upright normal-width.

    @JvmStatic
    fun matchFamilyStyle(mgr: FontMgr, family: String?, weight: Int): Typeface? =
        mgr.matchFamilyStyle(family, style(weight))

    @JvmStatic
    fun matchFamilyStyleCharacter(mgr: FontMgr, family: String?, weight: Int,
                                  bcp47: Array<String>?, character: Int): Typeface? =
        mgr.matchFamilyStyleCharacter(family, style(weight), bcp47, character)

    /** A face covering [character] in the same style (weight, width, slant) as [like]. */
    @JvmStatic
    fun matchCharacterLike(mgr: FontMgr, like: Typeface, character: Int): Typeface? =
        mgr.matchFamilyStyleCharacter(null, like.fontStyle, null, character)

    @JvmStatic
    fun weightOf(typeface: Typeface): Int = typeface.fontStyle.weight.value

    /** `(ascent + descent) / 2`: offset from a text line's centre to its baseline, negated. */
    @JvmStatic
    fun verticalCenter(font: Font): Float {
        val metrics = font.metrics
        return (metrics.ascent + metrics.descent) / 2f
    }

    @JvmStatic
    fun ascent(font: Font): Float = font.metrics.ascent

    @JvmStatic
    fun descent(font: Font): Float = font.metrics.descent

    private fun style(weight: Int): FontStyle = FontStyle.NORMAL.withWeight(weight)

    // The array-backed constructors are internal to Skiko; only the per-element ones are public.
    private fun m33(m: FloatArray): Matrix33 = Matrix33(m[0], m[1], m[2], m[3], m[4], m[5], m[6], m[7], m[8])
}

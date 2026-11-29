package dev.t1m3.qplayer.app.lyrics

import dev.t1m3.qplayer.lyric.AMLLMeshGradient
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max

internal const val FLUID_TEXTURE_SIZE = 32
internal const val FLUID_NEUTRAL = -0xf5f5f2 // #ff0a0a0e

/** Small sRGB cover textures and AMLL mesh geometry, prepared on a CPU worker. */
internal class FluidCover private constructor(
    val raw: ByteArray,
    val adjusted: ByteArray,
    val angles: FloatArray,
    val mesh: AMLLMeshGradient.Data,
) {
    companion object {
        fun decode(encoded: ByteArray, trackKey: String): FluidCover? {
            val pixels = decodeFluidThumbnail(encoded) ?: return null
            val raw = FloatArray(pixels.size * 3)
            val adjusted = FloatArray(raw.size)
            for (i in pixels.indices) {
                val p = pixels[i]
                val offset = i * 3
                val r = (p ushr 16 and 255).toFloat()
                val g = (p ushr 8 and 255).toFloat()
                val b = (p and 255).toFloat()
                raw[offset] = r
                raw[offset + 1] = g
                raw[offset + 2] = b
                adjust(adjusted, offset, r, g, b)
            }
            val scratch = FloatArray(raw.size)
            val rawTexture = texture(raw, scratch)
            val adjustedTexture = texture(adjusted, scratch)
            var seed = 0x9E3779B97F4A7C15uL.toLong()
            for (c in trackKey) {
                seed = (seed xor c.code.toLong()) * 0x100000001B3L
                seed = seed xor (seed ushr 32)
            }
            val random = Random(seed)
            val mesh = AMLLMeshGradient.create()
            return FluidCover(
                rawTexture, adjustedTexture, FloatArray(4) { random.nextFloat() * (2 * PI).toFloat() },
                mesh,
            )
        }

        // Fixed AMLL contrast/saturation/brightness followed by QPlayer's chroma and luma caps.
        private fun adjust(dst: FloatArray, offset: Int, red: Float, green: Float, blue: Float) {
            var r = (red - 128f) * 0.4f + 128f
            var g = (green - 128f) * 0.4f + 128f
            var b = (blue - 128f) * 0.4f + 128f
            val gray = r * 0.3f + g * 0.59f + b * 0.11f
            r = ((gray * -2f + r * 3f - 128f) * 1.7f + 128f) * 0.75f
            g = ((gray * -2f + g * 3f - 128f) * 1.7f + 128f) * 0.75f
            b = ((gray * -2f + b * 3f - 128f) * 1.7f + 128f) * 0.75f
            val luma = r * 0.3f + g * 0.59f + b * 0.11f
            val cr = r - luma
            val cg = g - luma
            val cb = b - luma
            val chroma = max(abs(cr), max(abs(cg), abs(cb)))
            val chromaScale = if (chroma > 72f) 72f / chroma else 1f
            val lumaScale = if (luma > 108f) 108f / luma else 1f
            dst[offset] = (luma + cr * chromaScale) * lumaScale
            dst[offset + 1] = (luma + cg * chromaScale) * lumaScale
            dst[offset + 2] = (luma + cb * chromaScale) * lumaScale
        }

        private fun texture(rgb: FloatArray, scratch: FloatArray): ByteArray {
            // Four separable radius-2 box passes approximate Pixi's blur chain at 32 px.
            repeat(4) {
                blurAxis(rgb, scratch, true)
                blurAxis(scratch, rgb, false)
            }
            return ByteArray(FLUID_TEXTURE_SIZE * FLUID_TEXTURE_SIZE * 4).apply {
                var offset = 0
                for (i in rgb.indices step 3) {
                    this[offset++] = (rgb[i].coerceIn(0f, 255f) + 0.5f).toInt().toByte()
                    this[offset++] = (rgb[i + 1].coerceIn(0f, 255f) + 0.5f).toInt().toByte()
                    this[offset++] = (rgb[i + 2].coerceIn(0f, 255f) + 0.5f).toInt().toByte()
                    this[offset++] = 0xff.toByte()
                }
            }
        }

        private fun blurAxis(src: FloatArray, dst: FloatArray, horizontal: Boolean) {
            val size = FLUID_TEXTURE_SIZE
            val stride = if (horizontal) 3 else size * 3
            val step = if (horizontal) size * 3 else 3
            for (line in 0 until size) {
                val start = line * step
                for (i in 0 until size) {
                    var r = 0f
                    var g = 0f
                    var b = 0f
                    for (k in -2..2) {
                        val j = start + (i + k).coerceIn(0, size - 1) * stride
                        r += src[j]
                        g += src[j + 1]
                        b += src[j + 2]
                    }
                    val o = start + i * stride
                    dst[o] = r / 5f
                    dst[o + 1] = g / 5f
                    dst[o + 2] = b / 5f
                }
            }
        }
    }
}

internal expect fun decodeFluidThumbnail(encoded: ByteArray): IntArray?

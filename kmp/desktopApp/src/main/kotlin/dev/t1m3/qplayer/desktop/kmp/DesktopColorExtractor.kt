package dev.t1m3.qplayer.desktop.kmp

import dev.t1m3.qplayer.bridge.ColorExtractor
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.SamplingMode
import kotlin.math.max
import kotlin.math.min

/**
 * [ColorExtractor] on Compose's own Skia binding (no AWT): the Monet seed colour of a
 * cover. Pixels of a 32×32 downscale are histogrammed into hue bins weighted by
 * saturation × value and the heaviest bin is averaged; near-grey, very dark and
 * blown-out pixels are skipped so the seed is a real accent, not the background.
 * Falls back to the overall average when the art has no vibrant colour. Called off
 * the owner thread by the controller.
 */
object DesktopColorExtractor : ColorExtractor {
    private const val SAMPLE = 32
    private const val HUE_BINS = 24

    override fun dominantHex(imageBytes: ByteArray?): String? {
        if (imageBytes == null || imageBytes.isEmpty()) return null
        return try {
            Image.makeFromEncoded(imageBytes).use { source ->
                Bitmap().use { small ->
                    val info = ImageInfo(SAMPLE, SAMPLE, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB)
                    if (!small.allocPixels(info)) return null
                    val scaled = small.peekPixels()?.use { pixels ->
                        source.scalePixels(pixels, SamplingMode.DEFAULT, false)
                    } ?: false
                    if (!scaled) return null
                    val bytes = small.readPixels(info, SAMPLE * 4, 0, 0) ?: return null
                    dominant(bytes, SAMPLE * 4)
                }
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun dominant(pixels: ByteArray, rowBytes: Int): String? {
        val binWeight = DoubleArray(HUE_BINS)
        val binR = DoubleArray(HUE_BINS)
        val binG = DoubleArray(HUE_BINS)
        val binB = DoubleArray(HUE_BINS)
        var avgR = 0.0
        var avgG = 0.0
        var avgB = 0.0
        var avgN = 0

        for (y in 0 until SAMPLE) {
            for (x in 0 until SAMPLE) {
                val offset = y * rowBytes + x * 4
                val alpha = pixels[offset + 3].toInt() and 0xFF
                val r = if (alpha == 0) 0 else pixels[offset].toInt() and 0xFF
                val g = if (alpha == 0) 0 else pixels[offset + 1].toInt() and 0xFF
                val b = if (alpha == 0) 0 else pixels[offset + 2].toInt() and 0xFF
                avgR += r
                avgG += g
                avgB += b
                avgN++
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val sat = if (maxC == 0) 0f else (maxC - minC) / maxC.toFloat()
                val value = maxC / 255f
                if (sat < 0.2f || value < 0.15f || value > 0.95f) continue
                val weight = (sat * value).toDouble()
                val red = (maxC - r) / (maxC - minC).toFloat()
                val green = (maxC - g) / (maxC - minC).toFloat()
                val blue = (maxC - b) / (maxC - minC).toFloat()
                var hue = when (maxC) {
                    r -> blue - green
                    g -> 2 + red - blue
                    else -> 4 + green - red
                } / 6
                if (hue < 0) hue += 1
                val bin = (hue * HUE_BINS).toInt() % HUE_BINS
                binWeight[bin] += weight
                binR[bin] += r * weight
                binG[bin] += g * weight
                binB[bin] += b * weight
            }
        }

        var best = 0
        for (i in 1 until HUE_BINS) {
            if (binWeight[i] > binWeight[best]) best = i
        }
        if (binWeight[best] > 0) {
            val w = binWeight[best]
            return hex((binR[best] / w).toInt(), (binG[best] / w).toInt(), (binB[best] / w).toInt())
        }
        if (avgN == 0) return null
        return hex((avgR / avgN).toInt(), (avgG / avgN).toInt(), (avgB / avgN).toInt())
    }

    private fun hex(r: Int, g: Int, b: Int): String =
        String.format("#%02x%02x%02x", r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
}

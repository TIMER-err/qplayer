package dev.t1m3.qplayer.android.kmp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.t1m3.qplayer.library.CoverScaler
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * [CoverScaler] on Android's bitmap stack. The decoder subsamples by powers of two
 * down to the largest requested size, then repeated halving keeps every bilinear
 * pass within 2x, which is what keeps the shrink from aliasing.
 */
object BitmapCoverScaler : CoverScaler {

    override fun downscale(encoded: ByteArray, vararg maxEdges: Int): Array<ByteArray?>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(encoded, 0, encoded.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        val longest = max(width, height)
        val targets = maxEdges.map { edge ->
            val factor = min(1f, edge.toFloat() / longest)
            max(1, Math.round(width * factor)) to max(1, Math.round(height * factor))
        }
        val largest = targets.maxOf { max(it.first, it.second) }
        var sample = 1
        while (longest / (sample * 2) >= largest) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            encoded, 0, encoded.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        try {
            return Array(targets.size) { i ->
                val (targetWidth, targetHeight) = targets[i]
                val scaled = shrink(decoded, targetWidth, targetHeight)
                try {
                    ByteArrayOutputStream().use { out ->
                        if (!scaled.compress(Bitmap.CompressFormat.JPEG, 100, out)) null else out.toByteArray()
                    }
                } finally {
                    if (scaled !== decoded) scaled.recycle()
                }
            }
        } finally {
            decoded.recycle()
        }
    }

    private fun shrink(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        var current = source
        while (current.width / 2 >= targetWidth && current.height / 2 >= targetHeight) {
            val half = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
            if (current !== source) current.recycle()
            current = half
        }
        if (current.width == targetWidth && current.height == targetHeight) return current
        val result = Bitmap.createScaledBitmap(current, targetWidth, targetHeight, true)
        if (current !== source && current !== result) current.recycle()
        return result
    }
}

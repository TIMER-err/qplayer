package dev.t1m3.qplayer.app.player.lyrics

import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.min

internal enum class FilmSeries { Center, Heavy, Secure }

internal data class PunchStyle(
    val index: Int,
    val damage: Float,
    val direction: Float,
    val grain: Float,
)

internal data class ScanStyle(
    val index: Int,
    val width: Float,
    val bias: Float,
)

internal data class FilmStyle(
    val trace: FloatArray,
    val seed: Int,
    val stroke: Float = 0f,
    val punch: PunchStyle? = null,
    val scan: ScanStyle? = null,
    val featherExtra: Float = 0f,
    val hollowMix: Float = 0f,
    val chalkRgb: Int = 0x97A9C1,
    val bristleGap: Float = 0f,
    val crumble: Float = 0f,
    val crosshatch: Float = 0f,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FilmStyle) return false
        return seed == other.seed &&
            stroke == other.stroke &&
            punch == other.punch &&
            scan == other.scan &&
            featherExtra == other.featherExtra &&
            hollowMix == other.hollowMix &&
            chalkRgb == other.chalkRgb &&
            bristleGap == other.bristleGap &&
            crumble == other.crumble &&
            crosshatch == other.crosshatch &&
            trace.contentEquals(other.trace)
    }

    override fun hashCode(): Int {
        var result = trace.contentHashCode()
        result = 31 * result + seed
        result = 31 * result + stroke.hashCode()
        result = 31 * result + (punch?.hashCode() ?: 0)
        result = 31 * result + (scan?.hashCode() ?: 0)
        result = 31 * result + featherExtra.hashCode()
        result = 31 * result + hollowMix.hashCode()
        result = 31 * result + chalkRgb
        result = 31 * result + bristleGap.hashCode()
        result = 31 * result + crumble.hashCode()
        result = 31 * result + crosshatch.hashCode()
        return result
    }
}

internal data class ScatterSample(val x: Float, val y: Float, val scale: Float)

internal object ClaudeFilmData {
    private const val MAGIC = 0x43464431
    private const val RESOURCE_PATH = "claude/film-data.bin.gz"

    val centerTrace: Array<FloatArray>
    val heavyTrace: Array<FloatArray>
    val secureTrace: Array<FloatArray>
    val punchFields: Array<ByteArray>
    val scanFields: Array<ByteArray>
    val diffFields: Array<ByteArray>
    val bloomFields: Array<ByteArray>

    // Nine two-frame holds in the 288 x 162 contact sheet (from render/film-type.js).
    val scatterPoses: Array<Array<ScatterSample?>> = arrayOf(
        arrayOf(ScatterSample(83f, 48f, 1f), ScatterSample(54f, 94f, 1f), ScatterSample(137f, 53f, 0.45f), ScatterSample(139f, 114f, 0.12f), null, null, null, null, null, null),
        arrayOf(ScatterSample(83f, 48f, 1f), ScatterSample(54f, 94f, 1f), ScatterSample(137f, 53f, 0.8f), ScatterSample(139f, 114f, 0.85f), ScatterSample(200f, 72f, 0.5f), ScatterSample(177f, 98f, 0.12f), null, null, null, null),
        arrayOf(ScatterSample(83f, 48f, 1f), ScatterSample(55f, 94f, 1f), ScatterSample(137f, 53f, 0.95f), ScatterSample(139f, 114f, 1f), ScatterSample(200f, 72f, 0.85f), ScatterSample(177f, 98f, 1f), ScatterSample(198f, 31f, 0.62f), ScatterSample(204f, 118f, 0.12f), null, null),
        arrayOf(ScatterSample(91f, 56f, 1f), ScatterSample(64f, 93f, 1f), ScatterSample(139f, 54f, 1f), ScatterSample(140f, 112f, 1f), ScatterSample(196f, 72f, 1f), ScatterSample(177f, 97f, 1f), ScatterSample(198f, 31f, 0.92f), ScatterSample(204f, 118f, 0.9f), ScatterSample(258f, 95f, 0.55f), ScatterSample(253f, 124f, 0.28f)),
        arrayOf(ScatterSample(107f, 73f, 1f), ScatterSample(88f, 87f, 1f), ScatterSample(131f, 70f, 1f), ScatterSample(138f, 101f, 1f), ScatterSample(150f, 80f, 1f), ScatterSample(172f, 95f, 1f), ScatterSample(196f, 32f, 1f), ScatterSample(204f, 118f, 1f), ScatterSample(255f, 93f, 1f), ScatterSample(251f, 123f, 1f)),
        arrayOf(ScatterSample(113f, 80f, 1f), ScatterSample(118f, 81f, 1f), ScatterSample(128f, 80f, 1f), ScatterSample(135f, 84f, 1f), ScatterSample(141f, 82f, 1f), ScatterSample(151f, 82f, 1f), ScatterSample(163f, 71f, 1f), ScatterSample(199f, 112f, 1f), ScatterSample(240f, 92f, 1f), ScatterSample(245f, 119f, 1f)),
        arrayOf(ScatterSample(113f, 81f, 1f), ScatterSample(119f, 81f, 1f), ScatterSample(126f, 81f, 1f), ScatterSample(134f, 81f, 1f), ScatterSample(141f, 81f, 1f), ScatterSample(147f, 81f, 1f), ScatterSample(155f, 80f, 1f), ScatterSample(167f, 84f, 1f), ScatterSample(201f, 86f, 1f), ScatterSample(221f, 106f, 1f)),
        arrayOf(ScatterSample(113f, 81f, 1f), ScatterSample(119f, 81f, 1f), ScatterSample(126f, 81f, 1f), ScatterSample(134f, 81f, 1f), ScatterSample(141f, 81f, 1f), ScatterSample(147f, 81f, 1f), ScatterSample(155f, 80f, 1f), ScatterSample(162f, 80f, 1f), ScatterSample(173f, 82f, 1f), ScatterSample(188f, 88f, 1f)),
        arrayOf(ScatterSample(113f, 81f, 1f), ScatterSample(119f, 81f, 1f), ScatterSample(126f, 81f, 1f), ScatterSample(134f, 81f, 1f), ScatterSample(141f, 81f, 1f), ScatterSample(147f, 81f, 1f), ScatterSample(155f, 80f, 1f), ScatterSample(162f, 80f, 1f), ScatterSample(169f, 81f, 1f), ScatterSample(176f, 80f, 1f)),
    )

    private val bloomCache = HashMap<Long, Image>()

    init {
        val stream = ClaudeFilmData::class.java.classLoader.getResourceAsStream(RESOURCE_PATH)
            ?: error("Missing Claude film data resource: $RESOURCE_PATH")
        DataInputStream(BufferedInputStream(GZIPInputStream(stream))).use { input ->
            val magic = input.readInt()
            check(magic == MAGIC) { "Invalid Claude film data magic: 0x${magic.toString(16)}" }
            centerTrace = readFloatTable(input)
            heavyTrace = readFloatTable(input)
            secureTrace = readFloatTable(input)
            punchFields = readBytePlanes(input)
            scanFields = readBytePlanes(input)
            diffFields = readBytePlanes(input)
            bloomFields = readBytePlanes(input)
        }
    }

    private fun readFloatTable(input: DataInputStream): Array<FloatArray> {
        val count = input.readInt()
        return Array(count) { FloatArray(11) { input.readFloat() } }
    }

    private fun readBytePlanes(input: DataInputStream): Array<ByteArray> {
        val count = input.readInt()
        return Array(count) {
            val len = input.readInt()
            ByteArray(len).also { input.readFully(it) }
        }
    }

    fun filmStyle(frame: Int, series: FilmSeries = FilmSeries.Center, index: Int = frame): FilmStyle {
        val track = when (series) {
            FilmSeries.Center -> centerTrace
            FilmSeries.Heavy -> heavyTrace
            FilmSeries.Secure -> secureTrace
        }
        val wrapped = ((index % track.size) + track.size) % track.size
        return FilmStyle(track[wrapped], Math.floorDiv(frame, 2))
    }

    fun bloomImage(index: Int, rgb: Int): Image {
        val clamped = index.coerceIn(0, bloomFields.lastIndex)
        val key = (clamped.toLong() shl 32) or (rgb.toLong() and 0xFFFFFFL)
        synchronized(bloomCache) {
            bloomCache[key]?.let { return it }
            val alpha = bloomFields[clamped]
            val r = ((rgb ushr 16) and 0xFF).toByte()
            val g = ((rgb ushr 8) and 0xFF).toByte()
            val b = (rgb and 0xFF).toByte()
            val rgba = ByteArray(alpha.size * 4)
            var j = 0
            for (i in alpha.indices) {
                rgba[j++] = r
                rgba[j++] = g
                rgba[j++] = b
                rgba[j++] = alpha[i]
            }
            val info = ImageInfo(96, 24, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL)
            return Image.makeRaster(info, rgba, 96 * 4).also { bloomCache[key] = it }
        }
    }

    fun inkNoise(x: Int, y: Int, seed: Int): Float {
        var z = ((x + 71) * 0x1f1f1f1f) xor ((y + 53) * 0x45d9f3b) xor ((seed + 1) * 0x27d4eb2d)
        z = (z xor (z ushr 16)) * 0x45d9f3b
        val unsigned = (z xor (z ushr 16)).toLong() and 0xFFFFFFFFL
        return (unsigned / 4294967296.0).toFloat()
    }

    fun sampleField(data: ByteArray, w: Int, h: Int, u: Float, v: Float): Float {
        val x = u.coerceIn(0f, 1f) * (w - 1)
        val y = v.coerceIn(0f, 1f) * (h - 1)
        val i = x.toInt()
        val j = y.toInt()
        val fx = x - i
        val fy = y - j
        val a = j * w + i
        val b = j * w + min(i + 1, w - 1)
        val c = min(j + 1, h - 1) * w + i
        val d = c + b - a
        val va = (data[a].toInt() and 0xFF).toFloat()
        val vb = (data[b].toInt() and 0xFF).toFloat()
        val vc = (data[c].toInt() and 0xFF).toFloat()
        val vd = (data[d].toInt() and 0xFF).toFloat()
        val top = va + (vb - va) * fx
        val bot = vc + (vd - vc) * fx
        return (top + (bot - top) * fy) / 255f
    }

    fun signedInkDistance(alpha: ByteArray, w: Int, h: Int): FloatArray {
        fun transform(inside: Boolean): FloatArray {
            val d = FloatArray(alpha.size) { idx ->
                if (((alpha[idx].toInt() and 0xFF) > 127) == inside) 0f else 1000f
            }
            for (y in 1 until h) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val i = row + x
                    var v = d[i]
                    val left = d[i - 1] + 1f
                    if (left < v) v = left
                    val up = d[i - w] + 1f
                    if (up < v) v = up
                    val upLeft = d[i - w - 1] + 1.414f
                    if (upLeft < v) v = upLeft
                    val upRight = d[i - w + 1] + 1.414f
                    if (upRight < v) v = upRight
                    d[i] = v
                }
            }
            for (y in h - 2 downTo 0) {
                val row = y * w
                for (x in w - 2 downTo 1) {
                    val i = row + x
                    var v = d[i]
                    val right = d[i + 1] + 1f
                    if (right < v) v = right
                    val down = d[i + w] + 1f
                    if (down < v) v = down
                    val downRight = d[i + w + 1] + 1.414f
                    if (downRight < v) v = downRight
                    val downLeft = d[i + w - 1] + 1.414f
                    if (downLeft < v) v = downLeft
                    d[i] = v
                }
            }
            return d
        }
        val ink = transform(true)
        val paper = transform(false)
        return FloatArray(alpha.size) { i -> paper[i] - ink[i] }
    }
}

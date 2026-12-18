package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shader
import dev.t1m3.qplayer.app.lyrics.closeFluidRuntime
import dev.t1m3.qplayer.app.lyrics.closeFluidShader
import top.yukonga.miuix.kmp.shader.RuntimeShader
import top.yukonga.miuix.kmp.shader.asComposeShader

/** Draws complete shaped glyph ink, continuous lift, halo and sweep in one pass. */
internal class LyricRowShader : AutoCloseable {
    private val shader = RuntimeShader(source)
    private val paint = Paint()
    private val segments = FloatArray(128 * 4)
    private val ribbons = FloatArray(16 * 4)
    private val ribbonShapes = FloatArray(16 * 4)
    private val trails = FloatArray(32 * 4)
    private var boundInk: Shader? = null
    private var boundGlow: Shader? = null

    fun draw(
        canvas: Canvas,
        row: LyricInk.GlyphRow,
        ink: Shader,
        glow: Shader?,
        pad: Float,
        width: Float,
        height: Float,
        scale: Float,
        glowScale: Float,
        edge: Float,
        feather: Float,
        dark: Float,
        alpha: Float,
    ) {
        var count = 0
        for (i in row.visualOrder) {
            if (count == 128) break
            val p = row.pieces[i]
            val start = if (p.bounds.left <= 0f) -pad else p.bounds.left
            val end = if (p.bounds.right >= row.width) width - pad else p.bounds.right
            val slot = count++ * 4
            segments[slot] = start
            segments[slot + 1] = end
            segments[slot + 2] = row.lifts[i]
        }
        var ribbonCount = 0
        if (glow != null) {
            for (i in row.heldWords.indices) {
                if (ribbonCount == 16) break
                val envelope = row.wordEnvelopes[i]
                if (envelope <= .001f) continue
                val word = row.heldWords[i]
                val slot = ribbonCount++ * 4
                ribbons[slot] = word.left
                ribbons[slot + 1] = word.right
                ribbons[slot + 2] = row.wordEdges[i].coerceIn(word.left, word.right)
                ribbons[slot + 3] = ((word.right - word.left) * .5f).coerceIn(.55f * row.em, 2.2f * row.em)
                ribbonShapes[slot] = -.055f * row.em * envelope
                ribbonShapes[slot + 1] = .55f * envelope
                ribbonShapes[slot + 2] = .06f * row.em
                ribbonShapes[slot + 3] = .36f * row.em
            }
        }
        var trailCount = 0
        if (glow != null) {
            for (i in row.pieces.indices) {
                if (trailCount == 32) break
                val strength = row.trails[i]
                if (strength <= .003f) continue
                val p = row.pieces[i]
                val slot = trailCount++ * 4
                trails[slot] = if (p.bounds.left <= 0f) -pad else p.bounds.left
                trails[slot + 1] = if (p.bounds.right >= row.width) width - pad else p.bounds.right
                trails[slot + 2] = TrailGlow * strength
                trails[slot + 3] = .36f * row.em
            }
        }
        if (ink !== boundInk) {
            shader.setInputShader("content", ink)
            boundInk = ink
        }
        val halo = glow ?: ink
        if (halo !== boundGlow) {
            shader.setInputShader("glow", halo)
            boundGlow = halo
        }
        shader.setFloatUniform("segments", segments)
        shader.setIntUniform("segmentCount", count)
        shader.setFloatUniform("riseBlend", .09f * row.em)
        if (ribbonCount > 0) {
            shader.setFloatUniform("ribbons", ribbons)
            shader.setFloatUniform("ribbonShapes", ribbonShapes)
        }
        shader.setIntUniform("ribbonCount", ribbonCount)
        if (trailCount > 0) shader.setFloatUniform("trails", trails)
        shader.setIntUniform("trailCount", trailCount)
        shader.setFloatUniform("sourceOrigin", -pad, -pad)
        shader.setFloatUniform("sourceScale", scale)
        shader.setFloatUniform("glowScale", glowScale)
        shader.setFloatUniform("sweepX", edge)
        shader.setFloatUniform("sweepFeather", feather)
        shader.setFloatUniform("sweepDirection", row.direction)
        shader.setFloatUniform("maskDark", dark)
        val snapshot = shader.asComposeShader()
        try {
            paint.alpha = alpha
            paint.shader = snapshot
            canvas.drawRect(-pad, -pad, width - pad, height - pad, paint)
        } finally {
            paint.shader = null
            closeFluidShader(snapshot)
        }
    }

    /**
     * Forget the bound inputs. Call before the textures they point to are closed:
     * [draw] compares by identity, so a closed texture that is still bound is
     * otherwise kept and the row draws nothing animated (fill, lift, glow, shadow).
     */
    fun unbindInputs() {
        boundInk = null
        boundGlow = null
    }

    override fun close() = closeFluidRuntime(shader)

    companion object {
        private val source by lazy {
            checkNotNull(LyricRowShader::class.java.getResourceAsStream("/shaders/lyric/lyric_row.sksl"))
                .bufferedReader().use { it.readText() }
        }
    }
}

internal expect fun lyricTexture(image: ImageBitmap): Shader
internal const val GlowSamples = .5f
/** Peak afterglow alpha of the word that was just sung. */
internal const val TrailGlow = .5f
/** How long a sung word keeps glowing after it ends. */
internal const val TrailFadeMs = 1400f

/**
 * Afterglow of one sung word: rises while it is sung, then fades out over [TrailFadeMs],
 * so of the recently sung words the newest is always the brightest.
 */
internal fun trailEnvelope(timeMs: Long, startMs: Long, endMs: Long): Float {
    if (timeMs <= startMs) return 0f
    val duration = (endMs - startMs).coerceAtLeast(1L)
    val attack = minOf(220L, duration).toFloat()
    val rise = ((timeMs - startMs) / attack).coerceIn(0f, 1f)
    val up = 1f - (1f - rise) * (1f - rise)
    if (timeMs <= endMs) return up
    val t = ((timeMs - endMs) / TrailFadeMs).coerceIn(0f, 1f)
    // Ease-out: drops quickly at first so the newest word stands clearly above the rest.
    return up * (1f - t) * (1f - t)
}
internal expect fun writeLyricHaloPixels(image: ImageBitmap, argb: IntArray)

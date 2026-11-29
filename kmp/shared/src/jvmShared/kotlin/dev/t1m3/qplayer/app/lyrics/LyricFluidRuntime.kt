package dev.t1m3.qplayer.app.lyrics

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import dev.t1m3.qplayer.lyric.AMLLMeshGradient
import top.yukonga.miuix.kmp.shader.RuntimeShader
import top.yukonga.miuix.kmp.shader.asComposeShader
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun LyricFluidRuntime(
    state: LyricFluidState,
    style: Int,
    staticMode: Boolean,
    saturation: Float,
    modifier: Modifier,
    active: Boolean,
) {
    val painter = remember(style) { FluidRuntimePainter(style) }
    DisposableEffect(painter) { onDispose { painter.close() } }
    LaunchedEffect(painter) {
        // Compile the active style while the page is still closed. The builder is
        // mutable and belongs to this painter; publish it only on the UI thread.
        withContext(Dispatchers.Default) { LyricFluidShaders.source(style, false) }
        painter.prepare()
    }
    if (!active) return
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val layer = if (staticMode) null else rememberGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen
    }
    Box(modifier.graphicsLayer().drawWithCache {
        val filter = if (saturation == 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply {
            setToSaturation(saturation)
        })
        val dw = (size.width * .5f).roundToInt().coerceAtLeast(1)
        val dh = (size.height * .5f).roundToInt().coerceAtLeast(1)
        val halfSize = IntSize(dw, dh)
        onDrawBehind {
            if (size.width > 0f && size.height > 0f) {
                val artwork = state.artwork
                val now = state.timeNanos
                val fraction = if (staticMode) 1f else artwork.fraction(style, now)
                val previous = artwork.previous.takeIf { !staticMode && (style == FLUID_MESH || fraction < 1f) }
                val time = now / 1_000_000_000f
                if (layer == null) {
                    drawIntoCanvas {
                        painter.draw(it, size.width, size.height, artwork.current, previous,
                            time, state.bend, fraction, filter)
                    }
                } else {
                    // The DrawScope overload in Compose 1.13.0-rc01 passes the live scope
                    // as its own density delegate. Use the independent composition values.
                    layer.record(density, direction, halfSize) {
                        drawIntoCanvas {
                            painter.draw(it, dw.toFloat(), dh.toFloat(), artwork.current, previous,
                                time, state.bend, fraction, filter)
                        }
                    }
                    scale(size.width / dw, size.height / dh, Offset.Zero) { drawLayer(layer) }
                }
            }
        }
    })
}

private class FluidRuntimePainter(private val style: Int) {
    private val paint = Paint()
    private var normal: Program? = null
    private var fade: Program? = null
    private var current: Texture? = null
    private var previous: Texture? = null

    fun prepare() {
        if (normal == null) normal = Program(style, false)
    }

    fun draw(canvas: Canvas, w: Float, h: Float, cover: FluidCover?, oldCover: FluidCover?,
             time: Float, bend: Float, fraction: Float, filter: ColorFilter?) {
        updateTextures(cover, oldCover)
        val next = current
        val old = previous
        if (next == null) {
            if (old != null) {
                if (style == FLUID_MESH) solid(canvas, w, h, 1f)
                shaderLayer(canvas, w, h, old, null, time, bend, 1f, filter)
            }
            solid(canvas, w, h, if (old == null) 1f else fraction)
        } else if (style == FLUID_MESH) {
            // Mesh patches can extend beyond the clip and multiple states are composited in order.
            solid(canvas, w, h, 1f)
            if (old != null) shaderLayer(canvas, w, h, old, null, time, bend, 1f, filter)
            if (fraction > 0f) shaderLayer(canvas, w, h, next, null, time, bend, fraction, filter)
        } else {
            shaderLayer(canvas, w, h, next, old, time, bend, fraction, filter)
        }
    }

    private fun updateTextures(nextCover: FluidCover?, oldCover: FluidCover?) {
        val cur = current
        val prev = previous
        if (cur?.cover === nextCover && prev?.cover === oldCover) return
        val next = texture(nextCover, cur, prev)
        val old = texture(oldCover, cur, prev)
        if (cur !== next && cur !== old) cur?.close()
        if (prev !== next && prev !== old) prev?.close()
        current = next
        previous = old
    }

    private fun texture(cover: FluidCover?, cur: Texture?, prev: Texture?): Texture? = when {
        cover == null -> null
        cur?.cover === cover -> cur
        prev?.cover === cover -> prev
        else -> Texture(cover, createFluidTextureShader(if (style == FLUID_PIXI) cover.raw else cover.adjusted))
    }

    private fun shaderLayer(canvas: Canvas, w: Float, h: Float, texture: Texture, old: Texture?,
                            time: Float, bend: Float, fraction: Float, filter: ColorFilter?) {
        val program = if (old == null) {
            normal ?: Program(style, false).also { normal = it }
        } else {
            fade ?: Program(style, true).also { fade = it }
        }
        val shader = program.shader
        program.bind(texture, old)
        shader.setFloatUniform("time", time)
        if (style == FLUID_MESH) {
            shader.setFloatUniform("alpha", fraction)
        } else {
            shader.setFloatUniform("resolution", w, h)
            if (old != null) shader.setFloatUniform("fade", fraction)
            if (style == FLUID_PIXI) shader.setFloatUniform("bend", bend)
        }
        val snapshot = shader.asComposeShader()
        try {
            paint.alpha = 1f
            paint.colorFilter = filter
            paint.shader = snapshot
            if (style == FLUID_MESH) canvas.drawFluidMesh(texture.cover.mesh, w, h, paint)
            else canvas.drawRect(0f, 0f, w, h, paint)
        } finally {
            paint.shader = null
            closeFluidShader(snapshot)
        }
    }

    private fun solid(canvas: Canvas, w: Float, h: Float, alpha: Float) {
        if (alpha <= 0f) return
        paint.colorFilter = null
        paint.color = Color(FLUID_NEUTRAL)
        paint.alpha = alpha
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    fun close() {
        normal?.let { closeFluidRuntime(it.shader) }
        fade?.let { closeFluidRuntime(it.shader) }
        current?.close()
        previous?.close()
    }

    private class Texture(val cover: FluidCover, val shader: Shader) {
        fun close() = closeFluidShader(shader)
    }

    private class Program(private val style: Int, fade: Boolean) {
        val shader = RuntimeShader(LyricFluidShaders.source(style, fade))
        private var current: Shader? = null
        private var previous: Shader? = null

        fun bind(texture: Texture, old: Texture?) {
            if (current !== texture.shader) {
                current = texture.shader
                shader.setInputShader("cover", texture.shader)
                if (style == FLUID_PIXI) shader.setFloatUniform("angles", texture.cover.angles)
            }
            if (old != null && previous !== old.shader) {
                previous = old.shader
                shader.setInputShader("coverPrev", old.shader)
                if (style == FLUID_PIXI) shader.setFloatUniform("anglesPrev", old.cover.angles)
            }
        }
    }
}

internal expect fun createFluidTextureShader(rgba: ByteArray): Shader
internal expect fun closeFluidShader(shader: Shader)
internal expect fun closeFluidRuntime(shader: RuntimeShader)
internal expect fun Canvas.drawFluidMesh(mesh: AMLLMeshGradient.Data, w: Float, h: Float, paint: Paint)

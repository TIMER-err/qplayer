package dev.t1m3.qplayer.app.lyrics

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    nativeResolutionMesh: Boolean = false,
) {
    val painter = remember(style) { FluidRuntimePainter(style) }
    DisposableEffect(painter) { onDispose { painter.close() } }
    LaunchedEffect(painter) { painter.prepareProgram(fading = false) }
    if (!staticMode && style != FLUID_MESH) {
        LaunchedEffect(painter) { painter.prepareProgram(fading = true) }
    }
    val artwork = state.artwork
    LaunchedEffect(painter, artwork) { painter.prepareTextures(artwork) }
    if (!active) return
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val layer = if (staticMode || nativeResolutionMesh && style == FLUID_MESH) null
    else rememberGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
    val frameCache = if (layer == null) null else remember { FluidFrameCache() }
    Box(modifier.graphicsLayer().drawWithCache {
        val filter = if (saturation == 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply {
            setToSaturation(saturation)
        })
        val maxDim = maxOf(size.width, size.height).coerceAtLeast(1f)
        val renderScale = minOf(0.5f, 512f / maxDim)
        val dw = (size.width * renderScale).roundToInt().coerceAtLeast(1)
        val dh = (size.height * renderScale).roundToInt().coerceAtLeast(1)
        val halfSize = IntSize(dw, dh)
        onDrawBehind {
            if (size.width > 0f && size.height > 0f) {
                val artwork = state.artwork
                val now = state.timeNanos
                val fraction = if (staticMode) 1f else artwork.fraction(style, now)
                val previous = artwork.previous.takeIf { !staticMode && (style == FLUID_MESH || fraction < 1f) }
                val time = now / 1_000_000_000f
                if (layer == null || frameCache == null) {
                    drawIntoCanvas {
                        painter.draw(it, size.width, size.height, artwork.current, previous,
                            time, state.bend, fraction, filter)
                    }
                } else {
                    val ready = painter.isReady()
                    val reuse = state.frozen &&
                        frameCache.artwork === artwork &&
                        frameCache.size == halfSize &&
                        frameCache.style == style &&
                        frameCache.saturation == saturation &&
                        frameCache.programReady == ready
                    if (!reuse) {
                        // The DrawScope overload in Compose 1.13.0-rc01 passes the live scope
                        // as its own density delegate. Use the independent composition values.
                        layer.record(density, direction, halfSize) {
                            drawIntoCanvas {
                                painter.draw(it, dw.toFloat(), dh.toFloat(), artwork.current, previous,
                                    time, state.bend, fraction, filter)
                            }
                        }
                        frameCache.artwork = artwork
                        frameCache.size = halfSize
                        frameCache.style = style
                        frameCache.saturation = saturation
                        frameCache.programReady = ready
                    }
                    scale(size.width / dw, size.height / dh, Offset.Zero) { drawLayer(layer) }
                }
            }
        }
    })
}

private class FluidFrameCache {
    var artwork: FluidArtwork? = null
    var size = IntSize.Zero
    var style = -1
    var saturation = -1f
    var programReady = false
}

private class FluidRuntimePainter(private val style: Int) {
    private val paint = Paint()
    private var normal by mutableStateOf<Program?>(null)
    private var fade by mutableStateOf<Program?>(null)
    private var textures by mutableStateOf(Textures(null, null))

    fun isReady(): Boolean = normal != null

    suspend fun prepareProgram(fading: Boolean) {
        if ((if (fading) fade else normal) != null) return
        var prepared: Program? = null
        try {
            withContext(Dispatchers.Default) { prepared = Program(style, fading) }
            if (fading) fade = prepared else normal = prepared
            prepared = null
        } finally {
            prepared?.close()
        }
    }

    suspend fun prepareTextures(artwork: FluidArtwork) {
        val before = textures
        val current = before.find(artwork.current)
        val previous = before.find(artwork.previous)
        var newCurrent: Texture? = null
        var newPrevious: Texture? = null
        try {
            if (current == null && artwork.current != null || previous == null && artwork.previous != null) {
                withContext(Dispatchers.Default) {
                    if (current == null) newCurrent = artwork.current?.let(::createTexture)
                    if (previous == null) newPrevious = artwork.previous?.let(::createTexture)
                }
            }
            val ready = Textures(current ?: newCurrent, previous ?: newPrevious)
            textures = ready
            newCurrent = null
            newPrevious = null
            before.closeExcept(ready)
        } finally {
            // A newer track or disposal can cancel while native preparation completes.
            newCurrent?.close()
            newPrevious?.close()
        }
    }

    fun draw(canvas: Canvas, w: Float, h: Float, cover: FluidCover?, oldCover: FluidCover?,
             time: Float, bend: Float, fraction: Float, filter: ColorFilter?) {
        val program = normal
        if (program == null) {
            solid(canvas, w, h, 1f)
            return
        }
        val ready = textures
        val next = ready.find(cover)
        val old = ready.find(oldCover)
        if (cover != null && next == null) {
            val lastReady = old ?: ready.current ?: ready.previous
            if (style == FLUID_MESH || lastReady == null) solid(canvas, w, h, 1f)
            if (lastReady != null) shaderLayer(program, canvas, w, h, lastReady, null, time, bend, 1f, filter)
        } else if (next == null) {
            if (old != null) {
                if (style == FLUID_MESH) solid(canvas, w, h, 1f)
                shaderLayer(program, canvas, w, h, old, null, time, bend, 1f, filter)
            }
            solid(canvas, w, h, if (old == null) 1f else fraction)
        } else if (style == FLUID_MESH) {
            // Mesh patches can extend beyond the clip and multiple states are composited in order.
            solid(canvas, w, h, 1f)
            if (old != null) shaderLayer(program, canvas, w, h, old, null, time, bend, 1f, filter)
            if (fraction > 0f) shaderLayer(program, canvas, w, h, next, null, time, bend, fraction, filter)
        } else {
            val fadeProgram = if (old == null) null else fade
            if (fadeProgram != null) {
                shaderLayer(fadeProgram, canvas, w, h, next, old, time, bend, fraction, filter)
            } else {
                shaderLayer(program, canvas, w, h, if (fraction < 1f) old ?: next else next, null,
                    time, bend, 1f, filter)
            }
        }
    }

    private fun createTexture(cover: FluidCover): Texture =
        Texture(cover, createFluidTextureShader(if (style == FLUID_PIXI) cover.raw else cover.adjusted))

    private fun shaderLayer(program: Program, canvas: Canvas, w: Float, h: Float, texture: Texture, old: Texture?,
                            time: Float, bend: Float, fraction: Float, filter: ColorFilter?) {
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
        normal?.close()
        fade?.close()
        textures.closeExcept(null)
    }

    private data class Textures(val current: Texture?, val previous: Texture?) {
        fun find(cover: FluidCover?): Texture? = when {
            cover == null -> null
            current?.cover === cover -> current
            previous?.cover === cover -> previous
            else -> null
        }

        fun closeExcept(keep: Textures?) {
            if (current !== keep?.current && current !== keep?.previous) current?.close()
            if (previous !== keep?.current && previous !== keep?.previous) previous?.close()
        }
    }

    private class Texture(val cover: FluidCover, val shader: Shader) {
        fun close() = closeFluidShader(shader)
    }

    private class Program(private val style: Int, fade: Boolean) {
        val shader = RuntimeShader(LyricFluidShaders.source(style, fade))
        fun close() = closeFluidRuntime(shader)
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

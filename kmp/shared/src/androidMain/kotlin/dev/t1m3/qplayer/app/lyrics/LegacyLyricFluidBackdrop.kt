package dev.t1m3.qplayer.app.lyrics

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@Composable
internal fun LegacyLyricFluidBackdrop(
    state: LyricFluidState, style: Int, staticMode: Boolean, saturation: Float, modifier: Modifier,
) {
    Box(modifier.background(Color(FLUID_NEUTRAL))) {
        AndroidView(
            factory = ::GlesFluidView,
            modifier = Modifier.matchParentSize(),
            onReset = null,
            onRelease = GlesFluidView::release,
            update = { it.bind(GlesFluidInputs(state, style, staticMode, saturation)) },
        )
    }
}

private data class GlesFluidInputs(
    val state: LyricFluidState, val style: Int, val staticMode: Boolean, val saturation: Float,
) {
    fun frame(): GlesFluidFrame {
        val now = state.timeNanos
        val artwork = state.artwork
        return GlesFluidFrame(artwork, style, staticMode, saturation, now / 1_000_000_000f, state.bend,
            if (staticMode) 1f else artwork.fraction(style, now))
    }
}

internal data class GlesFluidFrame(
    val artwork: FluidArtwork, val style: Int, val staticMode: Boolean, val saturation: Float,
    val time: Float, val bend: Float, val fraction: Float,
)

/** Just the surface and shader transport. All artwork, time and fade state is shared with Compose. */
private class GlesFluidView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var inputs: GlesFluidInputs? = null
    private var collector: Job? = null
    private var producer: GlesFluidProducer? = null
    private var renderWidth = 0
    private var renderHeight = 0
    private var released = false

    init {
        surfaceTextureListener = this
    }

    fun bind(value: GlesFluidInputs) {
        if (released || inputs == value) return
        inputs = value
        observe(isShown && windowVisibility == VISIBLE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        surfaceTexture?.takeIf { isAvailable }?.let { start(it, width, height) }
    }

    override fun onDetachedFromWindow() {
        observe(false)
        super.onDetachedFromWindow()
        stop()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        observe(isVisible)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) =
        start(surface, width, height)

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderWidth = width
        renderHeight = height
        observe(isShown && windowVisibility == VISIBLE)
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stop()
        // Let TextureView abandon the consumer immediately, unblocking any in-flight swap.
        return true
    }

    private fun start(texture: SurfaceTexture, width: Int, height: Int) {
        if (released || !isAttachedToWindow || producer != null) return
        renderWidth = width
        renderHeight = height
        producer = GlesFluidProducer(Surface(texture))
        observe(isShown && windowVisibility == VISIBLE)
    }

    private fun stop() {
        observe(false)
        producer?.close()
        producer = null
    }

    private fun observe(visible: Boolean) {
        collector?.cancel()
        collector = null
        if (!visible) {
            producer?.idle()
            return
        }
        val value = inputs ?: return
        val target = producer ?: return
        if (released || renderWidth <= 0 || renderHeight <= 0) return
        collector = scope.launch {
            snapshotFlow { value.frame() }.collect { target.submit(renderWidth, renderHeight, it) }
        }
    }

    fun release() {
        if (released) return
        released = true
        inputs = null
        scope.cancel()
        stop()
    }
}

private class GlesFluidProducer(private val surface: Surface) {
    private val lock = Any()
    private var width = 0
    private var height = 0
    private var pending: GlesFluidFrame? = null
    private var closed = false
    private val thread = HandlerThread("lyric-fluid-gl").apply { start() }
    private val handler = Handler(thread.looper)
    private var gl: FluidGlesRenderer? = null
    private var failed = false
    private val render = Runnable { draw() }

    fun submit(w: Int, h: Int, value: GlesFluidFrame) = synchronized(lock) {
        if (!closed) {
            width = w
            height = h
            pending = value
            handler.removeCallbacks(render)
            handler.post(render)
        }
    }

    fun idle() = synchronized(lock) {
        pending = null
        handler.removeCallbacks(render)
    }

    fun close() = synchronized(lock) {
        closed = true
        pending = null
        handler.removeCallbacks(render)
        handler.post {
            try {
                gl?.close()
            } finally {
                gl = null
                surface.release()
                thread.quitSafely()
            }
        }
    }

    private fun draw() {
        if (failed) return
        val w: Int
        val h: Int
        val frame: GlesFluidFrame
        synchronized(lock) {
            frame = pending ?: return
            w = width
            h = height
            pending = null
        }
        try {
            val renderer = gl ?: FluidGlesRenderer(surface).also { gl = it }
            renderer.draw(w, h, frame)
        } catch (error: RuntimeException) {
            failed = true
            gl?.close()
            gl = null
            if (synchronized(lock) { !closed }) Log.w("LyricFluid", "Unable to render GLES lyric backdrop", error)
        }
    }
}

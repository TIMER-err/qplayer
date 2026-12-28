package dev.t1m3.qplayer.app.lyrics

import android.opengl.EGL14
import android.opengl.EGL14.*
import android.opengl.GLES20.*
import android.view.Surface
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** GL and EGL objects are confined to the producer thread. No readback is needed. */
internal class FluidGlesRenderer(window: Surface) {
    private var display = EGL_NO_DISPLAY
    private var context = EGL_NO_CONTEXT
    private var surface = EGL_NO_SURFACE
    private val names = IntArray(1)
    private val quad: Int
    private val programs = Array<Program?>(6) { null }
    private val blit: Program
    private val neutral: Program
    private val framebuffer: Int
    private val framebufferTexture: Int
    private var targetWidth = 0
    private var targetHeight = 0
    private var current: GpuCover? = null
    private var previous: GpuCover? = null

    init {
        try {
            openEgl(window)
            glDisable(GL_DITHER) // The classic and mesh shaders supply their own subtle dither.
            glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
            val quadData = directBytes(8 * Float.SIZE_BYTES).asFloatBuffer().apply {
                put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
                flip()
            }
            quad = uploadBuffer(GL_ARRAY_BUFFER, quadData, 8 * Float.SIZE_BYTES)
            glEnableVertexAttribArray(POSITION)
            blit = Program(GlesFluidSource.QUAD_VERTEX, GlesFluidSource.BLIT)
            neutral = Program(GlesFluidSource.QUAD_VERTEX, GlesFluidSource.NEUTRAL)
            framebuffer = newName(::glGenFramebuffers)
            framebufferTexture = newTexture()
        } catch (error: RuntimeException) {
            close()
            throw error
        }
    }

    private fun openEgl(window: Surface) {
        val handle = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        checkEgl(handle != EGL_NO_DISPLAY, "eglGetDisplay")
        val version = IntArray(2)
        checkEgl(eglInitialize(handle, version, 0, version, 1), "eglInitialize")
        display = handle
        val attributes = intArrayOf(
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 0, EGL_STENCIL_SIZE, 0, EGL_SAMPLE_BUFFERS, 0,
            EGL_NONE,
        )
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val count = IntArray(1)
        checkEgl(eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0), "eglChooseConfig")
        check(count[0] > 0) { "No RGBA8 GLES window config" }
        val config = checkNotNull(configs[0])
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0)
        checkEgl(context != EGL_NO_CONTEXT, "eglCreateContext")
        surface = eglCreateWindowSurface(display, config, window, intArrayOf(EGL_NONE), 0)
        checkEgl(surface != EGL_NO_SURFACE, "eglCreateWindowSurface")
        checkEgl(eglMakeCurrent(display, surface, surface, context), "eglMakeCurrent")
    }

    fun draw(width: Int, height: Int, frame: GlesFluidFrame) {
        val previousCover = frame.artwork.previous.takeIf { !frame.staticMode && (frame.style == FLUID_MESH || frame.fraction < 1f) }
        updateCovers(frame.artwork.current, previousCover)
        val next = current
        val old = previous
        val scaled = frame.style != FLUID_MESH && !frame.staticMode && (next != null || old != null)
        val renderWidth = if (scaled) (width + 1) / 2 else width
        val renderHeight = if (scaled) (height + 1) / 2 else height
        if (scaled) bindTarget(renderWidth, renderHeight)
        else glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, renderWidth, renderHeight)
        glDisable(GL_BLEND)

        if (frame.style == FLUID_MESH || next == null) clearNeutral()
        if (next == null) {
            if (old != null) {
                drawLayer(old, null, frame, renderWidth, renderHeight, 1f)
                glEnable(GL_BLEND)
                glUseProgram(neutral.id)
                glUniform1f(neutral.alpha, frame.fraction)
                drawQuad()
                glDisable(GL_BLEND)
            }
        } else if (frame.style == FLUID_MESH) {
            if (old != null) {
                drawLayer(old, null, frame, renderWidth, renderHeight, 1f)
                glEnable(GL_BLEND)
            }
            if (frame.fraction > 0f) drawLayer(next, null, frame, renderWidth, renderHeight, frame.fraction)
            glDisable(GL_BLEND)
        } else {
            drawLayer(next, old, frame, renderWidth, renderHeight, 1f)
        }

        if (scaled) {
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glViewport(0, 0, width, height)
            glUseProgram(blit.id)
            bindTexture(framebufferTexture, blit.source)
            drawQuad()
        }
        checkEgl(eglSwapBuffers(display, surface), "eglSwapBuffers")
    }

    private fun updateCovers(nextCover: FluidCover?, oldCover: FluidCover?) {
        val next = current
        val old = previous
        if (next?.cover === nextCover && old?.cover === oldCover) return
        current = gpuCover(nextCover, next, old)
        previous = gpuCover(oldCover, next, old)
        if (next !== current && next !== previous) next?.close()
        if (old !== current && old !== previous) old?.close()
    }

    private fun gpuCover(cover: FluidCover?, next: GpuCover?, old: GpuCover?): GpuCover? = when {
        cover == null -> null
        next?.cover === cover -> next
        old?.cover === cover -> old
        else -> GpuCover(cover)
    }

    private fun drawLayer(cover: GpuCover, old: GpuCover?, frame: GlesFluidFrame,
                          width: Int, height: Int, alpha: Float) {
        val style = frame.style
        val index = style * 2 + if (old != null) 1 else 0
        val shader = programs[index] ?: Program(
            if (style == FLUID_MESH) GlesFluidSource.MESH_VERTEX else GlesFluidSource.QUAD_VERTEX,
            GlesFluidSource.effect(style, old != null),
        ).also { programs[index] = it }
        glUseProgram(shader.id)
        glUniform1f(shader.alpha, alpha)
        glUniform1f(shader.time, frame.time)
        glUniform1f(shader.saturation, frame.saturation)
        bindTexture(if (style == FLUID_PIXI) cover.raw else cover.adjusted, shader.source)
        if (style == FLUID_MESH) {
            // Same aspect fit as the Skia mesh, but positions are already GL clip coords.
            val aspect = width.toFloat() / height
            glUniform2f(shader.fit, maxOf(1f, 1f / aspect), maxOf(1f, aspect))
            vertexAttribute(POSITION, cover.positions)
            glEnableVertexAttribArray(UV)
            vertexAttribute(UV, cover.uv)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, cover.indices)
            glDrawElements(GL_TRIANGLES, cover.indexCount, GL_UNSIGNED_SHORT, 0)
            glDisableVertexAttribArray(UV)
        } else {
            glUniform2f(shader.size, width.toFloat(), height.toFloat())
            if (style == FLUID_PIXI) {
                glUniform1f(shader.bend, frame.bend)
                glUniform4fv(shader.angles, 1, cover.cover.angles, 0)
            }
            if (old != null) {
                glActiveTexture(GL_TEXTURE1)
                glBindTexture(GL_TEXTURE_2D, if (style == FLUID_PIXI) old.raw else old.adjusted)
                glUniform1i(shader.previous, 1)
                glActiveTexture(GL_TEXTURE0)
                glUniform1f(shader.fade, frame.fraction)
                if (style == FLUID_PIXI) glUniform4fv(shader.anglesPrev, 1, old.cover.angles, 0)
            }
            drawQuad()
        }
    }

    private fun clearNeutral() {
        glClearColor(10f / 255f, 10f / 255f, 14f / 255f, 1f)
        glClear(GL_COLOR_BUFFER_BIT)
    }

    private fun drawQuad() {
        vertexAttribute(POSITION, quad)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun vertexAttribute(location: Int, buffer: Int) {
        glBindBuffer(GL_ARRAY_BUFFER, buffer)
        glVertexAttribPointer(location, 2, GL_FLOAT, false, 0, 0)
    }

    private fun bindTarget(width: Int, height: Int) {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer)
        if (targetWidth == width && targetHeight == height) return
        glBindTexture(GL_TEXTURE_2D, framebufferTexture)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, framebufferTexture, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Incomplete fluid framebuffer" }
        targetWidth = width
        targetHeight = height
    }

    private fun bindTexture(texture: Int, uniform: Int) {
        glBindTexture(GL_TEXTURE_2D, texture)
        glUniform1i(uniform, 0)
    }

    private fun newTexture(): Int {
        val texture = newName(::glGenTextures)
        glBindTexture(GL_TEXTURE_2D, texture)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return texture
    }

    private fun uploadTexture(pixels: ByteArray): Int {
        val texture = newTexture()
        val size = FLUID_TEXTURE_SIZE
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, size, size, 0, GL_RGBA, GL_UNSIGNED_BYTE, ByteBuffer.wrap(pixels))
        return texture
    }

    private fun uploadBuffer(target: Int, data: Buffer, bytes: Int): Int {
        val buffer = newName(::glGenBuffers)
        glBindBuffer(target, buffer)
        glBufferData(target, bytes, data, GL_STATIC_DRAW)
        return buffer
    }

    private inline fun newName(generate: (Int, IntArray, Int) -> Unit): Int {
        generate(1, names, 0)
        return names[0].also { check(it != 0) { "GLES object allocation failed" } }
    }

    fun close() {
        // All GL objects are local to this unshared context and die with it.
        if (display != EGL_NO_DISPLAY) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface)
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
            eglTerminate(display)
            eglReleaseThread()
            display = EGL_NO_DISPLAY
        }
    }

    private inner class GpuCover(val cover: FluidCover) {
        val raw = uploadTexture(cover.raw)
        val adjusted = uploadTexture(cover.adjusted)
        val positions = uploadFloats(cover.mesh.normalizedPoints)
        val uv = uploadFloats(cover.mesh.textureCoordinates)
        val indexCount = cover.mesh.indices.size
        val indices = uploadBuffer(GL_ELEMENT_ARRAY_BUFFER, java.nio.ShortBuffer.wrap(cover.mesh.indices),
            indexCount * Short.SIZE_BYTES)

        private fun uploadFloats(data: FloatArray): Int =
            uploadBuffer(GL_ARRAY_BUFFER, java.nio.FloatBuffer.wrap(data), data.size * Float.SIZE_BYTES)

        fun close() {
            names[0] = raw
            glDeleteTextures(1, names, 0)
            names[0] = adjusted
            glDeleteTextures(1, names, 0)
            names[0] = positions
            glDeleteBuffers(1, names, 0)
            names[0] = uv
            glDeleteBuffers(1, names, 0)
            names[0] = indices
            glDeleteBuffers(1, names, 0)
        }
    }

    private class Program(vertex: String, fragment: String) {
        val id = glCreateProgram().also { program ->
            val vs = compile(GL_VERTEX_SHADER, vertex)
            val fs = compile(GL_FRAGMENT_SHADER, fragment)
            glAttachShader(program, vs)
            glAttachShader(program, fs)
            glBindAttribLocation(program, POSITION, "aPosition")
            glBindAttribLocation(program, UV, "aUV")
            glLinkProgram(program)
            glDeleteShader(vs)
            glDeleteShader(fs)
            val status = IntArray(1)
            glGetProgramiv(program, GL_LINK_STATUS, status, 0)
            check(status[0] == GL_TRUE) { glGetProgramInfoLog(program) }
        }
        val source = uniform("cover")
        val previous = uniform("coverPrev")
        val size = uniform("resolution")
        val fit = uniform("uFit")
        val time = uniform("time")
        val angles = uniform("angles")
        val anglesPrev = uniform("anglesPrev")
        val bend = uniform("bend")
        val alpha = uniform("alpha")
        val fade = uniform("fade")
        val saturation = uniform("uSaturation")

        private fun uniform(name: String): Int = glGetUniformLocation(id, name)
    }

    private companion object {
        const val POSITION = 0
        const val UV = 1

        fun directBytes(size: Int): ByteBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())

        fun compile(type: Int, source: String): Int {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            val status = IntArray(1)
            glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
            check(status[0] == GL_TRUE) { glGetShaderInfoLog(shader) }
            return shader
        }

        fun checkEgl(ok: Boolean, operation: String) {
            check(ok) { "$operation: EGL error 0x${EGL14.eglGetError().toString(16)}" }
        }
    }
}

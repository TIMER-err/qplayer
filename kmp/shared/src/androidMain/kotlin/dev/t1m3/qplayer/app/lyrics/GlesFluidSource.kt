package dev.t1m3.qplayer.app.lyrics

/** Translate the shared SkSL subset; the effects and their uniforms live in the original resources. */
internal object GlesFluidSource {
    const val QUAD_VERTEX = """
        attribute vec2 aPosition;
        varying mediump vec2 vUV;
        void main() {
            gl_Position = vec4(aPosition, 0.0, 1.0);
            vUV = aPosition * 0.5 + 0.5;
        }
    """

    const val MESH_VERTEX = """
        attribute vec2 aPosition;
        attribute vec2 aUV;
        uniform vec2 uFit;
        varying mediump vec2 vUV;
        void main() {
            gl_Position = vec4(aPosition * uFit, 0.0, 1.0);
            vUV = aUV;
        }
    """

    private const val PRECISION = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
    """

    const val BLIT = PRECISION + """
        uniform mediump sampler2D cover;
        varying mediump vec2 vUV;
        void main() {
            gl_FragColor = texture2D(cover, vUV);
        }
    """

    const val NEUTRAL = PRECISION + """
        uniform float alpha;
        void main() {
            gl_FragColor = vec4((vec3(10.0, 10.0, 14.0) / 255.0) * alpha, alpha);
        }
    """

    private val vectorType = Regex("\\b(?:float|half)([234])\\b")
    private val halfScalar = Regex("\\bhalf\\b")
    private val classicDither = Regex("(?m)^ *float dither = fract\\(sin[^\\n]*$")

    fun effect(style: Int, fade: Boolean): String {
        val fragment = LyricFluidShaders.source(style, fade)
            .replace(vectorType, "vec\$1")
            .replace(halfScalar, "float")
            .replace("uniform shader cover;", "")
            .replace("uniform shader coverPrev;", "")
            .replace("cover.eval(", "sampleCover(")
            .replace("coverPrev.eval(", "samplePreviousCover(")
            .replace(" main(", " renderEffect(")
            // The classic hash exceeds mediump's guaranteed integer range on some ES2 GPUs.
            .replace(classicDither) { line -> "#ifdef GL_FRAGMENT_PRECISION_HIGH\n${line.value}\n#else\nfloat dither = 0.5;\n#endif" }
        return buildString {
            append(PRECISION)
            appendLine("uniform float uSaturation;")
            appendLine("uniform mediump sampler2D cover;")
            appendLine("vec4 sampleCover(vec2 xy) { return texture2D(cover, xy / 32.0); }")
            if (fade) {
                appendLine("uniform mediump sampler2D coverPrev;")
                appendLine("vec4 samplePreviousCover(vec2 xy) { return texture2D(coverPrev, xy / 32.0); }")
            }
            if (style == FLUID_MESH) appendLine("varying mediump vec2 vUV;")
            appendLine(fragment)
            appendLine("void main() {")
            // Uploads start with the top bitmap row; gl_FragCoord starts at the bottom.
            if (style == FLUID_MESH) appendLine("  vec4 color = renderEffect(vUV);")
            else appendLine("  vec4 color = renderEffect(vec2(gl_FragCoord.x, resolution.y - gl_FragCoord.y));")
            appendLine("  if (uSaturation != 1.0) {")
            appendLine("    float luminance = dot(color.rgb, vec3(0.213, 0.715, 0.072));")
            appendLine("    color.rgb = clamp(mix(vec3(luminance), color.rgb, uSaturation), 0.0, color.a);")
            appendLine("  }")
            appendLine("  gl_FragColor = color;")
            appendLine("}")
        }
    }
}

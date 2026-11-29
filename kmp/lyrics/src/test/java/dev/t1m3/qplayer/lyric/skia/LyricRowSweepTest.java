package dev.t1m3.qplayer.lyric.skia;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.jetbrains.skia.Bitmap;
import org.jetbrains.skia.Paint;
import org.jetbrains.skia.Rect;
import org.jetbrains.skia.RuntimeEffect;
import org.jetbrains.skia.RuntimeShaderBuilder;
import org.jetbrains.skia.Shader;
import org.jetbrains.skia.Surface;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LyricRowSweepTest {
    @Test
    public void aTokenBoundaryDoesNotRestartTheFeatherInEitherDirection() throws IOException {
        String source;
        try (var in = getClass().getResourceAsStream("/shaders/lyric/lyric_row.sksl")) {
            source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (RuntimeEffect effect = RuntimeEffect.Companion.makeForShader(source);
             RuntimeShaderBuilder builder = new RuntimeShaderBuilder(effect);
             Shader white = Shader.Companion.makeColor(0xffffffff);
             Paint paint = new Paint();
             Surface surface = Surface.Companion.makeRasterN32Premul(48, 16);
             Bitmap pixels = new Bitmap()) {
            builder.child("content", white);
            builder.child("glow", white);
            float[] segments = new float[128 * 4];
            segments[1] = 24f;
            segments[4] = 24f;
            segments[5] = 48f;
            builder.uniform("segments", segments);
            builder.uniform("segmentCount", 2);
            builder.uniform("ribbonCount", 0);
            builder.uniform("sourceScale", 1f);
            builder.uniform("sweepFeather", 18f);
            builder.uniform("sweepX", 24f);
            builder.uniform("maskDark", .36f);
            pixels.allocN32Pixels(48, 16, false);
            for (int direction : new int[]{1, -1}) {
                builder.uniform("sweepDirection", (float) direction);
                try (Shader shader = SkiaInterop.makeShader(builder)) {
                    surface.getCanvas().clear(0);
                    paint.setShader(shader);
                    surface.getCanvas().drawRect(Rect.makeWH(48f, 16f), paint);
                    assertTrue(surface.readPixels(pixels, 0, 0));
                }
                assertEquals(255, alpha(pixels, direction == 1 ? 8 : 40));
                assertEquals(92, alpha(pixels, direction == 1 ? 40 : 8), 2);
                int left = alpha(pixels, 23);
                int right = alpha(pixels, 24);
                assertTrue(left > 145 && left < 200 && right > 145 && right < 200);
                assertTrue(direction * (left - right) > 0 && Math.abs(left - right) < 12);
            }
        }
    }

    private static int alpha(Bitmap pixels, int x) {
        return pixels.getColor(x, 8) >>> 24;
    }
}

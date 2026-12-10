package dev.t1m3.qplayer.lyric;

import dev.t1m3.qplayer.bridge.QPlayerNative;

/** Builds a soft white halo from glyph coverage, using three separable box passes. */
public final class LyricHaloBlur {
    private LyricHaloBlur() {}

    /** Replaces ARGB pixels with white pixels whose alpha approximates Gaussian blur. */
    public static void blur(int[] pixels, int width, int height, float sigma) {
        if (QPlayerNative.haloBlur(pixels, width, height, sigma)) return;
        blurJava(pixels, width, height, sigma);
    }

    private static void blurJava(int[] pixels, int width, int height, float sigma) {
        double variance = (double) sigma * sigma;
        int narrow = (int) Math.sqrt(4.0 * variance + 1.0);
        if ((narrow & 1) == 0) narrow--;
        int narrowPasses = (int) Math.round((12.0 * variance - 3.0 * narrow * narrow
                - 12.0 * narrow - 9.0) / (-4.0 * narrow - 4.0));

        // Carry fractional coverage between passes to avoid quantizing soft tails early.
        for (int i = 0; i < pixels.length; i++) pixels[i] = (pixels[i] >>> 24) << 8;
        int[] scratch = new int[pixels.length];
        for (int pass = 0; pass < 3; pass++) {
            int radius = (narrow >> 1) + (pass < narrowPasses ? 0 : 1);
            if (radius == 0) continue;
            box(pixels, scratch, height, width, width, 1, radius);
            box(scratch, pixels, width, height, 1, width, radius);
        }
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (((pixels[i] + 128) >> 8) << 24) | 0x00ffffff;
        }
    }

    private static void box(int[] src, int[] dst, int lines, int length, int lineStride, int step, int radius) {
        int diameter = radius * 2 + 1;
        for (int line = 0, start = 0; line < lines; line++, start += lineStride) {
            int sum = 0;
            for (int i = 0, p = start; i <= radius && i < length; i++, p += step) sum += src[p];
            for (int i = 0, p = start; i < length; i++, p += step) {
                dst[p] = (sum + diameter / 2) / diameter;
                if (i >= radius) sum -= src[p - radius * step];
                if (i + radius + 1 < length) sum += src[p + (radius + 1) * step];
            }
        }
    }
}

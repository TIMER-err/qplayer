package dev.t1m3.qplayer.lyric;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LyricHaloBlurTest {
    @Test
    public void aThinStrokeHasOneSoftPeakRatherThanRepeatedOutlines() {
        int width = 45, height = 33, center = width / 2;
        int[] pixels = new int[width * height];
        for (int y = 2; y < height - 2; y++) pixels[y * width + center] = 0xffffffff;
        LyricHaloBlur.blur(pixels, width, height, 4f);
        int row = height / 2 * width;
        int peak = pixels[row + center] >>> 24;
        assertTrue(peak > 15 && peak < 45);
        int previous = peak;
        for (int x = 1; x <= 15; x++) {
            int right = pixels[row + center + x] >>> 24;
            assertEquals(right, pixels[row + center - x] >>> 24);
            assertTrue(right <= previous);
            previous = right;
        }
        assertTrue((pixels[row + center + 4] >>> 24) > 0);
        assertEquals(0, pixels[row] >>> 24);
    }
}

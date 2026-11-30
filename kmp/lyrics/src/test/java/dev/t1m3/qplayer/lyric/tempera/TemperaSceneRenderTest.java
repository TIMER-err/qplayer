package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.lyric.LyricLine;
import dev.t1m3.qplayer.lyric.Syllable;
import org.jetbrains.skia.Bitmap;
import org.jetbrains.skia.Surface;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TemperaSceneRenderTest {
    @Test public void drawsTimedShotsInBothOrientationsAndRebuildsAfterRelease() {
        var lyrics = List.of(line(1_000, "戴上 ", "纸的帽子"), line(4_000, "The other ", "side of the moon"),
                line(7_000, "색과 ", "모양"));
        for (boolean portrait : new boolean[]{true, false}) {
            int width = portrait ? 240 : 360;
            int height = portrait ? 360 : 240;
            var page = new TemperaHostPage();
            page.advanceFade(true, 0);
            page.advanceFade(true, 250_000_000L);
            byte[] first;
            try (var surface = Surface.Companion.makeRasterN32Premul(width, height);
                 var graphics = new SkiaTemperaGraphics()) {
                graphics.bind(surface.getCanvas());
                byte[] opening = render(surface, graphics, page, lyrics, 0, width, height);
                first = render(surface, graphics, page, lyrics, 2_700, width, height);
                byte[] later = render(surface, graphics, page, lyrics, 5_700, width, height);
                assertFalse("the lyric shot replaces the opening card", Arrays.equals(opening, first));
                assertFalse("the next shot changes the composition", Arrays.equals(first, later));
                assertArrayEquals("seeking back resolves the same shot", first,
                        render(surface, graphics, page, lyrics, 2_700, width, height));
                page.releaseResources();
            }
            try (var surface = Surface.Companion.makeRasterN32Premul(width, height);
                 var graphics = new SkiaTemperaGraphics()) {
                graphics.bind(surface.getCanvas());
                assertArrayEquals("closing the backend must not change a reopened scene", first,
                        render(surface, graphics, page, lyrics, 2_700, width, height));
                page.releaseResources();
            }
        }
    }

    private static LyricLine line(long startMs, String opening, String ending) {
        var line = new LyricLine();
        line.syllables.add(new Syllable(opening, startMs, 1_200));
        line.syllables.add(new Syllable(ending, startMs + 1_200, 1_500));
        return line;
    }

    private static byte[] render(Surface surface, SkiaTemperaGraphics graphics, TemperaHostPage page,
                                 List<LyricLine> lines, long positionMs, int width, int height) {
        surface.getCanvas().clear(0);
        var frame = new TemperaFrame(lines, "#645589", "Printed paper", "Test artist",
                positionMs, 12_000, 0, false, 1, positionMs);
        TemperaCompositor.composite(graphics, page, frame, 1f, width, height, false, 0L, () -> { });
        try (var pixels = new Bitmap()) {
            pixels.allocN32Pixels(width, height, false);
            assertTrue(surface.readPixels(pixels, 0, 0));
            return pixels.readPixels(pixels.getImageInfo(), pixels.getRowBytes(), 0, 0);
        }
    }
}

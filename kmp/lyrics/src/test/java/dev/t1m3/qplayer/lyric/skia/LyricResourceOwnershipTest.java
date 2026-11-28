package dev.t1m3.qplayer.lyric.skia;

import dev.t1m3.qplayer.lyric.Syllable;
import org.jetbrains.skia.Font;
import org.jetbrains.skia.FontMgr;
import org.jetbrains.skia.FontStyle;
import org.jetbrains.skia.Image;
import org.jetbrains.skia.ImageFilter;
import org.jetbrains.skia.ImageInfo;
import org.jetbrains.skia.Surface;
import org.jetbrains.skia.Typeface;
import org.jetbrains.skia.impl.RefCnt;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class LyricResourceOwnershipTest {
    @Test
    public void repeatedScriptFallbackChecksDoNotRetainNativeTypefaceReferences() {
        try (Typeface face = FontMgr.Companion.getDefault()
                .matchFamilyStyle("sans-serif", FontStyle.Companion.getNORMAL());
             Font font = new Font(face, 32f)) {
            assertNotNull(face);
            // Resolve long-lived fallback faces/fonts before taking the baseline.
            checkFallbacks(font);
            int baseline = face.getRefCount();
            for (int i = 0; i < 200; i++) checkFallbacks(font);
            assertEquals("temporary getTypeface() references must be closed without GC",
                    baseline, face.getRefCount());
        }
    }

    private static void checkFallbacks(Font font) {
        Fonts.korean(font);
        Fonts.thai(font);
        Fonts.japanese(font);
    }

    @Test
    public void closingPageReleasesTheBuildersLastRasterAndGlowChildren() {
        assertRasterOwnershipReleased(false);
    }

    @Test
    public void replacingLayoutReleasesTheBuildersLastRasterAndGlowChildren() {
        assertRasterOwnershipReleased(true);
    }

    @Test
    public void supersededAndPostDisposalDecodeResultsReleaseTheirNativeImages() throws Exception {
        FluidBackground background = new FluidBackground(0);
        boolean disposed = false;
        Class<?> texturesClass = Class.forName(FluidBackground.class.getName() + "$DecodedTextures");
        Constructor<?> constructor = texturesClass.getDeclaredConstructor(
                String.class, Image.class, Image.class, float[].class, AMLLMeshGradient.Data.class);
        constructor.setAccessible(true);
        Method publish = FluidBackground.class.getDeclaredMethod("publishDecoded", texturesClass);
        publish.setAccessible(true);
        Image firstRaw = pixel(), firstAdjusted = pixel();
        Image nextRaw = pixel(), nextAdjusted = pixel();
        Image lateRaw = pixel(), lateAdjusted = pixel();
        try (Observer firstRawObserver = new Observer(firstRaw);
             Observer firstAdjustedObserver = new Observer(firstAdjusted);
             Observer nextRawObserver = new Observer(nextRaw);
             Observer nextAdjustedObserver = new Observer(nextAdjusted);
             Observer lateRawObserver = new Observer(lateRaw);
             Observer lateAdjustedObserver = new Observer(lateAdjusted)) {
            Object first = constructor.newInstance("first", firstRaw, firstAdjusted, new float[4], null);
            Object next = constructor.newInstance("next", nextRaw, nextAdjusted, new float[4], null);
            Object late = constructor.newInstance("late", lateRaw, lateAdjusted, new float[4], null);
            publish.invoke(background, first);
            publish.invoke(background, next);
            assertEquals(1, firstRawObserver.refCount());
            assertEquals(1, firstAdjustedObserver.refCount());
            background.dispose();
            disposed = true;
            assertEquals(1, nextRawObserver.refCount());
            assertEquals(1, nextAdjustedObserver.refCount());
            // Deterministically exercise a worker finishing after shutdownNow().
            publish.invoke(background, late);
            assertEquals(1, lateRawObserver.refCount());
            assertEquals(1, lateAdjustedObserver.refCount());
        } finally {
            if (!disposed) background.dispose();
        }
    }

    private static Image pixel() {
        return Image.Companion.makeRaster(ImageInfo.Companion.makeN32Premul(1, 1), new byte[4], 4);
    }

    /**
     * An independent native reference to an image. Skiko cannot hand out a second
     * owning {@code Image} wrapper, so an image filter holds the reference and the
     * count is read through the native pointer captured while the image was alive.
     */
    private static final class Observer implements AutoCloseable {
        private final long ptr;
        private final ImageFilter holder;

        Observer(Image image) {
            ptr = image.get_ptr$skiko();
            holder = ImageFilter.Companion.makeImage(image);
        }

        int refCount() {
            return RefCnt._nGetRefCount(ptr);
        }

        @Override
        public void close() {
            holder.close();
        }
    }

    private static void assertRasterOwnershipReleased(boolean replaceLayout) {
        List<Syllable> syllables = Collections.singletonList(new Syllable("Held", 0, 4000));
        try (Typeface face = FontMgr.Companion.getDefault()
                .matchFamilyStyle("sans-serif", FontStyle.Companion.getNORMAL());
             Font font = new Font(face, 32f);
             Surface surface = Surface.Companion.makeRasterN32Premul(400, 150);
             LyricTextShaper shaper = new LyricTextShaper();
             LyricRowRenderer renderer = new LyricRowRenderer()) {
            LyricSkia.setCanvas(surface.getCanvas());
            LyricTextShaper.ShapedRow row = shaper.shapeMainRow(syllables, 0, 1, font);
            try {
                renderer.drawRow(syllables, row, 30, 70,
                        font.getMetrics().getAscent(), font.getMetrics().getDescent(),
                        2000, 1f, 1f, true, false, true, false, true);
                assertNotNull("the real shader path must have rasterized the row", row.highResImageShader);
                assertNotNull("the held word must have produced a glow raster", row.glowImageShader);
                // Independent native references keep each image observable after all
                // production owners release it; a refcount of one proves no hidden
                // native builder/Paint child is retaining those pixel buffers.
                try (Observer content = new Observer(row.highResImage);
                     Observer glow = new Observer(row.glowImage)) {
                    if (replaceLayout) {
                        row.close();
                        row = null;
                        renderer.clearRasterCache();
                    } else {
                        renderer.releaseRasterCache();
                    }
                    assertEquals("only the test observer may own the content raster", 1, content.refCount());
                    assertEquals("only the test observer may own the glow raster", 1, glow.refCount());
                }
            } finally {
                if (row != null) row.close();
                LyricSkia.setCanvas(null);
            }
        }
    }
}

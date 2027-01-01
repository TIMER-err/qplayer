package dev.t1m3.qplayer.lyric.tempera;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class TemperaRendererAndCompositionTest {

    @Test
    public void aperturePunchRowAndPosterChevronEmitInBoundsHatchedGeometry() {
        List<float[]> drawnLines = new ArrayList<>();
        TemperaGraphics spy = new SpyGraphics() {
            @Override public void drawLines(float[] points, int color, float alpha, float stroke) {
                drawnLines.add(points);
            }
        };

        TemperaPalette.Palette palette = TemperaPalette.resolve(
                new TemperaPalette.Theme("#F7F5EE", "#181818", "#555555", "#C44536"), "flat");

        Map<String, TemperaCompositions.Drawer> apertures = new HashMap<>();
        TemperaApertureCompositions.register(apertures);
        List<TemperaDraw.Graphic> punchNodes = new ArrayList<>();
        TemperaCompositionContext apertureCtx = new TemperaCompositionContext() {
            @Override public void add(TemperaDraw.Graphic node, TemperaBlocks.BlockOptions o, TemperaDraw.Graphic p) {
                punchNodes.add(node);
            }
            @Override public TemperaDraw.Graphic createGroup(float r, float x, float y) {
                return new TemperaDraw.Graphic();
            }
        };
        apertureCtx.palette = palette;
        apertureCtx.width = 400f;
        apertureCtx.height = 800f;
        apertureCtx.seed = 42;
        apertureCtx.bleed = 24f;
        apertures.get("punch-row").draw(apertureCtx);
        for (TemperaDraw.Graphic node : punchNodes) {
            node.alpha = 1f;
            node.paint(spy);
            node.close();
        }
        assertFalse("punch-row must draw lines", drawnLines.isEmpty());
        for (float[] pts : drawnLines) {
            for (int i = 1; i < pts.length; i += 2) {
                assertTrue("line Y must stay inside viewport height 800, got " + pts[i],
                        pts[i] >= 0f && pts[i] <= 800f);
            }
        }

        drawnLines.clear();
        Map<String, TemperaCompositions.Drawer> posters = new HashMap<>();
        TemperaPosterCompositions.register(posters);
        List<TemperaDraw.Graphic> posterNodes = new ArrayList<>();
        TemperaCompositionContext posterCtx = new TemperaCompositionContext() {
            @Override public void add(TemperaDraw.Graphic node, TemperaBlocks.BlockOptions o, TemperaDraw.Graphic p) {
                posterNodes.add(node);
            }
            @Override public TemperaDraw.Graphic createGroup(float r, float x, float y) {
                return new TemperaDraw.Graphic();
            }
        };
        posterCtx.palette = palette;
        posterCtx.width = 400f;
        posterCtx.height = 800f;
        posterCtx.seed = 42;
        posterCtx.bleed = 24f;
        posters.get("arrow-wedge").draw(posterCtx);
        for (TemperaDraw.Graphic node : posterNodes) {
            node.alpha = 1f;
            node.paint(spy);
            node.close();
        }
        int hatchedCount = 0;
        for (float[] pts : drawnLines) {
            if (pts.length > 6) hatchedCount++;
        }
        assertTrue("arrow-wedge split arms must both produce non-empty hatch lines, found " + hatchedCount,
                hatchedCount >= 2);
    }

    @Test
    public void pageRendererFadesOutroAndPreRollsOnDirectSeekAndRebuildsOnTuningChanges() {
        List<Float> saveAlphas = new ArrayList<>();
        int[] pathDraws = {0};
        TemperaGraphics spy = new SpyGraphics() {
            @Override public int saveAlpha(float l, float t, float r, float b, float a) {
                saveAlphas.add(a);
                return 0;
            }
            @Override public void drawPath(Geometry p, int color, float alpha, float stroke, Gradient g) {
                pathDraws[0]++;
            }
        };

        TemperaTypes.Shot s0 = new TemperaTypes.Shot();
        s0.id = "s0";
        s0.kind = "duo-split";
        s0.startTime = 2.0;
        s0.endTime = 5.0;
        s0.lyricEndTime = 4.5;
        s0.camera = new TemperaTypes.CameraKey(0f, 0f, 1f, 0f);
        s0.cameraEnd = new TemperaTypes.CameraKey(0f, 0f, 1f, 0f);

        TemperaTypes.Paragraph p0 = new TemperaTypes.Paragraph();
        p0.id = "p0";
        p0.kind = "verse";
        p0.startTime = 2.0;
        p0.endTime = 5.0;
        p0.shots.add(s0);
        TemperaTypes.Transition tOut = new TemperaTypes.Transition();
        tOut.kind = "cross-fade";
        tOut.startTime = 4.4;
        tOut.endTime = 5.0;
        p0.transitionOut = tOut;

        TemperaTypes.Shot s1 = new TemperaTypes.Shot();
        s1.id = "s1";
        s1.kind = "quad-split";
        s1.startTime = 5.0;
        s1.endTime = 8.0;
        s1.lyricEndTime = 7.5;
        s1.camera = new TemperaTypes.CameraKey(0f, 0f, 1f, 0f);
        s1.cameraEnd = new TemperaTypes.CameraKey(0f, 0f, 1f, 0f);

        TemperaTypes.Paragraph p1 = new TemperaTypes.Paragraph();
        p1.id = "p1";
        p1.kind = "chorus";
        p1.startTime = 5.0;
        p1.endTime = 8.0;
        p1.shots.add(s1);

        TemperaTypes.Program program = new TemperaTypes.Program();
        program.seed = "seed";
        program.paragraphs.add(p0);
        program.paragraphs.add(p1);

        TemperaPageRenderer preRollRenderer = new TemperaPageRenderer(spy);
        try {
            TemperaPalette.Theme theme = new TemperaPalette.Theme("#F7F5EE", "#181818", "#555555", "#C44536");
            preRollRenderer.setProgram(program, theme, null);
            pathDraws[0] = 0;
            preRollRenderer.render(spy, 4.6, 1f, 400f, 800f, "Song", "Artist");
            assertTrue("preRoll direct seek should draw p0 and incoming p1 paths", pathDraws[0] >= 4);
        } finally {
            preRollRenderer.dispose();
        }

        TemperaPageRenderer renderer = new TemperaPageRenderer(spy);
        try {
            TemperaPalette.Theme theme = new TemperaPalette.Theme("#F7F5EE", "#181818", "#555555", "#C44536");
            renderer.setProgram(program, theme, null);

            saveAlphas.clear();
            renderer.render(spy, 8.2, 1f, 400f, 800f, "Song", "Artist");
            assertTrue("outro handoff should fade idle card in cleanly",
                    saveAlphas.stream().anyMatch(a -> a > 0.05f && a < 0.95f));

            saveAlphas.clear();
            renderer.render(spy, 12.0, 1f, 400f, 800f, "Song", "Artist");
            assertTrue("settled outro must paint full idle card without saveAlpha fade", saveAlphas.isEmpty());

            TemperaTuning grad = new TemperaTuning();
            grad.colorMode = "gradient";
            grad.layerImageFrequency = 2;
            grad.layerImageDepth = "above";
            renderer.setTuning(grad);
            renderer.render(spy, 5.5, 1f, 400f, 800f, "Song", "Artist");
        } finally {
            renderer.dispose();
        }
    }

    private static class SpyGraphics implements TemperaGraphics {
        @Override public int save() { return 0; }
        @Override public int saveAlpha(float l, float t, float r, float b, float a) { return 0; }
        @Override public int saveInversion() { return 0; }
        @Override public void restoreToCount(int save) {}
        @Override public void translate(float x, float y) {}
        @Override public void rotate(float degrees) {}
        @Override public void scale(float x, float y) {}
        @Override public Geometry path(boolean evenOdd) {
            return new Geometry() {
                @Override public void moveTo(float x, float y) {}
                @Override public void lineTo(float x, float y) {}
                @Override public void closeContour() {}
                @Override public void circle(float x, float y, float r) {}
                @Override public void finish() {}
                @Override public void close() {}
            };
        }
        @Override public Gradient linear(float x0, float y0, float x1, float y1, int[] c, float[] s) {
            return () -> {};
        }
        @Override public void drawPath(Geometry p, int color, float alpha, float stroke, Gradient g) {}
        @Override public void drawLines(float[] points, int color, float alpha, float stroke) {}
        @Override public void drawRect(float l, float t, float r, float b, int c, float a) {}
        @Override public void drawRadial(float w, float h, float cx, float cy, float r, int[] c, float[] s, float a) {}
        @Override public void drawImage(Image img, float x, float y, float a) {}
        @Override public float measure(int w, float s, String t) { return 40f; }
        @Override public Text shape(int w, float s, String t) {
            return new Text() {
                @Override public float width() { return 40f; }
                @Override public float centeredBaseline() { return 0f; }
                @Override public void close() {}
            };
        }
        @Override public void drawText(Text text, float x, float baseline, int color, float alpha) {}
        @Override public ImageDecoder imageDecoder() { return p -> null; }
        @Override public void close() {}
    }
}

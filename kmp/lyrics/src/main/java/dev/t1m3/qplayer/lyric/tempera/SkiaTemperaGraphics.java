package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.lyric.skia.SkiaInterop;
import dev.t1m3.qplayer.store.StorageFiles;
import org.jetbrains.skia.Bitmap;
import org.jetbrains.skia.BlendMode;
import org.jetbrains.skia.Canvas;
import org.jetbrains.skia.ColorFilter;
import org.jetbrains.skia.Font;
import org.jetbrains.skia.ImageFilter;
import org.jetbrains.skia.Paint;
import org.jetbrains.skia.PaintMode;
import org.jetbrains.skia.PathBuilder;
import org.jetbrains.skia.PathDirection;
import org.jetbrains.skia.PathFillMode;
import org.jetbrains.skia.Rect;
import org.jetbrains.skia.Shader;
import org.jetbrains.skia.TextLine;

import java.io.IOException;
import java.nio.file.Path;

/** Desktop Tempera draws straight into the Compose Skia canvas. */
public final class SkiaTemperaGraphics implements TemperaGraphics {
    private Canvas canvas;
    private final Paint paint = new Paint();
    private final Paint layerPaint = new Paint();
    private final Paint inversionMask = new Paint();
    private final ColorFilter invert = SkiaInterop.colorMatrixFilter(new float[]{
            -1f, 0f, 0f, 0f, 1f,
            0f, -1f, 0f, 0f, 1f,
            0f, 0f, -1f, 0f, 1f,
            0f, 0f, 0f, 1f, 0f});
    private final ImageFilter inversionBackdrop = ImageFilter.Companion.makeColorFilter(invert, null, null);
    private final Canvas.SaveLayerRec inversionLayer = new Canvas.SaveLayerRec(
            null, null, inversionBackdrop, null, new Canvas.SaveLayerFlags(0));

    public SkiaTemperaGraphics() {
        paint.setAntiAlias(true);
        inversionMask.setBlendMode(BlendMode.DST_IN);
        inversionMask.setColor(0xFFFFFFFF);
    }

    public void bind(Canvas canvas) { this.canvas = canvas; }

    @Override public int save() { return canvas.save(); }

    @Override public int saveAlpha(float left, float top, float right, float bottom, float alpha) {
        return canvas.saveLayer(Rect.makeLTRB(left, top, right, bottom), layerPaint.setAlphaf(alpha));
    }

    // Preserve the existing masked backdrop filter; Difference is dropped by some Windows GL drivers.
    @Override public int saveInversion() {
        int save = canvas.saveLayer(inversionLayer);
        canvas.saveLayer(null, inversionMask);
        return save;
    }

    @Override public void restoreToCount(int save) { canvas.restoreToCount(save); }
    @Override public void translate(float x, float y) { canvas.translate(x, y); }
    @Override public void rotate(float degrees) { canvas.rotate(degrees); }
    @Override public void scale(float x, float y) { canvas.scale(x, y); }

    private static final class SkiaPath implements Geometry {
        private PathBuilder builder;
        private org.jetbrains.skia.Path path;

        SkiaPath(boolean evenOdd) {
            builder = evenOdd ? new PathBuilder(PathFillMode.EVEN_ODD) : new PathBuilder();
        }

        @Override public void moveTo(float x, float y) { builder.moveTo(x, y); }
        @Override public void lineTo(float x, float y) { builder.lineTo(x, y); }
        @Override public void closeContour() { builder.closePath(); }
        @Override public void circle(float x, float y, float radius) {
            builder.addCircle(x, y, radius, PathDirection.CLOCKWISE);
        }
        @Override public void finish() {
            path = builder.detach();
            builder.close();
            builder = null;
        }
        @Override public void close() {
            if (builder != null) builder.close();
            if (path != null) path.close();
        }
    }

    private record SkiaGradient(Shader shader) implements Gradient {
        @Override public void close() { shader.close(); }
    }

    private record SkiaText(TextLine line, float width, float centeredBaseline) implements Text {
        @Override public void close() { line.close(); }
    }

    private record SkiaImage(org.jetbrains.skia.Image image) implements Image {
        @Override public int width() { return image.getWidth(); }
        @Override public int height() { return image.getHeight(); }
        @Override public void close() { image.close(); }
    }

    @Override public Geometry path(boolean evenOdd) { return new SkiaPath(evenOdd); }

    @Override public Gradient linear(float x0, float y0, float x1, float y1, int[] colors, float[] stops) {
        return new SkiaGradient(SkiaInterop.linearGradient(x0, y0, x1, y1, colors, stops));
    }

    private Paint setup(int color, float alpha, float stroke) {
        paint.setMode(stroke > 0f ? PaintMode.STROKE : PaintMode.FILL);
        if (stroke > 0f) paint.setStrokeWidth(stroke);
        paint.setColor(color);
        paint.setAlphaf(alpha);
        return paint;
    }

    @Override public void drawPath(Geometry path, int color, float alpha, float stroke, Gradient gradient) {
        setup(color, alpha, stroke);
        if (gradient != null) paint.setShader(((SkiaGradient) gradient).shader);
        try {
            canvas.drawPath(((SkiaPath) path).path, paint);
        } finally {
            if (gradient != null) paint.setShader(null);
        }
    }

    @Override public void drawLines(float[] points, int color, float alpha, float stroke) {
        canvas.drawLines(points, setup(color, alpha, stroke));
    }

    @Override public void drawRect(float left, float top, float right, float bottom, int color, float alpha) {
        canvas.drawRect(Rect.makeLTRB(left, top, right, bottom), setup(color, alpha, 0f));
    }

    @Override public void drawRadial(float w, float h, float cx, float cy, float radius,
                                     int[] colors, float[] stops, float alpha) {
        try (Shader shader = SkiaInterop.radialGradient(cx, cy, radius, colors, stops)) {
            paint.setShader(shader);
            canvas.drawRect(Rect.makeWH(w, h), setup(0xFFFFFFFF, alpha, 0f));
        } finally {
            paint.setShader(null);
        }
    }

    @Override public void drawImage(Image image, float x, float y, float alpha) {
        canvas.drawImage(((SkiaImage) image).image, x, y, layerPaint.setAlphaf(alpha));
    }

    @Override public float measure(int weight, float size, String text) {
        Font font = TemperaFonts.forText(weight, size, text);
        if (font == null) return 0f;
        try {
            return font.measureTextWidth(text);
        } catch (RuntimeException e) {
            return text.length() * size * 0.6f;
        }
    }

    @Override public Text shape(int weight, float size, String text) {
        Font font = TemperaFonts.forText(weight, size, text);
        if (font == null) return null;
        TextLine line = TextLine.Companion.make(text, font);
        return new SkiaText(line, line.getWidth(), -SkiaInterop.verticalCenter(font));
    }

    @Override public void drawText(Text text, float x, float baseline, int color, float alpha) {
        canvas.drawTextLine(((SkiaText) text).line, x, baseline, setup(color, alpha, 0f));
    }

    @Override public ImageDecoder imageDecoder() { return SkiaTemperaGraphics::decodeImage; }

    static Image decodeImage(Path path) throws IOException {
        try (org.jetbrains.skia.Image encoded = org.jetbrains.skia.Image.Companion.makeFromEncoded(StorageFiles.readBytes(path));
             Bitmap pixels = new Bitmap()) {
            // Force lazy codecs on the worker and publish immutable pixels.
            if (encoded == null || !pixels.allocPixels(encoded.getImageInfo()) || !encoded.readPixels(pixels)) return null;
            pixels.setImmutable();
            return new SkiaImage(org.jetbrains.skia.Image.Companion.makeFromBitmap(pixels));
        }
    }

    @Override public void close() {
        canvas = null;
        paint.close();
        layerPaint.close();
        inversionMask.close();
        inversionBackdrop.close();
        invert.close();
        TemperaFonts.dispose();
    }
}

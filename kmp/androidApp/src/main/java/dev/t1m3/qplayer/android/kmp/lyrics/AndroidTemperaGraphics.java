package dev.t1m3.qplayer.android.kmp.lyrics;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;

import androidx.annotation.RequiresApi;

import dev.t1m3.qplayer.lyric.tempera.TemperaGraphics;

import java.nio.file.Path;
import java.util.Arrays;

/** The Tempera drawing vocabulary on Android's public Canvas API, with no Skiko JNI. */
public final class AndroidTemperaGraphics implements TemperaGraphics {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint inversionPaint;
    private final LegacyTemperaLayers legacy;
    private final Typeface regular;
    private final Typeface bold;
    private final Typeface heavy;
    private Canvas canvas;
    private static final int RADIAL_CACHE_SIZE = 4;
    private final RadialEntry[] radialCache = new RadialEntry[RADIAL_CACHE_SIZE];
    private int radialCursor;

    private static final class RadialEntry {
        final float cx, cy, radius;
        final int[] colors;
        final float[] stops;
        final RadialGradient shader;

        RadialEntry(float cx, float cy, float radius, int[] colors, float[] stops, RadialGradient shader) {
            this.cx = cx;
            this.cy = cy;
            this.radius = radius;
            this.colors = colors.clone();
            this.stops = stops != null ? stops.clone() : null;
            this.shader = shader;
        }

        boolean matches(float cx, float cy, float radius, int[] colors, float[] stops) {
            return this.cx == cx && this.cy == cy && this.radius == radius
                    && Arrays.equals(this.colors, colors) && Arrays.equals(this.stops, stops);
        }
    }

    public AndroidTemperaGraphics(AssetManager assets, Typeface regular) {
        this.regular = regular;
        bold = new Typeface.Builder(assets, "SFPro-Bold.ttf").setFallback("sans-serif").build();
        heavy = new Typeface.Builder(assets, "SFPro-Heavy.otf").setFallback("sans-serif").build();
        if (Build.VERSION.SDK_INT >= 29) {
            inversionPaint = Api29.inversionPaint();
            legacy = null;
        } else {
            inversionPaint = null;
            legacy = new LegacyTemperaLayers();
        }
    }

    public void bind(Canvas target, int width, int height) {
        if (legacy != null) legacy.begin(target, width, height);
        else canvas = target;
    }

    public void unbind() {
        if (legacy != null) legacy.finish();
        canvas = null;
    }

    private Canvas activeCanvas() { return legacy == null ? canvas : legacy.canvas(); }

    @Override public int save() { return legacy == null ? canvas.save() : legacy.save(); }

    @Override public int saveAlpha(float left, float top, float right, float bottom, float alpha) {
        return legacy == null ? canvas.saveLayerAlpha(left, top, right, bottom, opacity(alpha))
                : legacy.saveLayer(left, top, right, bottom, opacity(alpha));
    }

    @Override public int saveInversion() {
        return legacy == null ? canvas.saveLayer(null, inversionPaint) : legacy.saveInversion();
    }

    @Override public void restoreToCount(int save) {
        if (legacy == null) canvas.restoreToCount(save);
        else legacy.restoreToCount(save);
    }
    @Override public void translate(float x, float y) { activeCanvas().translate(x, y); }
    @Override public void rotate(float degrees) { activeCanvas().rotate(degrees); }
    @Override public void scale(float x, float y) { activeCanvas().scale(x, y); }

    private static final class AndroidPath implements Geometry {
        private final android.graphics.Path path = new android.graphics.Path();

        AndroidPath(boolean evenOdd) {
            if (evenOdd) path.setFillType(android.graphics.Path.FillType.EVEN_ODD);
        }
        @Override public void moveTo(float x, float y) { path.moveTo(x, y); }
        @Override public void lineTo(float x, float y) { path.lineTo(x, y); }
        @Override public void closeContour() { path.close(); }
        @Override public void circle(float x, float y, float radius) {
            path.addCircle(x, y, radius, android.graphics.Path.Direction.CW);
        }
        @Override public void finish() { }
        @Override public void close() { path.reset(); }
    }

    private record AndroidGradient(Shader shader) implements Gradient {
        @Override public void close() { }
    }

    private record AndroidText(String text, Typeface face, float size, float width,
                               float centeredBaseline) implements Text {
        @Override public void close() { }
    }

    private record AndroidImage(Bitmap bitmap) implements Image {
        @Override public int width() { return bitmap.getWidth(); }
        @Override public int height() { return bitmap.getHeight(); }
        // A hardware display list may still reference the bitmap; Android owns its lifetime.
        @Override public void close() { }
    }

    @Override public Geometry path(boolean evenOdd) { return new AndroidPath(evenOdd); }

    @Override public Gradient linear(float x0, float y0, float x1, float y1, int[] colors, float[] stops) {
        return new AndroidGradient(new LinearGradient(x0, y0, x1, y1, colors, stops, Shader.TileMode.CLAMP));
    }

    private Paint setup(int color, float alpha, float stroke) {
        paint.setStyle(stroke > 0f ? Paint.Style.STROKE : Paint.Style.FILL);
        if (stroke > 0f) paint.setStrokeWidth(stroke);
        paint.setColor(color);
        paint.setAlpha(opacity(alpha));
        return paint;
    }

    @Override public void drawPath(Geometry path, int color, float alpha, float stroke, Gradient gradient) {
        setup(color, alpha, stroke);
        if (gradient != null) paint.setShader(((AndroidGradient) gradient).shader);
        try {
            activeCanvas().drawPath(((AndroidPath) path).path, paint);
        } finally {
            if (gradient != null) paint.setShader(null);
        }
    }

    @Override public void drawLines(float[] points, int color, float alpha, float stroke) {
        activeCanvas().drawLines(points, setup(color, alpha, stroke));
    }

    @Override public void drawRect(float left, float top, float right, float bottom, int color, float alpha) {
        activeCanvas().drawRect(left, top, right, bottom, setup(color, alpha, 0f));
    }

    @Override public void drawRadial(float w, float h, float cx, float cy, float radius,
                                     int[] colors, float[] stops, float alpha) {
        RadialGradient shader = null;
        for (int i = 0; i < RADIAL_CACHE_SIZE; i++) {
            RadialEntry entry = radialCache[i];
            if (entry != null && entry.matches(cx, cy, radius, colors, stops)) {
                shader = entry.shader;
                break;
            }
        }
        if (shader == null) {
            shader = new RadialGradient(cx, cy, radius, colors, stops, Shader.TileMode.CLAMP);
            radialCache[radialCursor] = new RadialEntry(cx, cy, radius, colors, stops, shader);
            radialCursor = (radialCursor + 1) % RADIAL_CACHE_SIZE;
        }
        paint.setShader(shader);
        try {
            activeCanvas().drawRect(0f, 0f, w, h, setup(Color.WHITE, alpha, 0f));
        } finally {
            paint.setShader(null);
        }
    }

    @Override public void drawImage(Image image, float x, float y, float alpha) {
        bitmapPaint.setAlpha(opacity(alpha));
        activeCanvas().drawBitmap(((AndroidImage) image).bitmap, x, y, bitmapPaint);
    }

    private Typeface face(int weight) {
        if (weight > 800 && heavy != null) return heavy;
        if (weight > 550 && bold != null) return bold;
        return regular;
    }

    private void applyFace(Typeface face, float size) {
        paint.setTypeface(face);
        paint.setTextSize(size);
    }

    @Override public float measure(int weight, float size, String text) {
        applyFace(face(weight), size);
        return paint.measureText(text);
    }

    @Override public Text shape(int weight, float size, String text) {
        Typeface face = face(weight);
        applyFace(face, size);
        return new AndroidText(text, face, size, paint.measureText(text), -(paint.ascent() + paint.descent()) / 2f);
    }

    @Override public void drawText(Text text, float x, float baseline, int color, float alpha) {
        AndroidText line = (AndroidText) text;
        applyFace(line.face, line.size);
        activeCanvas().drawText(line.text, x, baseline, setup(color, alpha, 0f));
    }

    @Override public ImageDecoder imageDecoder() { return AndroidTemperaGraphics::decodeImage; }

    private static Image decodeImage(Path path) {
        String file = path.toString();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1024) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeFile(file, options);
        if (bitmap == null) return null;
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        return new AndroidImage(bitmap);
    }

    private static int opacity(float alpha) { return Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f); }

    @RequiresApi(29)
    private static final class Api29 {
        static Paint inversionPaint() {
            Paint paint = new Paint();
            paint.setBlendMode(BlendMode.DIFFERENCE);
            // Use only coverage, including intrinsically colored glyphs such as emoji.
            paint.setColorFilter(new ColorMatrixColorFilter(new float[]{
                    0, 0, 0, 0, 255, 0, 0, 0, 0, 255, 0, 0, 0, 0, 255, 0, 0, 0, 1, 0}));
            return paint;
        }
    }

    @Override public void close() {
        canvas = null;
        if (legacy != null) legacy.close();
    }
}

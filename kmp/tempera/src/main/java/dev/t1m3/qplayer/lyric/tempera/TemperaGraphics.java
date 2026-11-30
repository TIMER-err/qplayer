package dev.t1m3.qplayer.lyric.tempera;

import java.io.IOException;
import java.nio.file.Path;

/** Platform drawing and typography primitives; no shot or timeline policy lives here. */
public interface TemperaGraphics extends AutoCloseable {
    interface Resource extends AutoCloseable {
        @Override void close();
    }

    interface Geometry extends Resource {
        void moveTo(float x, float y);
        void lineTo(float x, float y);
        void closeContour();
        void circle(float x, float y, float radius);
        void finish();
    }

    interface Gradient extends Resource { }

    interface Text extends Resource {
        float width();
        float centeredBaseline();
    }

    interface Image extends Resource {
        int width();
        int height();
    }

    /** Called on the illustration worker; only published images are drawn. */
    interface ImageDecoder {
        Image decode(Path path) throws IOException;
    }

    int save();
    int saveAlpha(float left, float top, float right, float bottom, float alpha);
    /** White coverage inside this isolated layer inverts its backdrop on restore. */
    int saveInversion();
    void restoreToCount(int save);
    void translate(float x, float y);
    void rotate(float degrees);
    void scale(float x, float y);

    Geometry path(boolean evenOdd);
    Gradient linear(float x0, float y0, float x1, float y1, int[] colors, float[] stops);
    void drawPath(Geometry path, int color, float alpha, float stroke, Gradient gradient);
    void drawLines(float[] points, int color, float alpha, float stroke);
    void drawRect(float left, float top, float right, float bottom, int color, float alpha);
    void drawRadial(float width, float height, float cx, float cy, float radius,
                    int[] colors, float[] stops, float alpha);
    void drawImage(Image image, float x, float y, float alpha);

    float measure(int weight, float size, String text);
    Text shape(int weight, float size, String text);
    void drawText(Text text, float x, float baseline, int color, float alpha);
    ImageDecoder imageDecoder();

    @Override void close();
}

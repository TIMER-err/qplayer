package dev.t1m3.qplayer.android.kmp.lyrics;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;

import java.util.ArrayList;

/** API 26–28 have no Difference blend. Invert the active layer through the same coverage mask
 * using software Canvas: SRC_IN takes inverted background pixels only where the text was drawn.
 * Surfaces are reused by nesting depth, then the completed frame is drawn once to Compose. */
final class LegacyTemperaLayers {
    private static final int INVERSION = -1;
    private static final int SAVE = -2;

    private static final class Plane {
        final Bitmap bitmap;
        final Canvas canvas;

        Plane(int width, int height) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.setDensity(Bitmap.DENSITY_NONE);
            canvas = new Canvas(bitmap);
        }
    }

    private static final class Frame {
        int operation;
        int canvasSave;
    }

    private final ArrayList<Plane> planes = new ArrayList<>();
    private final ArrayList<Frame> frames = new ArrayList<>();
    private final Rect clip = new Rect();
    private final Matrix matrix = new Matrix();
    private final Paint alphaPaint = new Paint();
    private final Paint invertThroughMask = new Paint();
    private int frameDepth;
    private int planeDepth;
    private int width;
    private int height;
    private Canvas target;

    LegacyTemperaLayers() {
        invertThroughMask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        invertThroughMask.setColorFilter(new ColorMatrixColorFilter(new float[]{
                -1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0}));
    }

    void begin(Canvas target, int width, int height) {
        this.target = target;
        if (this.width != width || this.height != height) {
            planes.clear();
            this.width = width;
            this.height = height;
        }
        plane(0).bitmap.eraseColor(Color.TRANSPARENT);
    }

    Canvas canvas() { return plane(planeDepth).canvas; }

    int save() {
        int depth = frameDepth;
        Frame frame = push(SAVE);
        frame.canvasSave = canvas().save();
        return depth;
    }

    int saveLayer(float left, float top, float right, float bottom, int alpha) {
        int depth = pushPlane(alpha);
        canvas().clipRect(left, top, right, bottom);
        return depth;
    }

    int saveInversion() { return pushPlane(INVERSION); }

    @SuppressWarnings("deprecation") // Software bitmap Canvas: its current matrix is defined.
    private int pushPlane(int operation) {
        Canvas parent = canvas();
        parent.getMatrix(matrix);
        if (!parent.getClipBounds(clip)) clip.setEmpty();
        int depth = frameDepth;
        Frame frame = push(operation);
        Plane child = plane(++planeDepth);
        child.bitmap.eraseColor(Color.TRANSPARENT);
        frame.canvasSave = child.canvas.save();
        child.canvas.setMatrix(matrix);
        child.canvas.clipRect(clip);
        return depth;
    }

    private Frame push(int operation) {
        if (frameDepth == frames.size()) frames.add(new Frame());
        Frame frame = frames.get(frameDepth++);
        frame.operation = operation;
        return frame;
    }

    private Plane plane(int index) {
        if (index == planes.size()) planes.add(new Plane(width, height));
        return planes.get(index);
    }

    void restoreToCount(int depth) {
        while (frameDepth > depth) {
            Frame frame = frames.get(--frameDepth);
            Plane layer = plane(planeDepth);
            layer.canvas.restoreToCount(frame.canvasSave);
            if (frame.operation == SAVE) continue;
            Plane parent = plane(--planeDepth);
            if (frame.operation == INVERSION) {
                // The layer initially contains the text's alpha. Tint its pixels with the
                // complement of the backdrop without trying to blend a bitmap into itself.
                layer.canvas.drawBitmap(parent.bitmap, 0f, 0f, invertThroughMask);
                alphaPaint.setAlpha(255);
            } else {
                alphaPaint.setAlpha(frame.operation);
            }
            int save = parent.canvas.save();
            parent.canvas.setMatrix(null);
            parent.canvas.drawBitmap(layer.bitmap, 0f, 0f, alphaPaint);
            parent.canvas.restoreToCount(save);
        }
    }

    void finish() {
        restoreToCount(0);
        target.drawBitmap(plane(0).bitmap, 0f, 0f, null);
        target = null;
    }

    void close() {
        // The last root bitmap may still be used by Android's hardware display list.
        planes.clear();
        target = null;
    }
}

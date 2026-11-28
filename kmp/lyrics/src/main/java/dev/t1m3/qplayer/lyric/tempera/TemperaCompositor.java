package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.bridge.PlayerController;
import org.jetbrains.skia.Canvas;
import org.jetbrains.skia.Paint;
import org.jetbrains.skia.Rect;

/**
 * Composites the Tempera page as one fading layer over the current scene.
 *
 * <p>Entry point: {@link #composite}. {@code width}/{@code height} are device pixels
 * and {@code uiScale} maps the page's logical pixels onto them; {@code nowNanos} is
 * the frame time. While the page is not fully opaque, {@code drawUnderlay} first
 * paints what shows through it. The page's controls are the host's: it fades them
 * with {@code PlayerController.temperaOpacity}, which {@link TemperaHostPage#advanceFade}
 * publishes every frame.
 */
public final class TemperaCompositor {
    private TemperaCompositor() { }

    public static void composite(Canvas canvas, TemperaHostPage page, PlayerController controller,
                                 float uiScale, int width, int height, boolean dark, long nowNanos,
                                 Runnable drawUnderlay) {
        if (page.opacity() < 0.999f) drawUnderlay.run();

        float lw = width / uiScale, lh = height / uiScale;
        // The opaque page needs no extra full-window surface.
        try (Paint fadePaint = page.opacity() < 0.999f
                ? new Paint().setAlphaf(page.opacity()) : null) {
            int save = fadePaint == null ? canvas.save()
                    : canvas.saveLayer(Rect.makeWH(width, height), fadePaint);
            try {
                page.render(canvas, controller, uiScale, lw, lh, nowNanos, dark);
            } finally {
                canvas.restoreToCount(save);
            }
        }
    }
}

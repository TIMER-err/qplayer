package dev.t1m3.qplayer.lyric.tempera;

/**
 * Composites the Tempera page as one fading layer over the current scene.
 *
 * <p>Entry point: {@link #composite}. {@code width}/{@code height} are device pixels
 * and {@code uiScale} maps the page's logical pixels onto them; {@code nowNanos} is
 * the frame time. While the page is not fully opaque, {@code drawUnderlay} first
 * paints what shows through it. The host fades its controls with the same
 * {@link TemperaHostPage#opacity()}.
 */
public final class TemperaCompositor {
    private TemperaCompositor() { }

    public static void composite(TemperaGraphics canvas, TemperaHostPage page, TemperaFrame frame,
                                 float uiScale, int width, int height, boolean dark, long nowNanos,
                                 Runnable drawUnderlay) {
        if (page.opacity() < 0.999f) drawUnderlay.run();

        float lw = width / uiScale, lh = height / uiScale;
        // The opaque page needs no extra full-window surface.
        int save = page.opacity() >= 0.999f ? canvas.save()
                : canvas.saveAlpha(0f, 0f, width, height, page.opacity());
        try {
            page.render(canvas, frame, uiScale, lw, lh, nowNanos, dark);
        } finally {
            canvas.restoreToCount(save);
        }
    }
}

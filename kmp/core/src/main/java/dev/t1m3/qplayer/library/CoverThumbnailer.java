package dev.t1m3.qplayer.library;

/**
 * Decode an embedded/sidecar cover once and re-encode downscaled JPEG copies sized
 * for on-screen use. A local library stores multi-megapixel embedded art; without
 * this, every list row that scrolls into view decodes the full image on the render
 * thread (a per-frame hitch), and the retained texture dwarfs its 48px box.
 * The rasterizing itself is the host's {@link CoverScaler}.
 */
final class CoverThumbnailer {

    private static volatile CoverScaler scaler;

    private CoverThumbnailer() {
    }

    static void install(CoverScaler replacement) {
        if (replacement == null) throw new IllegalArgumentException("scaler");
        scaler = replacement;
    }

    /** See {@link CoverScaler#downscale}; null without a scaler, never throws. */
    static byte[][] downscale(byte[] encoded, int... maxEdges) {
        CoverScaler current = scaler;
        if (current == null || encoded == null || encoded.length == 0) return null;
        try {
            return current.downscale(encoded, maxEdges);
        } catch (Throwable t) {
            return null;
        }
    }
}

package dev.t1m3.qplayer.library;

/**
 * Decodes a cover once and re-encodes downscaled JPEG copies for the library cache.
 * The host supplies it with its own image stack (Skiko on desktop, Bitmap on
 * Android). Without one, the library stores the original bytes.
 */
public interface CoverScaler {

    /**
     * Return one JPEG per requested max edge, in the same order. For a source of
     * {@code w x h}, edge {@code e} scales by {@code f = min(1, e / max(w, h))} to
     * {@code max(1, round(w * f)) x max(1, round(h * f))}: never upscales. Use
     * mipmapped or equivalent box filtering so the shrink does not alias. Returns
     * null when the bytes can't be decoded.
     */
    byte[][] downscale(byte[] encoded, int... maxEdges);

    /** Install the process-wide scaler. Call before the library scans. */
    static void install(CoverScaler scaler) {
        CoverThumbnailer.install(scaler);
    }
}

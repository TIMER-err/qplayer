package dev.t1m3.qplayer.bridge;

import dev.t1m3.qplayer.util.Logger;

/**
 * Optional JNI bridge to {@code libqplayer_native.so} (Rust).
 *
 * <p>Falls back cleanly when the native library is absent (for example on desktop
 * JVM unit tests or targets without bundled native binaries).
 */
public final class QPlayerNative {

    private static final boolean AVAILABLE;

    static {
        boolean loaded = false;
        try {
            System.loadLibrary("qplayer_native");
            loaded = true;
            Logger.info("QPlayerNative: loaded libqplayer_native.so");
        } catch (Throwable t) {
            Logger.info("QPlayerNative: native library unavailable ({}), using Java fallback", t.getClass().getSimpleName());
        }
        AVAILABLE = loaded;
    }

    private QPlayerNative() {}

    public static boolean isAvailable() {
        return AVAILABLE;
    }

    public static boolean haloBlur(int[] pixels, int width, int height, float sigma) {
        if (!AVAILABLE || pixels == null || width <= 0 || height <= 0) return false;
        return nativeHaloBlur(pixels, width, height, sigma);
    }

    public static int dominantRgb(int[] pixels) {
        if (!AVAILABLE || pixels == null || pixels.length == 0) return -1;
        return nativeDominantRgb(pixels);
    }

    /** Returns "{weight}\t{family}" or null if unreadable/unavailable. */
    public static String readFontFace(String path) {
        if (!AVAILABLE || path == null || path.isEmpty()) return null;
        return nativeReadFontFace(path);
    }

    public static String extractEmbeddedLyrics(byte[] head) {
        if (!AVAILABLE || head == null || head.length == 0) return null;
        return nativeExtractEmbeddedLyrics(head);
    }

    public static String extractEmbeddedLyricsFd(int fd) {
        if (!AVAILABLE || fd < 0) return null;
        return nativeExtractEmbeddedLyricsFd(fd);
    }

    public static boolean buildAmllMesh(
            double[] cpFlat,
            int width,
            int height,
            int subdivisions,
            float[] positions,
            float[] texCoords
    ) {
        if (!AVAILABLE || cpFlat == null || positions == null || texCoords == null) return false;
        return nativeBuildAmllMesh(cpFlat, width, height, subdivisions, positions, texCoords);
    }

    private static native boolean nativeHaloBlur(int[] pixels, int width, int height, float sigma);

    private static native int nativeDominantRgb(int[] pixels);

    private static native String nativeReadFontFace(String path);

    private static native String nativeExtractEmbeddedLyrics(byte[] head);

    private static native String nativeExtractEmbeddedLyricsFd(int fd);

    private static native boolean nativeBuildAmllMesh(
            double[] cpFlat,
            int width,
            int height,
            int subdivisions,
            float[] positions,
            float[] texCoords
    );
}

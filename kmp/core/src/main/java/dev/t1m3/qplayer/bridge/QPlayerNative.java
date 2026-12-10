package dev.t1m3.qplayer.bridge;

import dev.t1m3.qplayer.util.Logger;

import java.nio.ByteBuffer;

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

    public static byte[] readAudioMetaFd(int fd) {
        if (!AVAILABLE || fd < 0) return null;
        return nativeReadAudioMetaFd(fd);
    }

    public static byte[] readAudioMetaPath(String path) {
        if (!AVAILABLE || path == null || path.isEmpty()) return null;
        return nativeReadAudioMetaPath(path);
    }

    public static byte[] parseYrc(String content) {
        if (!AVAILABLE || content == null) return null;
        return nativeParseYrc(content);
    }

    public static byte[] parseLrc(String content) {
        if (!AVAILABLE || content == null) return null;
        return nativeParseLrc(content);
    }

    public static int[] filterPackedTracks(byte[] haystack, String query) {
        if (!AVAILABLE || haystack == null || query == null) return null;
        return nativeFilterPackedTracks(haystack, query);
    }

    public static long dspCreate() {
        return AVAILABLE ? nativeDspCreate() : 0L;
    }

    public static void dspDestroy(long handle) {
        if (AVAILABLE && handle != 0L) nativeDspDestroy(handle);
    }

    public static void dspConfigure(long handle, int sampleRate, int channels, int preset, int loudnessMb) {
        if (AVAILABLE && handle != 0L) nativeDspConfigure(handle, sampleRate, channels, preset, loudnessMb);
    }

    public static void dspResetFilters(long handle) {
        if (AVAILABLE && handle != 0L) nativeDspResetFilters(handle);
    }

    public static void dspProcessPcm16(long handle, ByteBuffer directBuf, int byteCount) {
        if (AVAILABLE && handle != 0L && directBuf != null && directBuf.isDirect() && byteCount > 0) {
            nativeDspProcessPcm16(handle, directBuf, byteCount);
        }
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

    private static native byte[] nativeReadAudioMetaFd(int fd);

    private static native byte[] nativeReadAudioMetaPath(String path);

    private static native byte[] nativeParseYrc(String content);

    private static native byte[] nativeParseLrc(String content);

    private static native int[] nativeFilterPackedTracks(byte[] haystack, String query);

    private static native long nativeDspCreate();

    private static native void nativeDspDestroy(long handle);

    private static native void nativeDspConfigure(long handle, int sampleRate, int channels, int preset, int loudnessMb);

    private static native void nativeDspResetFilters(long handle);

    private static native void nativeDspProcessPcm16(long handle, ByteBuffer directBuf, int byteCount);
}

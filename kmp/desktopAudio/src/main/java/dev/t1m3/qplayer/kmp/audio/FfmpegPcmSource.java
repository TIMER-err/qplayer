package dev.t1m3.qplayer.kmp.audio;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

/** FFmpeg decoder for a single local file, owned by the desktop audio thread. */
final class FfmpegPcmSource implements PcmSource {
    private long handle;
    private final int sampleRate;
    private final int channels;
    private final long durationMs;

    FfmpegPcmSource(String path) throws IOException {
        Path file;
        try {
            file = Path.of(path).toAbsolutePath();
        } catch (InvalidPathException error) {
            throw new IOException("Invalid local audio path: " + path, error);
        }
        String absolute = file.toString();
        if ((File.separatorChar == '\\' && absolute.startsWith("\\\\")) || !Files.isRegularFile(file)) {
            throw new IOException("Not a local audio file: " + path);
        }
        NativeAudio.ensureFfmpegLoaded();
        long[] info = new long[3];
        // JNI's modified UTF-8 is not a filesystem encoding, especially for non-BMP names.
        handle = nOpen(absolute.getBytes(StandardCharsets.UTF_8), info);
        if (handle == 0) throw ffmpegError("open " + path, (int) info[0]);
        sampleRate = (int) info[0];
        channels = (int) info[1];
        durationMs = info[2];
    }

    @Override public int sampleRate() { return sampleRate; }
    @Override public int channels() { return channels; }
    @Override public long durationMs() { return durationMs; }

    @Override
    public int read(byte[] dst, int off, int len) throws IOException {
        Objects.checkFromIndexSize(off, len, dst.length);
        if (len == 0) return 0;
        int got = nRead(openHandle(), dst, off, len);
        if (got < 0) throw ffmpegError("read local audio", got);
        return got == 0 ? -1 : got;
    }

    @Override
    public long seek(long ms) throws IOException {
        long target = Math.max(0, ms);
        boolean toEnd = durationMs > 0 && target >= durationMs;
        long landed = nSeek(openHandle(), toEnd ? durationMs : target, toEnd);
        if (landed < 0) throw ffmpegError("seek local audio", (int) landed);
        return landed;
    }

    @Override
    public void close() {
        if (handle != 0) {
            long closing = handle;
            handle = 0;
            nClose(closing);
        }
    }

    private long openHandle() throws IOException {
        if (handle == 0) throw new IOException("Local audio decoder is closed");
        return handle;
    }

    private static IOException ffmpegError(String action, int code) {
        return new IOException("FFmpeg could not " + action + ": " + nError(code) + " (" + code + ")");
    }

    private static native long nOpen(byte[] path, long[] info);
    private static native int nRead(long handle, byte[] dst, int off, int len);
    private static native long nSeek(long handle, long ms, boolean toEnd);
    private static native void nClose(long handle);
    private static native String nError(int code);
}

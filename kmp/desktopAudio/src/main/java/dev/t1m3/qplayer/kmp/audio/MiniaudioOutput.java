package dev.t1m3.qplayer.kmp.audio;

/**
 * One miniaudio playback device plus the PCM ring it drains. Owned by a single
 * thread: every method except {@link #playedFrames()} and {@link #queuedFrames()}
 * must be called from it. miniaudio follows default-output changes itself on
 * WASAPI and CoreAudio; PulseAudio moves the stream server-side. {@link #lost()}
 * reports a device that stopped without being asked, which needs {@link #open}.
 */
final class MiniaudioOutput implements AutoCloseable {
    private final long handle;
    private int sampleRate;
    private int channels;
    private boolean opened;

    /** @param nullBackend silent output for tests and headless runs */
    MiniaudioOutput(boolean nullBackend) {
        NativeAudio.ensureLoaded();
        handle = nCreate(nullBackend);
        if (handle == 0) throw new IllegalStateException("miniaudio: no audio backend");
    }

    /**
     * (Re)create the device for {@code sampleRate}/{@code channels} 16-bit PCM
     * with a ring of {@code capacityFrames}. The device starts stopped and empty.
     * @return true on success; on failure the output stays closed
     */
    boolean open(int sampleRate, int channels, int capacityFrames) {
        int result = nOpen(handle, sampleRate, channels, capacityFrames);
        opened = result == 0;
        this.sampleRate = sampleRate;
        this.channels = channels;
        return opened;
    }

    boolean matches(int sampleRate, int channels) {
        return opened && this.sampleRate == sampleRate && this.channels == channels;
    }

    boolean isOpen() { return opened; }

    String describe() { return nDescribe(handle); }

    /** @return frames accepted; fewer than offered when the ring is full */
    int write(byte[] pcm, int offset, int frames) { return nWrite(handle, pcm, offset, frames); }

    int queuedFrames() { return nQueued(handle); }

    int freeFrames() { return nFree(handle); }

    /** Frames the device consumed since the last {@link #open} or {@link #flush}. */
    long playedFrames() { return nPlayed(handle); }

    boolean start() { return nStart(handle) == 0; }

    void stop() { nStop(handle); }

    boolean running() { return nRunning(handle); }

    /** Stop, drop queued PCM and restart the frame clock. */
    void flush() { nFlush(handle); }

    void setVolume(float volume) { nSetVolume(handle, volume); }

    boolean lost() { return !opened || nLost(handle); }

    int reroutes() { return nReroutes(handle); }

    @Override
    public void close() {
        opened = false;
        nClose(handle);
    }

    private static native long nCreate(boolean nullBackend);
    private static native int nOpen(long handle, int sampleRate, int channels, int capacityFrames);
    private static native String nDescribe(long handle);
    private static native int nWrite(long handle, byte[] pcm, int offset, int frames);
    private static native int nQueued(long handle);
    private static native int nFree(long handle);
    private static native long nPlayed(long handle);
    private static native int nStart(long handle);
    private static native void nStop(long handle);
    private static native boolean nRunning(long handle);
    private static native void nFlush(long handle);
    private static native void nSetVolume(long handle, float volume);
    private static native boolean nLost(long handle);
    private static native int nReroutes(long handle);
    private static native void nClose(long handle);
}

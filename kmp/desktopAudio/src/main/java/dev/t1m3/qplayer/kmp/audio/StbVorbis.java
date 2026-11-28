package dev.t1m3.qplayer.kmp.audio;

import java.nio.ByteBuffer;

/**
 * The stb_vorbis calls {@link OggPcmSource} makes, bound in qplayer_audio.c.
 * Input buffers must be direct; positions and lengths are absolute, so callers'
 * buffer cursors are left alone. PCM comes back as interleaved 16-bit LE.
 */
final class StbVorbis {
    static final int NO_ERROR = 0;
    static final int NEED_MORE_DATA = 1;

    static void ensureLoaded() {
        NativeAudio.ensureLoaded();
    }

    /** @param error receives the stb error code at index 0 on failure */
    static native long nOpenMemory(ByteBuffer input, int length, int[] error);

    /** @param result receives bytes consumed at 0 and the stb error code at 1 */
    static native long nOpenPushdata(ByteBuffer input, int position, int length, int[] result);

    static native int nSampleRate(long handle);

    static native int nChannels(long handle);

    static native long nLengthInSamples(long handle);

    /** @return frames decoded into {@code dst}, 0 at end of stream */
    static native int nReadS16(long handle, int channels, byte[] dst, int offset, int maxFrames);

    /**
     * Decode one frame into {@code dst}.
     * @param result receives frames at 0, channels at 1 and the stb error code at 2
     * @return input bytes consumed
     */
    static native int nDecodeFramePushdata(long handle, ByteBuffer input, int position, int length,
                                           byte[] dst, int[] result);

    static native boolean nSeek(long handle, long sample);

    static native void nClose(long handle);

    private StbVorbis() {}
}

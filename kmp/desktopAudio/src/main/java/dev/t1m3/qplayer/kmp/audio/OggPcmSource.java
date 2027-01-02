package dev.t1m3.qplayer.kmp.audio;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Vorbis via stb: seekable local input is read directly into one direct buffer
 * (no whole-file heap array or intermediate copy); progressive input uses
 * pushdata and retains only the incomplete packet. Pushdata seeks replay the
 * source's disk-backed bytes because stb cannot seek a pushdata handle itself.
 */
final class OggPcmSource implements PcmSource {
    /** stb's largest Vorbis block decodes to 4096 frames; two channels of 16-bit PCM. */
    private static final int MAX_FRAME_BYTES = 4096 * 2 * 2;

    private final SeekableByteSource src;
    private final boolean push;
    private long handle;
    private ByteBuffer input;
    private final byte[] transfer = new byte[16 * 1024];
    private final int[] result = new int[3];
    private final int sampleRate;
    private final int channels;
    private final long totalSamples;
    private int inputStart;
    private int inputEnd;
    private boolean inputEof;
    private final byte[] pending;
    private int pendingPos;
    private int pendingEnd;

    private boolean closed;

    OggPcmSource(SeekableByteSource src) throws IOException {
        StbVorbis.ensureLoaded();
        this.src = src;
        push = !(src instanceof FileByteSource);
        try {
            if (push) {
                input = ByteBuffer.allocateDirect(64 * 1024);
                openPush();
            } else {
                long length = src.size();
                if (length <= 0 || length > Integer.MAX_VALUE) throw new IOException("unsupported Vorbis payload size: " + length);
                input = ByteBuffer.allocateDirect((int) length);
                src.seek(0);
                while (input.hasRemaining()) {
                    if (((FileByteSource) src).read(input) < 0) throw new IOException("truncated Vorbis payload");
                }
                input.flip();
                handle = StbVorbis.nOpenMemory(input, input.limit(), result);
                if (handle == 0) throw new IOException("stb_vorbis_open_memory failed: " + result[0]);
            }
            sampleRate = StbVorbis.nSampleRate(handle);
            channels = StbVorbis.nChannels(handle);
            if (channels < 1 || channels > 2) throw new IOException("unsupported ogg channel count: " + channels);
            totalSamples = push ? 0 : StbVorbis.nLengthInSamples(handle);
            pending = new byte[MAX_FRAME_BYTES];
        } catch (IOException | RuntimeException e) {
            if (handle != 0) StbVorbis.nClose(handle);
            handle = 0;
            throw e;
        }
    }

    private boolean appendInput() throws IOException {
        if (inputEof) return false;
        input.position(inputStart).limit(inputEnd);
        input.compact();
        inputEnd -= inputStart;
        inputStart = 0;
        if (inputEnd == input.capacity()) {
            if (input.capacity() > Integer.MAX_VALUE / 2) throw new IOException("Vorbis packet is too large");
            ByteBuffer grown = ByteBuffer.allocateDirect(input.capacity() * 2);
            input.flip();
            grown.put(input);
            input = grown;
        }
        int n = src.read(transfer, 0, Math.min(transfer.length, input.capacity() - inputEnd));
        if (n < 0) { inputEof = true; return false; }
        input.limit(input.capacity()).position(inputEnd);
        input.put(transfer, 0, n);
        inputEnd += n;
        return true;
    }

    private void openPush() throws IOException {
        src.seek(0);
        inputStart = inputEnd = 0;
        inputEof = false;
        while (true) {
            handle = StbVorbis.nOpenPushdata(input, inputStart, inputEnd - inputStart, result);
            if (handle != 0) { inputStart += result[0]; return; }
            if (result[1] != StbVorbis.NEED_MORE_DATA) {
                throw new IOException("stb_vorbis_open_pushdata failed: " + result[1]);
            }
            if (!appendInput()) throw new IOException("truncated Vorbis headers");
        }
    }

    @Override public int sampleRate() { return sampleRate; }
    @Override public int channels() { return channels; }
    @Override public long durationMs() { return totalSamples > 0 ? totalSamples * 1000L / sampleRate : 0; }
    @Override public boolean hasBuffered(int n) {
        int need = Math.max(1, n);
        int inBuf = inputEnd - inputStart;
        return pendingPos < pendingEnd || !push || inputEof
                || inBuf >= need || src.hasBuffered(need - inBuf);
    }

    @Override
    public int read(byte[] dst, int off, int len) throws IOException {
        if (len <= 0) return 0;
        if (!push) {
            int frames = len / (channels * 2);
            if (frames == 0) return 0;
            int got = StbVorbis.nReadS16(handle, channels, dst, off, frames);
            return got == 0 ? -1 : got * channels * 2;
        }
        while (pendingPos >= pendingEnd) if (!decodePushFrame()) return -1;
        int n = Math.min(len, pendingEnd - pendingPos);
        System.arraycopy(pending, pendingPos, dst, off, n);
        pendingPos += n;
        return n;
    }

    private boolean decodePushFrame() throws IOException {
        while (true) {
            int used = StbVorbis.nDecodeFramePushdata(handle, input, inputStart, inputEnd - inputStart, pending, result);
            inputStart += used;
            int error = result[2];
            if (error != StbVorbis.NO_ERROR && error != StbVorbis.NEED_MORE_DATA) {
                throw new IOException("Vorbis decode failed: " + error);
            }
            int frames = result[0];
            if (frames > 0) {
                if (result[1] != channels) throw new IOException("Vorbis channel count changed");
                pendingPos = 0;
                pendingEnd = frames * channels * 2;
                return true;
            }
            if (used == 0 && !appendInput()) return false;
        }
    }

    @Override
    public long seek(long ms) throws IOException {
        long sample = Math.max(0L, ms) * sampleRate / 1000L;
        if (!push) {
            if (totalSamples > 0) sample = Math.min(sample, totalSamples - 1L);
            if (!StbVorbis.nSeek(handle, sample)) throw new IOException("Vorbis seek failed");
            return sample * 1000L / sampleRate;
        }
        StbVorbis.nClose(handle);
        handle = 0;
        pendingPos = pendingEnd = 0;
        openPush();
        long skipped = 0;
        while (skipped < sample && decodePushFrame()) {
            int frames = pendingEnd / (channels * 2);
            int discard = (int) Math.min(sample - skipped, frames);
            pendingPos = discard * channels * 2;
            skipped += discard;
        }
        return skipped * 1000L / sampleRate;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (handle != 0) { StbVorbis.nClose(handle); handle = 0; }
        input = null;
        src.close();
    }
}

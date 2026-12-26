package dev.t1m3.qplayer.kmp.audio;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;

/**
 * A growing disk-cache payload. A non-empty read waits at the pending tail;
 * only a committed payload can return EOF. Handles are short-lived so cache
 * promotion also works on Windows. The timed wait observes external writes
 * without spinning; close wakes it immediately.
 */
final class GrowingFileByteSource implements SeekableByteSource {
    private static final long DEFAULT_MISSING_GRACE_NS = 1_500_000_000L;
    private File file;
    private final File promoted;
    private final long missingGraceNs;
    private boolean complete;
    private boolean closed;
    private long pos;

    GrowingFileByteSource(String path, boolean complete) throws IOException {
        this(path, complete, null, DEFAULT_MISSING_GRACE_NS);
    }

    GrowingFileByteSource(String path, boolean complete, String completePath) throws IOException {
        this(path, complete, completePath, DEFAULT_MISSING_GRACE_NS);
    }

    GrowingFileByteSource(String path, boolean complete, String completePath, long missingGraceNs) throws IOException {
        this.file = new File(path);
        this.promoted = completePath == null ? null : new File(completePath);
        this.complete = complete;
        this.missingGraceNs = Math.max(25_000_000L, missingGraceNs);
        refreshPromotion();
        if (!this.file.isFile()) throw new IOException("missing growing cache: " + path);
    }

    synchronized void markComplete() {
        refreshPromotion();
        complete = true;
        notifyAll();
    }

    private void refreshPromotion() {
        if (promoted != null && promoted.isFile()) {
            file = promoted;
            complete = true;
        }
    }

    @Override
    public synchronized int read(byte[] dst, int off, int len) throws IOException {
        if (len <= 0) return 0;
        long missingSinceNs = 0L;
        while (true) {
            if (closed) throw new InterruptedIOException("growing audio source closed");
            refreshPromotion();
            if (file.isFile()) {
                missingSinceNs = 0L;
                try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
                    long available = raf.length() - pos;
                    if (available > 0) {
                        raf.seek(pos);
                        int n = raf.read(dst, off, (int) Math.min(len, available));
                        if (n > 0) { pos += n; return n; }
                    }
                    if (complete) return -1;
                } catch (FileNotFoundException e) {
                    if (file.isFile()) throw e;
                    // The pending path may have been renamed after isFile().
                    refreshPromotion();
                    if (file.isFile()) continue;
                }
            } else if (!complete) {
                long now = System.nanoTime();
                if (missingSinceNs == 0L) missingSinceNs = now;
                else if (now - missingSinceNs >= missingGraceNs) {
                    throw new IOException("growing audio cache disappeared: " + file);
                }
            }
            if (complete) throw new IOException("completed audio cache is missing: " + file);
            try { wait(25L); }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("interrupted while buffering growing audio");
            }
        }
    }

    @Override public synchronized boolean hasBuffered(int n) {
        refreshPromotion();
        return closed || complete || file.length() - pos >= n;
    }
    @Override public synchronized void seek(long newPos) { pos = Math.max(0L, newPos); }
    @Override public synchronized long position() { return pos; }
    @Override public synchronized long size() {
        refreshPromotion();
        return complete ? file.length() : -1L;
    }
    @Override public synchronized long downloadedBytes() { refreshPromotion(); return file.length(); }
    @Override public synchronized File backingFile() { refreshPromotion(); return file; }
    @Override public synchronized void close() { closed = true; notifyAll(); }
}

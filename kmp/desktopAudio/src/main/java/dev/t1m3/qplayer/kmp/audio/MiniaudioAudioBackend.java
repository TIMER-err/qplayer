package dev.t1m3.qplayer.kmp.audio;

import dev.t1m3.qplayer.audio.AudioBackend;
import dev.t1m3.qplayer.util.Logger;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link AudioBackend} over miniaudio. A single decoder thread owns the output
 * and keeps its PCM ring topped up from a {@link PcmSource}; control methods
 * mutate atomics the loop polls. miniaudio's device thread drains the ring and
 * counts the frames it played, which is the playhead the UI reads off a volatile.
 *
 * <p>miniaudio follows default-output changes on WASAPI and CoreAudio, and
 * PulseAudio moves the stream server-side. A device that disappears is reopened
 * and refilled from the last published position.
 */
public final class MiniaudioAudioBackend implements AudioBackend {

    /** Ring depth and priming in decoder chunks of 16 KiB: 16 primed chunks are
     *  ~1.5 s of 44.1 kHz stereo before a track starts sounding; the full ring of
     *  48 builds ~4.5 s of cushion against a mid-song stall while the download
     *  is ahead. Fine-grained chunks keep seek/pause refill cheap. */
    private static final int RING_CHUNKS = 48;
    private static final int PRIME_CHUNKS = 16;
    private static final int CHUNK_BYTES = 16 * 1024;
    private static final long DEVICE_RETRY_NANOS = 400_000_000L;

    private final AtomicBoolean playing = new AtomicBoolean(false);
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    /** -1 = no seek pending; ≥0 = jump to that ms on the next loop pass. */
    private final AtomicLong seekTargetMs = new AtomicLong(-1L);
    /** Distinguishes rapid replacements even when the same path/URL is replayed. */
    private final AtomicLong sourceRevision = new AtomicLong();
    private final AtomicBoolean simulatedLoss = new AtomicBoolean();
    private final boolean nullOutput;

    private volatile String source;
    private volatile Map<String, String> sourceHeaders = Collections.emptyMap();
    private volatile float volume = 0.8f;
    private volatile Thread audioThread;
    private volatile Runnable onComplete;
    private volatile Runnable onStarted;
    private volatile Runnable onError;
    /** Frozen at play(), guarded by this, not replaced by setters for a later request. */
    private Runnable requestOnComplete;
    private Runnable requestOnStarted;
    private Runnable requestOnError;
    /** Guarded by this; a prepared decoder and its queued PCM survive an ordinary pause. */
    private boolean decoderReady;
    private volatile long positionMs = 0L;
    private volatile long durationMs = 0L;
    /** Published before decoder construction; controls cancel IO, never native decoders. */
    private volatile SeekableByteSource activeBytes;
    private volatile SeekableByteSource liveBytesInUse;

    // Output + current-track format. Audio-thread only.
    private MiniaudioOutput output;
    private int sampleRate = 44100;
    private int channels = 2;
    private boolean outputLost;
    private boolean outputNeedsReprime;
    private long nextReopenNanos;
    /** One reopen-failure warning per outage; cleared by the next successful reopen. */
    private boolean reopenFailureLogged;
    private int seenReroutes;
    private final byte[] stagingChunk = new byte[CHUNK_BYTES];
    private long seekBaseMs = 0L;
    private volatile String cachePendingPath;
    private volatile String cacheCompletePath;

    public MiniaudioAudioBackend() {
        this(false);
    }

    /** @param nullOutput play into miniaudio's silent null device (tests) */
    MiniaudioAudioBackend(boolean nullOutput) {
        this.nullOutput = nullOutput;
    }

    @Override
    public void play(String src, long startMs) {
        play(src, Collections.emptyMap(), startMs);
    }

    @Override
    public synchronized void play(String src, Map<String, String> headers, long startMs) {
        if (src == null || src.isEmpty()) return;
        long target = Math.max(0L, startMs);
        this.source = src;
        this.sourceHeaders = headers == null || headers.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        // Drop a previous remote track's cache binding before the audio thread can
        // see the new source; a stale binding would switch a local file to it.
        // bindGrowingCache() re-applies a real binding right after play().
        this.cachePendingPath = null;
        this.cacheCompletePath = null;
        requestOnComplete = onComplete;
        requestOnStarted = onStarted;
        requestOnError = onError;
        decoderReady = false;
        sourceRevision.incrementAndGet();
        cancelReads();
        // Publish the new track's baseline synchronously, so media sessions never
        // see the old track's final position while the new one opens.
        seekTargetMs.set(target);
        positionMs = target;
        playing.set(true);
        ensureAudioThread();
    }

    @Override
    public synchronized void pause() {
        playing.set(false);
        // Only an unfinished open needs cancellation. Reopening a prepared source on
        // resume discards queued PCM, repeats decoder seeking and restarts onStarted.
        if (!decoderReady) {
            sourceRevision.incrementAndGet();
            seekTargetMs.set(positionMs);
            cancelReads();
        }
    }

    @Override
    public synchronized void resume() {
        if (source != null) playing.set(true);
    }

    @Override
    public boolean isPlaying() {
        return playing.get();
    }

    @Override
    public void seek(long ms) {
        long target = Math.max(0L, ms);
        seekTargetMs.set(target);
        positionMs = target;
    }

    @Override
    public long position() {
        return positionMs;
    }

    @Override
    public long duration() {
        return durationMs;
    }

    @Override
    public void setVolume(float v) {
        volume = Math.max(0f, Math.min(1f, v));
    }

    @Override
    public void setOnComplete(Runnable callback) {
        this.onComplete = callback;
    }

    @Override
    public void setOnStarted(Runnable callback) {
        this.onStarted = callback;
    }

    @Override
    public void setOnError(Runnable callback) {
        this.onError = callback;
    }

    @Override
    public void bindGrowingCache(String pendingPath, String completePath, long durationMs) {
        this.cachePendingPath = pendingPath;
        this.cacheCompletePath = completePath;
    }

    @Override
    public synchronized void release() {
        shuttingDown.set(true);
        playing.set(false);
        sourceRevision.incrementAndGet();
        cancelReads();
        Thread t = audioThread;
        if (t != null) t.interrupt();
    }

    /** Behave as if the output device disappeared; the loop reopens it. */
    void simulateOutputLoss() {
        simulatedLoss.set(true);
    }

    private void cancelReads() {
        SeekableByteSource active = activeBytes;
        SeekableByteSource live = liveBytesInUse;
        if (active != null) active.close();
        if (live != null && live != active) live.close();
    }

    private synchronized void activateBytes(SeekableByteSource bytes, long revision) throws IOException {
        if (shuttingDown.get() || revision != sourceRevision.get() || (!playing.get() && !decoderReady)) {
            bytes.close();
            throw new java.io.InterruptedIOException("audio request cancelled");
        }
        activeBytes = bytes;
    }

    private void ensureAudioThread() {
        if (audioThread != null && audioThread.isAlive()) return;
        Thread t = new Thread(this::audioLoop, "qplayer-audio");
        t.setDaemon(true);
        audioThread = t;
        t.start();
    }

    private void audioLoop() {
        try {
            output = new MiniaudioOutput(nullOutput);
        } catch (Throwable e) {
            Logger.exception(e);
            return;
        }
        try {
            while (!shuttingDown.get()) {
                // After a decoder failure, do not silently reopen the same source at 0
                // while paused. Wait for the controller's error handler to request a
                // retry (play() publishes a seek target) or for normal playback state.
                if (!followOutput() || !playing.get()) {
                    try {
                        Thread.sleep(60L);
                    } catch (InterruptedException e) {
                        break;
                    }
                    continue;
                }
                boolean reachedEnd = false;
                long attemptRevision;
                Runnable attemptComplete;
                Runnable attemptStarted;
                Runnable attemptError;
                synchronized (this) {
                    attemptRevision = sourceRevision.get();
                    attemptComplete = requestOnComplete;
                    attemptStarted = requestOnStarted;
                    attemptError = requestOnError;
                }
                try {
                    reachedEnd = playCurrentSource(attemptRevision, attemptStarted);
                } catch (InterruptedException e) {
                    // Shutdown interrupts this thread mid-sleep; that is the way out.
                    Thread.currentThread().interrupt();
                    break;
                } catch (Throwable e) {
                    synchronized (this) {
                        if (shuttingDown.get() || attemptRevision != sourceRevision.get()) continue;
                        playing.set(false);
                    }
                    Logger.exception(e);
                    if (attemptError != null) attemptError.run();
                }
                if (reachedEnd) {
                    synchronized (this) {
                        if (attemptRevision != sourceRevision.get() || !playing.get()) continue;
                        playing.set(false);
                    }
                    if (attemptComplete != null) attemptComplete.run();
                }
            }
        } finally {
            output.close();
        }
    }

    /** Play {@link #source} until it ends, the source changes, or shutdown.
     *  @return true only on a natural end-of-track (so the loop fires onComplete). */
    private boolean playCurrentSource(long expectedRevision, Runnable startedCallback) throws Exception {
        long openRevision;
        String openSrc;
        Map<String, String> openHeaders;
        long startMs;
        synchronized (this) {
            openRevision = sourceRevision.get();
            openSrc = source;
            openHeaders = sourceHeaders;
            if (openRevision != expectedRevision || openSrc == null || !playing.get()) return false;
            startMs = Math.max(0L, seekTargetMs.getAndSet(-1L));
        }
        boolean remote = openSrc.startsWith("http://") || openSrc.startsWith("https://");
        long tOpen0 = System.currentTimeMillis();
        final SeekableByteSource liveBytes;
        PcmSource pcm;
        if (remote) {
            liveBytes = SeekableByteSource.open(openSrc, openHeaders);
            try {
                activateBytes(liveBytes, openRevision);
                liveBytesInUse = liveBytes;
                pcm = PcmSource.decode(new UnclosedByteSource(liveBytes));
            } catch (IOException | RuntimeException e) {
                liveBytes.close();
                throw e;
            }
        } else {
            liveBytes = null;
            pcm = new FfmpegPcmSource(openSrc);
        }
        Logger.info("audio: timing PcmSource.open() {}ms", System.currentTimeMillis() - tOpen0);
        feedLive = liveBytes;
        feedCache = null;
        feedMode = remote ? 0 : 1;
        feedLastCheckMs = 0L;
        feedLastSwitchMs = 0L;
        feedRevision = openRevision;
        try {
            if (!remote && openRevision != sourceRevision.get()) return false;
            sampleRate = pcm.sampleRate();
            channels = Math.max(1, Math.min(2, pcm.channels()));
            durationMs = pcm.durationMs();
            ensureOutput();

            seekBaseMs = startMs > 0 ? pcm.seek(startMs) : 0L;
            long tPrime0 = System.currentTimeMillis();
            boolean primed = primeFromCurrent(pcm);
            Logger.info("audio: timing primeFromCurrent {}ms, total open-to-play {}ms",
                    System.currentTimeMillis() - tPrime0, System.currentTimeMillis() - tOpen0);
            boolean draining = !primed;
            boolean startPending = true;
            boolean started = false;
            // Opening/priming can take long enough for play() to replace the request.
            // Do not announce or start the stale decoder; in particular, its
            // onStarted must not cancel the new track's volume transition.
            synchronized (this) {
                if (openRevision != sourceRevision.get()) return false;
                decoderReady = true;
            }

            while (!shuttingDown.get()) {
                // A different track requested → bail so the loop reopens it.
                if (openRevision != sourceRevision.get()) return false;
                if (!followOutput()) {
                    Thread.sleep(60L);
                    continue;
                }

                long seek = seekTargetMs.getAndSet(-1L);
                if (seek >= 0L || outputNeedsReprime) {
                    // A reopened device starts empty; resume from the last published position.
                    seekBaseMs = pcm.seek(seek >= 0L ? seek : positionMs);
                    draining = !primeFromCurrent(pcm);
                    outputNeedsReprime = false;
                    startPending = true;
                }

                output.setVolume(volume);

                if (!playing.get()) {
                    if (output.running()) output.stop();
                    publishPosition(openRevision);
                    Thread.sleep(20L);
                    continue;
                }
                if ((startPending || !output.running()) && output.queuedFrames() > 0) {
                    if (!output.start()) {
                        markOutputLost("could not start");
                        continue;
                    }
                    startPending = false;
                    if (!started) {
                        started = true;
                        if (startedCallback != null) startedCallback.run();
                    }
                }

                if (!draining) {
                    try {
                        draining = !fillRing(pcm);
                    } catch (IOException cacheReadError) {
                        if (feedMode == 1 && feedLive != null && !shuttingDown.get()) {
                            Logger.warn("audio: cache read failed ({}), falling back to live stream",
                                    cacheReadError.getMessage());
                            pcm = fallbackToLive(pcm, System.currentTimeMillis());
                            draining = false;
                        } else {
                            throw cacheReadError;
                        }
                    }
                }

                int queuedFrames = output.queuedFrames();
                if (!draining) {
                    PcmSource switched = maybeSwitchFeed(pcm, queuedFrames / framesPerChunk());
                    if (switched != pcm) {
                        pcm = switched;
                        draining = false;
                    }
                }
                if (draining && queuedFrames == 0) {
                    publishPosition(openRevision);
                    return true; // natural end of track
                }

                publishPosition(openRevision);
                Thread.sleep(8L);
            }
            return false;
        } finally {
            synchronized (this) {
                if (openRevision == sourceRevision.get()) decoderReady = false;
            }
            if (output.isOpen()) output.flush();
            try { pcm.close(); } catch (Throwable ignored) { }
            if (feedCache != null) {
                try { feedCache.close(); } catch (Throwable ignored) { }
                feedCache = null;
            }
            if (liveBytes != null) liveBytes.close();
            feedLive = null;
            activeBytes = null;
            liveBytesInUse = null;
        }
    }

    private static final long FEED_CHECK_MS = 400L;
    private static final long FEED_COOLDOWN_MS = 2_000L;
    private static final long CACHE_AHEAD_BYTES = 64L * 1024L;
    private SeekableByteSource feedLive;
    private GrowingFileByteSource feedCache;
    private int feedMode; // 0 live, 1 cache
    private long feedLastCheckMs;
    private long feedLastSwitchMs;
    private long feedRevision;

    /** @param queuedChunks decoded chunks still waiting in the ring */
    private PcmSource maybeSwitchFeed(PcmSource pcm, int queuedChunks) throws Exception {
        // Feed switching only makes sense for a remote stream shadowed by a
        // background cache download; a local file has nothing to switch to.
        if (feedLive == null || !(feedLive instanceof HttpByteSource)) return pcm;
        long now = System.currentTimeMillis();
        if (now - feedLastCheckMs < FEED_CHECK_MS) return pcm;
        feedLastCheckMs = now;
        if (now - feedLastSwitchMs < FEED_COOLDOWN_MS) return pcm;

        String completePath = cacheCompletePath;
        String pendingPath = cachePendingPath;
        java.io.File complete = completePath == null ? null : new java.io.File(completePath);
        boolean completeReady = complete != null && complete.isFile() && complete.length() > 0;
        long cacheLen = 0L;
        if (completeReady && complete != null) cacheLen = complete.length();
        else if (pendingPath != null) {
            java.io.File pending = new java.io.File(pendingPath);
            if (pending.isFile()) cacheLen = pending.length();
        }
        long liveDl = feedLive.downloadedBytes();
        boolean starving = queuedChunks <= 3;

        if (!completeReady && pcm instanceof FlacPcmSource) {
            return pcm;
        }
        if (completeReady && feedMode != 1 && starving && !pcm.hasBuffered(CHUNK_BYTES / 4)) {
            return switchToCache(pcm, completePath, true, now, "complete cache");
        }
        if (feedMode == 1 && completeReady && feedCache != null) {
            feedCache.markComplete();
            return pcm;
        }
        if (feedMode == 0 && starving && !pcm.hasBuffered(CHUNK_BYTES / 4)
                && cacheLen > liveDl + CACHE_AHEAD_BYTES) {
            String path = completeReady ? completePath : pendingPath;
            if (path != null && new java.io.File(path).isFile()) {
                return switchToCache(pcm, path, completeReady, now,
                        "live stalled, cache ahead " + cacheLen + " vs " + liveDl);
            }
        }
        if (feedMode == 1 && !completeReady && liveDl > cacheLen + CACHE_AHEAD_BYTES) {
            Logger.info("audio: live recovered, switching back from cache");
            return fallbackToLive(pcm, now);
        }
        return pcm;
    }

    private PcmSource fallbackToLive(PcmSource pcm, long now) throws Exception {
        try {
            pcm.close();
        } catch (Throwable ignored) {
        }
        if (feedCache != null) {
            try {
                feedCache.close();
            } catch (Throwable ignored) {
            }
            feedCache = null;
        }
        activateBytes(feedLive, feedRevision);
        PcmSource next = PcmSource.decode(new UnclosedByteSource(feedLive));
        try {
            retune(pcm, next, positionMs);
        } catch (Throwable error) {
            next.close();
            throw error;
        }
        feedMode = 0;
        feedLastSwitchMs = now;
        return next;
    }

    private PcmSource switchToCache(PcmSource pcm, String path, boolean complete,
                                    long now, String reason) throws Exception {
        Logger.info("audio: switching to {} ({})", path, reason);
        GrowingFileByteSource nextCache = null;
        PcmSource next;
        try {
            nextCache = new GrowingFileByteSource(path, complete, cacheCompletePath);
            next = PcmSource.decode(nextCache);
        } catch (Throwable openError) {
            if (nextCache != null) {
                try {
                    nextCache.close();
                } catch (Throwable ignored) {
                }
            }
            Logger.warn("audio: cache switch skipped, keeping live stream ({})", openError.getMessage());
            feedLastSwitchMs = now;
            return pcm;
        }
        try {
            pcm.close();
        } catch (Throwable ignored) {
        }
        if (feedCache != null) {
            try {
                feedCache.close();
            } catch (Throwable ignored) {
            }
            feedCache = null;
        }
        feedCache = nextCache;
        activateBytes(feedCache, feedRevision);
        try {
            retune(pcm, next, positionMs);
        } catch (Throwable error) {
            next.close();
            throw error;
        }
        feedMode = 1;
        feedLastSwitchMs = now;
        return next;
    }

    private void retune(PcmSource previous, PcmSource pcm, long posMs) throws Exception {
        if (previous instanceof Mp3PcmSource oldMp3 && pcm instanceof Mp3PcmSource newMp3) {
            newMp3.reuseSeekIndex(oldMp3);
        }
        sampleRate = pcm.sampleRate();
        channels = Math.max(1, Math.min(2, pcm.channels()));
        long reported = pcm.durationMs();
        if (reported > 0) durationMs = reported;
        ensureOutput();
        seekBaseMs = posMs > 0 ? pcm.seek(posMs) : 0L;
        boolean primed = primeFromCurrent(pcm);
        if (playing.get() && primed && output.queuedFrames() > 0 && !output.start()) {
            markOutputLost("could not start");
        }
    }

    private int framesPerChunk() {
        int frameBytes = channels * 2;
        return CHUNK_BYTES / frameBytes;
    }

    /** Open the device for the current format unless it already matches. */
    private void ensureOutput() {
        if (outputLost || output.matches(sampleRate, channels)) return;
        if (output.open(sampleRate, channels, RING_CHUNKS * framesPerChunk())) {
            seenReroutes = output.reroutes();
            Logger.info("audio: opened output {} ({} Hz, {} ch)", output.describe(), sampleRate, channels);
        } else {
            markOutputLost("could not open");
        }
    }

    /**
     * Notice a lost device and reopen it at most every {@link #DEVICE_RETRY_NANOS}.
     * @return false while the output is unusable; the caller holds position
     */
    private boolean followOutput() {
        if (simulatedLoss.getAndSet(false)) markOutputLost("simulated loss");
        if (output.isOpen() && output.lost()) markOutputLost("device stopped");
        if (output.isOpen()) {
            int reroutes = output.reroutes();
            if (reroutes != seenReroutes) {
                seenReroutes = reroutes;
                Logger.info("audio: output rerouted to {} (position {} ms)", output.describe(), positionMs);
            }
        }
        if (!outputLost) return true;
        long now = System.nanoTime();
        if (now - nextReopenNanos < 0) return false;
        if (!output.open(sampleRate, channels, RING_CHUNKS * framesPerChunk())) {
            nextReopenNanos = now + DEVICE_RETRY_NANOS;
            if (!reopenFailureLogged) {
                reopenFailureLogged = true;
                Logger.warn("audio: could not reopen output; retrying");
            }
            return false;
        }
        outputLost = false;
        reopenFailureLogged = false;
        seenReroutes = output.reroutes();
        Logger.info("audio: reopened output {} (position {} ms)", output.describe(), positionMs);
        return true;
    }

    private void markOutputLost(String reason) {
        outputNeedsReprime = true;
        if (outputLost) return;
        outputLost = true;
        nextReopenNanos = System.nanoTime();
        Logger.warn("audio: output unavailable ({}); holding playback position {} ms", reason, positionMs);
    }

    /** Flush the ring and prime it. @return false only after a real EOF;
     *  an empty, temporarily starved ring remains eligible for refill. */
    private boolean primeFromCurrent(PcmSource pcm) throws Exception {
        output.flush();
        for (int chunk = 0; chunk < PRIME_CHUNKS; chunk++) {
            int frames = decodeChunk(pcm);
            if (frames < 0) return true;
            if (frames == 0) return false;
        }
        return true;
    }

    /** @return false when the decoder hit a real EOF. */
    private boolean fillRing(PcmSource pcm) throws Exception {
        while (true) {
            int frames = decodeChunk(pcm);
            if (frames < 0) return true;
            if (frames == 0) return false;
        }
    }

    /** Decode one chunk of PCM into the ring.
     *  @return frame count, 0 at EOF, or -1 when the ring is full or the remote
     *  download has not caught up yet (caller must retry, not treat as end of track). */
    private int decodeChunk(PcmSource pcm) throws Exception {
        int frameBytes = channels * 2;
        int want = CHUNK_BYTES - (CHUNK_BYTES % frameBytes);
        if (output.freeFrames() < want / frameBytes) return -1;
        int bufferedBytes = Math.max(frameBytes, want / 4);
        int got = 0;
        boolean eof = false;
        while (got < want) {
            if (!pcm.hasBuffered(bufferedBytes)) break;
            int r = pcm.read(stagingChunk, got, want - got);
            if (r < 0) { eof = true; break; }
            if (r == 0) break;
            got += r;
        }
        got -= got % frameBytes;
        if (got <= 0) return eof ? 0 : -1;
        return output.write(stagingChunk, 0, got / frameBytes);
    }

    private void publishPosition(long expectedRevision) {
        // A play/seek request can arrive between this loop's source check and its
        // position publication. Do not overwrite the synchronous new baseline
        // with samples belonging to the previous source/seek epoch.
        if (expectedRevision != sourceRevision.get() || seekTargetMs.get() >= 0L || outputLost) return;
        positionMs = seekBaseMs + output.playedFrames() * 1000L / sampleRate;
    }
}

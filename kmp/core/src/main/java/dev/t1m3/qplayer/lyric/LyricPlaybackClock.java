package dev.t1m3.qplayer.lyric;

/** Immutable render clock. Backend jitter changes its speed, never its phase. */
public record LyricPlaybackClock(double anchorMs, long sampledAtNanos, double rate) {
    private static final double CORRECTION_MS = 300.0;
    private static final double MAX_SLEW = 0.12;

    public LyricPlaybackClock() {
        this(0.0, 0L, 0.0);
    }

    public long positionAt(long nowNanos) {
        return (long) precisePositionAt(nowNanos);
    }

    public LyricPlaybackClock sample(long positionMs, long nowNanos, boolean playing, boolean discontinuity) {
        return sample(positionMs, nowNanos, playing, discontinuity, 1.0);
    }

    public LyricPlaybackClock sample(
            long positionMs, long nowNanos, boolean playing, boolean discontinuity, double speed) {
        double baseSpeed = speed > 0.0 ? speed : 1.0;
        if (discontinuity) return new LyricPlaybackClock(positionMs, nowNanos, playing ? baseSpeed : 0.0);
        double predicted = precisePositionAt(nowNanos);
        if (!playing) return new LyricPlaybackClock(Math.max(predicted, positionMs), nowNanos, 0.0);
        double correction = (positionMs - predicted) / CORRECTION_MS;
        return new LyricPlaybackClock(predicted, nowNanos,
                baseSpeed * (1.0 + Math.max(-MAX_SLEW, Math.min(MAX_SLEW, correction))));
    }

    private double precisePositionAt(long nowNanos) {
        return anchorMs + Math.max(0L, nowNanos - sampledAtNanos) * (rate / 1_000_000.0);
    }
}

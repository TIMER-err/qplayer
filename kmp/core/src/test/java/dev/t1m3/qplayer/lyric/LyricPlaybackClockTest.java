package dev.t1m3.qplayer.lyric;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LyricPlaybackClockTest {
    private static final long MS = 1_000_000L;

    @Test
    public void jitterChangesSpeedWithoutJumpingOrReversingTheSweep() {
        LyricPlaybackClock clock = new LyricPlaybackClock().sample(1_000L, 1_000 * MS, true, true);
        long[] delayedSamples = {1_050, 1_228, 1_274, 1_411, 1_460};
        for (int i = 0; i < delayedSamples.length; i++) {
            long now = (1_100 + i * 100L) * MS;
            long before = clock.positionAt(now);
            clock = clock.sample(delayedSamples[i], now, true, false);
            assertEquals(before, clock.positionAt(now));
            assertTrue(clock.positionAt(now + 16 * MS) > before);
        }
        assertTrue(Math.abs(clock.positionAt(1_500 * MS) - 1_500L) < 25L);
    }

    @Test
    public void pauseStaysStillButASeekCanMoveBackImmediately() {
        LyricPlaybackClock running = new LyricPlaybackClock().sample(5_000L, 500 * MS, true, true);
        LyricPlaybackClock paused = running.sample(5_078L, 600 * MS, false, false);
        assertEquals(5_100L, paused.positionAt(1_000 * MS));
        LyricPlaybackClock seek = paused.sample(2_000L, 1_100 * MS, false, true);
        assertEquals(2_000L, seek.positionAt(1_100 * MS));
        assertEquals(2_000L, seek.positionAt(2_000 * MS));
    }
}

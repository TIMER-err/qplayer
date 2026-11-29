package dev.t1m3.qplayer.lyric.tempera;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;

public class TemperaFadeTest {
    @Test public void closeSettlesWithoutPlaybackAndReopenDoesNotCountIdleTime() {
        var page = new TemperaHostPage();
        frame(page, true, 10);
        frame(page, true, 260);
        assertEquals(1f, page.opacity(), 0.0001f);

        frame(page, false, 385);
        assertEquals(0.5f, page.opacity(), 0.0001f);
        frame(page, false, 510);
        assertEquals(0f, page.opacity(), 0.0001f);

        frame(page, true, 5000);
        assertEquals(0f, page.opacity(), 0.0001f);
        frame(page, true, 5125);
        assertEquals(0.5f, page.opacity(), 0.0001f);
    }

    private static void frame(TemperaHostPage page, boolean open, long millis) {
        page.advanceFade(open, TimeUnit.MILLISECONDS.toNanos(millis));
    }
}

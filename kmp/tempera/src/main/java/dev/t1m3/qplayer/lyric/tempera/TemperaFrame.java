package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.bridge.PlayerController;
import dev.t1m3.qplayer.lyric.LyricConfig;
import dev.t1m3.qplayer.lyric.LyricLine;

import java.util.List;

/** One owner-thread snapshot. Parsed lyrics are published by replacement and never edited in place. */
public record TemperaFrame(List<LyricLine> lyrics, String coverSeed, String title, String artist,
                           long positionMs, long durationMs, int offsetMs, boolean running,
                           long playbackRevision, long seekRevision) {
    public static final TemperaFrame EMPTY = new TemperaFrame(null, "", "", "", 0, 0, 0, false, 0, 0);

    /** Read only on the controller owner thread under ControllerLock. */
    public static TemperaFrame capture(PlayerController controller) {
        if (controller == null) return EMPTY;
        Long duration = controller.durationMs.peek();
        return new TemperaFrame(controller.lyrics.peek(), text(controller.coverSeed.peek()),
                text(controller.title.peek()), text(controller.artist.peek()), controller.lyricClockPosition(),
                duration == null ? 0L : duration, LyricConfig.instance.offsetMs.getValue(),
                controller.isLyricClockRunning(), controller.playbackRevision(), controller.seekRevision());
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}

package dev.t1m3.qplayer.lyric;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Decodes packed lyric line blobs emitted by {@code qplayer_native}. */
final class LyricLinesCodec {
    private LyricLinesCodec() {}

    static List<LyricLine> decode(byte[] blob) {
        if (blob == null || blob.length < 4) return Collections.emptyList();
        ByteBuffer buf = ByteBuffer.wrap(blob).order(ByteOrder.BIG_ENDIAN);
        int lineCount = buf.getInt();
        List<LyricLine> out = new ArrayList<>(Math.max(0, lineCount));
        for (int i = 0; i < lineCount; i++) {
            int ch = buf.get() & 0xff;
            int sylCount = buf.getInt();
            LyricLine line = new LyricLine();
            line.vocalChannel = ch == 1 ? LyricLine.VocalChannel.BACKGROUND : LyricLine.VocalChannel.MAIN;
            for (int j = 0; j < sylCount; j++) {
                long startMs = buf.getLong();
                long durMs = buf.getLong();
                int len = buf.getInt();
                int pos = buf.position();
                String text = new String(blob, pos, len, StandardCharsets.UTF_8);
                buf.position(pos + len);
                line.syllables.add(new Syllable(text, startMs, durMs));
            }
            out.add(line);
        }
        return out;
    }
}

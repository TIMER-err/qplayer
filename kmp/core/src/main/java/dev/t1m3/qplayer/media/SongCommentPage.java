package dev.t1m3.qplayer.media;

import java.util.ArrayList;
import java.util.List;

/** Cursor-paginated song comment response from a source plugin. */
public final class SongCommentPage {
    public List<SongComment> items = new ArrayList<>();
    public String nextCursor = "";
    public long totalCount = -1L;
    public boolean supportsLatest = true;
}

package dev.t1m3.qplayer.media;

import java.util.ArrayList;
import java.util.List;

/** A single user comment on a song, supplied by a source plugin. */
public final class SongComment {
    public String id = "";
    public String author = "";
    public String avatarUrl = "";
    public String content = "";
    public String timeText = "";
    public long timeMs = 0L;
    public long likeCount = 0L;
    public boolean liked = false;
    public String ipLocation = "";
    public String replyToAuthor = "";
    public String replyToContent = "";
    public long replyCount = 0L;
    /** Optional inline preview replies (depth capped at 1 by the plugin parser). */
    public final List<SongComment> replies = new ArrayList<>();
    public final List<String> images = new ArrayList<>();
}

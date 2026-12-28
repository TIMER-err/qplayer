package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** Immutable text and timing for one displayed lyric line. */
data class LyricRow(
    val startMs: Long,
    val text: String,
    val translation: String,
    val endMs: Long = startMs,
    val romaji: String = "",
    val syllables: List<LyricSyllable> = emptyList(),
    val channel: LyricVocalChannel = LyricVocalChannel.MAIN,
    /** False for line-only LRC, including synthesized linear timing. */
    val timed: Boolean = false,
)

data class LyricSyllable(val text: String, val startMs: Long, val durationMs: Long)

enum class LyricVocalChannel {
    MAIN, BACKGROUND, DUET_LEFT, DUET_RIGHT, BACKGROUND_LEFT, BACKGROUND_RIGHT;

    val background: Boolean
        get() = this == BACKGROUND || this == BACKGROUND_LEFT || this == BACKGROUND_RIGHT
}

data class SongCommentItem(
    val id: String = "",
    val author: String = "",
    val avatarUrl: String = "",
    val content: String = "",
    val timeText: String = "",
    val likeCount: Long = 0L,
    val liked: Boolean = false,
    val ipLocation: String = "",
    val replyToAuthor: String = "",
    val replyToContent: String = "",
    val replyCount: Long = 0L,
    val replies: List<SongCommentItem> = emptyList(),
    val images: List<String> = emptyList(),
)

data class SongCommentRepliesState(
    val items: List<SongCommentItem> = emptyList(),
    val totalCount: Long = -1L,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String = "",
)

/**
 * Lyric page and Tempera state.
 *
 * The per-frame values the old host published into the controller (`lyricSlide`,
 * `lyricProgress`, `lyricFullWidth`) are not here: the lyric scene writes them to the
 * UI-side `LyricMotion` every frame instead.
 *
 * @property lyricsOpen the lyric page is open (`lyricsOpen`; the UI sets it with [LyricsBridge.setLyricsOpen]).
 * @property lyrics the current track's lines (`lyrics`).
 * @property lyricIndex index into [lyrics] of the line being sung, or -1 (`lyricIndex`).
 * @property lyricsCoverOnly the track has no lyrics, so the page shows only the cover (`lyricsCoverOnly`).
 * @property coverModeManual the user switched the page to cover mode (`coverModeManual`).
 * @property lyricOffsetMs the current track's lyric offset (`lyricOffsetMs`).
 * @property lyricOffsetPanelOpen the offset panel is open (`lyricOffsetPanelOpen`).
 * @property temperaOpen the Tempera layer is open (`temperaOpen`).
 */
data class LyricsState(
    val lyricsOpen: Boolean = false,
    val lyrics: List<LyricRow> = emptyList(),
    val lyricIndex: Int = -1,
    val lyricsCoverOnly: Boolean = true,
    val coverModeManual: Boolean = false,
    val lyricOffsetMs: Int = 0,
    val lyricOffsetPanelOpen: Boolean = false,
    val temperaOpen: Boolean = false,
    val songCommentsSupported: Boolean = false,
    val songCommentRepliesSupported: Boolean = false,
    val songCommentsPanelOpen: Boolean = false,
    val songCommentsLoading: Boolean = false,
    val songCommentsLoadingMore: Boolean = false,
    val songCommentsError: String = "",
    val songCommentsSort: String = "hot",
    val songCommentsSupportsLatest: Boolean = true,
    val songCommentsTotal: Long = -1L,
    val songCommentsHasMore: Boolean = false,
    val songComments: List<SongCommentItem> = emptyList(),
    val songCommentReplies: Map<String, SongCommentRepliesState> = emptyMap(),
)

interface LyricsBridge {
    val state: StateFlow<LyricsState>

    fun setLyricsOpen(open: Boolean)
    fun setTemperaOpen(open: Boolean)
    fun setLyricOffsetPanelOpen(open: Boolean)
    fun setLyricOffset(valueMs: Int)
    fun resetLyricOffset()

    /** The page's manual lyrics/cover switch. */
    fun setCoverMode(on: Boolean)

    /** Opens the current track's artist (the lyric page artist link). */
    fun openPlayingArtist()

    /** Opens the current track's album (the lyric page title link). */
    fun openPlayingAlbum()

    fun setSongCommentsPanelOpen(open: Boolean)
    fun setSongCommentsSort(sort: String)
    fun reloadSongComments()
    fun loadMoreSongComments()
    fun loadSongCommentReplies(commentId: String, append: Boolean = false) {}
    /** Resolve a comment/reply avatar strictly through the owning song provider's resource boundary. */
    suspend fun resolveCommentAvatar(mediaId: String, avatarUrl: String): String = ""
}

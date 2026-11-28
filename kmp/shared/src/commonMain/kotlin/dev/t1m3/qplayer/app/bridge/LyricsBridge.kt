package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** One lyric line as the Compose lyric list shows it (`LyricLine.startMs()/text()/translation`). */
data class LyricRow(
    val startMs: Long,
    val text: String,
    val translation: String,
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
 * @property temperaOpacity Tempera fade 0..1, sampled per pump from `temperaOpacity` (published by
 *   the desktop Tempera compositor).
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
    val temperaOpacity: Double = 0.0,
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
}

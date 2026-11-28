package dev.t1m3.qplayer.app

import kotlinx.coroutines.flow.StateFlow

/** One queued track as the UI shows it. [key] is stable across queue edits. */
data class QueueEntry(
    val key: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
)

/** One lyric line as the Compose lyric list shows it. */
data class LyricRow(
    val startMs: Long,
    val text: String,
    val translation: String,
)

/** The settings-page values the theme follows. */
enum class DarkMode { System, Light, Dark }

data class Appearance(
    val darkMode: DarkMode = DarkMode.System,
    /** Derive the palette from [seedArgb] (Material You / Monet). */
    val monet: Boolean = true,
    /** Seed colour from the current cover, or null when there is none yet. */
    val seedArgb: Int? = null,
)

/** Immutable playback snapshot. Equal snapshots are not re-emitted. */
data class PlaybackState(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val loading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentIndex: Int = -1,
    val queue: List<QueueEntry> = emptyList(),
    /** Encoded cover of the current track. Compared by identity: the core reuses one array per cover. */
    val cover: ByteArray? = null,
    val appearance: Appearance = Appearance(),
    val lyricsOpen: Boolean = false,
    val lyrics: List<LyricRow> = emptyList(),
    /** Index into [lyrics] of the line being sung, or -1. */
    val lyricIndex: Int = -1,
)

/**
 * The UI's only view of the player. Platforms implement it over their player core;
 * Android and desktop wrap the existing JVM `PlayerController`.
 */
interface PlayerBridge {
    val state: StateFlow<PlaybackState>

    fun toggle()
    fun next()
    fun previous()
    fun seek(positionMs: Long)
    fun playQueueIndex(index: Int)
    fun setLyricsOpen(open: Boolean)

    /** Tell the core the OS theme, which `darkMode = System` resolves against. */
    fun setSystemDark(dark: Boolean)

    /** Localized text for an i18n key from the core's language files. */
    fun text(key: String): String
}

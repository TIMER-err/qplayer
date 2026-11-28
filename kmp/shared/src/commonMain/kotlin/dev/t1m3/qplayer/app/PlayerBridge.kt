package dev.t1m3.qplayer.app

import kotlinx.coroutines.flow.StateFlow

/** One queued track as the UI shows it. [key] is stable across queue edits. */
data class QueueEntry(
    val key: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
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

    /** Localized text for an i18n key from the core's language files. */
    fun text(key: String): String
}

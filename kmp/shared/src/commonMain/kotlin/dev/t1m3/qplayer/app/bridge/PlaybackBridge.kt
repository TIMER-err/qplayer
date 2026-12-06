package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** `PlayerController.playMode` values. */
object PlayMode {
    const val LIST_LOOP = 0
    const val SHUFFLE = 1
    const val REPEAT_ONE = 2
}

/**
 * Now playing, transport, queue and volume. Equal snapshots are not re-emitted.
 *
 * @property currentIndex position of the current track in [queue] (`index`), -1 when none.
 * @property queue the live queue (`queueTracks`, Track → [SongItem]).
 * @property currentFilePath file path of the current track, "" for streams (`currentFilePath`).
 * @property currentMediaId row key of the current track (`currentMediaId`); matches [SongItem.key].
 * @property playingArtistId first artist id of the current track (`playingArtistId`).
 * @property playingArtistIdsCsv / playingArtistNamesCsv all credited artists of the current track.
 * @property coverPath local cover file of the current track, "" when none (`coverPath`).
 * @property coverUrl remote cover, shown when [coverPath] is "" (`coverUrl`).
 * @property cover encoded cover bytes (`coverBytes`). Compared by identity: the core reuses one
 *   array per cover, so an unchanged cover does not make snapshots unequal.
 * @property volume player gain 0..1 (`volume`); the persisted app volume is [SettingsState.appVolume].
 * @property playMode one of [PlayMode].
 * @property currentLiked / currentLikeable the heart of the current track.
 * @property sleepTimerRemainingMinutes minutes left on the sleep timer, 0 when off.
 */
data class PlaybackState(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val loading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentIndex: Int = -1,
    val queue: List<SongItem> = emptyList(),
    val currentFilePath: String = "",
    val currentMediaId: String = "",
    val playingArtistId: Long = 0L,
    val playingArtistIdsCsv: String = "",
    val playingArtistNamesCsv: String = "",
    val coverPath: String = "",
    val coverUrl: String = "",
    val cover: ByteArray? = null,
    val volume: Float = 0.8f,
    val playMode: Int = PlayMode.LIST_LOOP,
    val currentLiked: Boolean = false,
    val currentLikeable: Boolean = false,
    val sleepTimerRemainingMinutes: Int = 0,
    val sleepTimerFinishTrack: Boolean = false,
    val sleepTimerWaitingTrackEnd: Boolean = false,
    val currentQuality: String = "exhigh",
    val currentProvider: String = "",
    val availableCrossSources: List<String> = emptyList(),
    val abLoopStartMs: Long = -1L,
    val abLoopEndMs: Long = -1L,
)

interface PlaybackBridge {
    val state: StateFlow<PlaybackState>

    fun toggle()
    fun next()
    fun prev()
    fun seek(positionMs: Long)
    fun cyclePlayMode()

    /** @param mode one of [PlayMode] */
    fun setPlayMode(mode: Int)

    /** Live gain while a volume slider moves (value / 100). Persist on release with [SettingsBridge.setAppVolume]. */
    fun setVolume(volume: Float)

    /** Likes or unlikes the current track. */
    fun toggleLike()

    /** @param minutes 0 cancels */
    fun setSleepTimer(minutes: Int)
    fun setSleepTimerFinishTrack(enabled: Boolean) = Unit

    fun switchCurrentQuality(level: String) = Unit
    fun switchCurrentSource(providerId: String) = Unit

    fun setAbLoop(startMs: Long, endMs: Long) = Unit
    fun clearAbLoop() = Unit

    /** Plays [PlaybackState.queue] at [index]. */
    fun playQueueIndex(index: Int)
    fun removeFromQueue(position: Int)
    fun moveQueueItem(from: Int, to: Int)
    fun clearQueue()
}

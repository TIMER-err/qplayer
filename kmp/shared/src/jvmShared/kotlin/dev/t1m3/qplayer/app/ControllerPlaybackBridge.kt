package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.LyricsBridge
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlaybackBridge
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.lyric.LyricLine
import dev.t1m3.qplayer.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [PlaybackBridge] over the controller's now-playing, transport, queue and volume state. */
internal class ControllerPlaybackBridge(private val core: ControllerBridge) : PlaybackBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = mutable.asStateFlow()
    private val queue = ListMapper(Track::toSongItem)

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = PlaybackState(
            title = c.title.peek().orEmpty(),
            artist = c.artist.peek().orEmpty(),
            album = c.album.peek().orEmpty(),
            playing = c.playing.peek() == true,
            loading = c.loading.peek() == true,
            positionMs = c.positionMs.peek() ?: 0L,
            durationMs = c.durationMs.peek() ?: 0L,
            currentIndex = c.index.peek() ?: -1,
            queue = queue.map(c.queueTracks.peek()),
            currentFilePath = c.currentFilePath.peek().orEmpty(),
            currentMediaId = c.currentMediaId.peek().orEmpty(),
            playingArtistId = c.playingArtistId.peek() ?: 0L,
            playingArtistIdsCsv = c.playingArtistIdsCsv.peek().orEmpty(),
            playingArtistNamesCsv = c.playingArtistNamesCsv.peek().orEmpty(),
            coverPath = c.coverPath.peek().orEmpty(),
            coverUrl = c.coverUrl.peek().orEmpty(),
            cover = c.coverBytes.peek(),
            volume = c.volume.peek() ?: 0.8f,
            playMode = c.playMode.peek() ?: 0,
            currentLiked = c.currentLiked.peek() == true,
            currentLikeable = c.currentLikeable.peek() == true,
            sleepTimerRemainingMinutes = c.sleepTimerRemainingMinutes.peek() ?: 0,
        )
    }

    override fun toggle() = core.act { c.toggle() }
    override fun next() = core.act { c.next() }
    override fun prev() = core.act { c.prev() }
    override fun seek(positionMs: Long) = core.act { c.seek(positionMs) }
    override fun cyclePlayMode() = core.act { c.cyclePlayMode() }
    override fun setPlayMode(mode: Int) = core.act { c.setPlayMode(mode) }
    override fun setVolume(volume: Float) = core.act { c.setVolume(volume) }
    override fun toggleLike() = core.act { c.toggleLike() }
    override fun setSleepTimer(minutes: Int) = core.act { c.setSleepTimer(minutes) }
    override fun playQueueIndex(index: Int) = core.act { c.playQueueIndex(index) }
    override fun removeFromQueue(position: Int) = core.act { c.removeFromQueue(position) }
    override fun moveQueueItem(from: Int, to: Int) = core.act { c.moveQueueItem(from, to) }
    override fun clearQueue() = core.act { c.clearQueue() }
}

/** [LyricsBridge] over the controller's lyric page and Tempera state. */
internal class ControllerLyricsBridge(private val core: ControllerBridge) : LyricsBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(LyricsState())
    override val state: StateFlow<LyricsState> = mutable.asStateFlow()
    private val lines = ListMapper(LyricLine::toRow)

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = LyricsState(
            lyricsOpen = c.lyricsOpen.peek() == true,
            lyrics = lines.map(c.lyrics.peek()),
            lyricIndex = c.lyricIndex.peek() ?: -1,
            lyricsCoverOnly = c.lyricsCoverOnly.peek() != false,
            coverModeManual = c.coverModeManual.peek() == true,
            lyricOffsetMs = c.lyricOffsetMs.peek() ?: 0,
            lyricOffsetPanelOpen = c.lyricOffsetPanelOpen.peek() == true,
            temperaOpen = c.temperaOpen.peek() == true,
            temperaOpacity = c.temperaOpacity.peek() ?: 0.0,
        )
    }

    override fun setLyricsOpen(open: Boolean) = core.act { c.setLyricsOpen(open) }
    override fun setTemperaOpen(open: Boolean) = core.act { c.setTemperaOpen(open) }
    override fun setLyricOffsetPanelOpen(open: Boolean) = core.act { c.setLyricOffsetPanelOpen(open) }
    override fun setLyricOffset(valueMs: Int) = core.act { c.setLyricOffset(valueMs) }
    override fun resetLyricOffset() = core.act { c.resetLyricOffset() }
    override fun setCoverMode(on: Boolean) = core.act { c.setCoverMode(on) }
    override fun openPlayingArtist() = core.act { c.openPlayingArtist() }
}

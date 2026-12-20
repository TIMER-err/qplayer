package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.LyricsBridge
import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.bridge.LyricSyllable
import dev.t1m3.qplayer.app.bridge.LyricVocalChannel
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlaybackBridge
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.bridge.SongCommentItem
import dev.t1m3.qplayer.app.bridge.SongCommentRepliesState
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.lyric.LyricLine
import dev.t1m3.qplayer.lyric.LyricConfig
import dev.t1m3.qplayer.lyric.LyricMotion
import dev.t1m3.qplayer.lyric.LyricPlaybackClock
import dev.t1m3.qplayer.lyric.LyricTimeline
import dev.t1m3.qplayer.media.SongComment
import dev.t1m3.qplayer.model.Track
import dev.t1m3.qplayer.lyric.tempera.TemperaFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.future.await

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
            playingAlbumMediaId = c.playingAlbumMediaId.peek().orEmpty(),
            coverPath = c.coverPath.peek().orEmpty(),
            coverUrl = c.coverUrl.peek().orEmpty(),
            cover = c.coverBytes.peek(),
            volume = c.volume.peek() ?: 0.8f,
            playMode = c.playMode.peek() ?: 0,
            currentLiked = c.currentLiked.peek() == true,
            currentLikeable = c.currentLikeable.peek() == true,
            sleepTimerRemainingMinutes = c.sleepTimerRemainingMinutes.peek() ?: 0,
            sleepTimerFinishTrack = c.sleepTimerFinishTrack.peek() == true,
            sleepTimerWaitingTrackEnd = c.sleepTimerWaitingTrackEnd.peek() == true,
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
    override fun setSleepTimerFinishTrack(enabled: Boolean) = core.act { c.setSleepTimerFinishTrack(enabled) }
    override fun playQueueIndex(index: Int) = core.act { c.playQueueIndex(index) }
    override fun removeFromQueue(position: Int) = core.act { c.removeFromQueue(position) }
    override fun moveQueueItem(from: Int, to: Int) = core.act { c.moveQueueItem(from, to) }
    override fun clearQueue() = core.act { c.clearQueue() }
}

/** A render snapshot of the same grouped, preprocessed lines used by the desktop renderer. */
class LyricRenderTimeline(
    val prepared: LyricTimeline.Prepared,
    val rows: List<LyricRow>,
    val releaseTimes: LongArray,
) {
    /** First still-focused group, or the last scroll anchor between groups. */
    fun focusedGroupAt(position: Long): Int {
        var anchor = -1
        for ((i, group) in prepared.groups.withIndex()) {
            if (position < LyricMotion.fadeInStart(group)) break
            anchor = i
            if (position < releaseTimes[i]) break
        }
        return anchor
    }
}

/** Audible position and the explicit discontinuities that can move it backwards. */
data class LyricRenderClock(
    val clock: LyricPlaybackClock = LyricPlaybackClock(),
    val observedMs: Long = 0L,
    val running: Boolean = false,
    val playbackRevision: Long = 0L,
    val seekRevision: Long = 0L,
) {
    fun positionAt(nowNanos: Long): Long = clock.positionAt(nowNanos)
}

/** [LyricsBridge] over the controller's lyric page and Tempera state. */
internal class ControllerLyricsBridge(private val core: ControllerBridge) : LyricsBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(LyricsState())
    override val state: StateFlow<LyricsState> = mutable.asStateFlow()
    private val lines = ListMapper(LyricLine::toRow)
    private val comments = ListMapper(SongComment::toItem)
    private var lastRepliesSource: Map<String, PlayerController.SongCommentRepliesBucket>? = null
    private var lastRepliesMapped: Map<String, SongCommentRepliesState> = emptyMap()
    private val mutableTimeline = MutableStateFlow<LyricRenderTimeline?>(null)
    val renderTimeline: StateFlow<LyricRenderTimeline?> = mutableTimeline.asStateFlow()
    private val mutableClock = MutableStateFlow(LyricRenderClock())
    val renderClock: StateFlow<LyricRenderClock> = mutableClock.asStateFlow()
    private val mutableTemperaFrame = MutableStateFlow(TemperaFrame.EMPTY)
    val temperaFrame = mutableTemperaFrame.asStateFlow()
    private var preparedSource: List<LyricLine>? = null
    private var preparedLinear = false
    private var wasOpen = false

    /** Owner thread, under the controller lock. */
    fun publish() {
        val open = c.lyricsOpen.peek() == true
        val raw = c.lyrics.peek()
        val temperaOpen = c.temperaOpen.peek() == true
        if (temperaOpen) mutableTemperaFrame.value = TemperaFrame.capture(c)
        publishRenderState(raw, open)
        mutable.value = LyricsState(
            lyricsOpen = open,
            lyrics = lines.map(raw),
            lyricIndex = c.lyricIndex.peek() ?: -1,
            lyricsCoverOnly = c.lyricsCoverOnly.peek() != false,
            coverModeManual = c.coverModeManual.peek() == true,
            lyricOffsetMs = c.lyricOffsetMs.peek() ?: 0,
            lyricOffsetPanelOpen = c.lyricOffsetPanelOpen.peek() == true,
            temperaOpen = temperaOpen,
            songCommentsSupported = c.songCommentsSupported.peek() == true,
            songCommentRepliesSupported = c.songCommentRepliesSupported.peek() == true,
            songCommentsPanelOpen = c.songCommentsPanelOpen.peek() == true,
            songCommentsLoading = c.songCommentsLoading.peek() == true,
            songCommentsLoadingMore = c.songCommentsLoadingMore.peek() == true,
            songCommentsError = c.songCommentsError.peek().orEmpty(),
            songCommentsSort = c.songCommentsSort.peek().orEmpty().ifEmpty { "hot" },
            songCommentsSupportsLatest = c.songCommentsSupportsLatest.peek() != false,
            songCommentsTotal = c.songCommentsTotal.peek() ?: -1L,
            songCommentsHasMore = c.songCommentsHasMore.peek() == true,
            songComments = comments.map(c.songComments.peek()),
            songCommentReplies = mapReplies(c.songCommentReplies.peek()),
        )
    }

    private fun mapReplies(
        source: Map<String, PlayerController.SongCommentRepliesBucket>?,
    ): Map<String, SongCommentRepliesState> {
        if (source === lastRepliesSource) return lastRepliesMapped
        lastRepliesSource = source
        lastRepliesMapped = if (source.isNullOrEmpty()) {
            emptyMap()
        } else {
            buildMap(source.size) {
                for ((commentId, bucket) in source) {
                    put(
                        commentId,
                        SongCommentRepliesState(
                            items = bucket.items.map { it.toItem() },
                            totalCount = bucket.totalCount,
                            hasMore = bucket.hasMore,
                            loading = bucket.loading,
                            error = bucket.error.orEmpty(),
                        ),
                    )
                }
            }
        }
        return lastRepliesMapped
    }

    private fun publishRenderState(raw: List<LyricLine>?, open: Boolean) {
        val linear = LyricConfig.instance.linearAnimForPlainLrc.value == true
        if (raw !== preparedSource || linear != preparedLinear) {
            preparedSource = raw
            preparedLinear = linear
            mutableTimeline.value = raw?.takeIf { it.isNotEmpty() }?.let {
                val prepared = LyricTimeline.prepare(it, linear)
                val rows = prepared.lines.map { line ->
                    LyricRow(
                        startMs = line.startMs(),
                        text = line.text(),
                        translation = line.translation.orEmpty(),
                        endMs = line.endMs(),
                        romaji = line.romaji.orEmpty(),
                        syllables = if (prepared.animatablePerToken) {
                            line.syllables.map { word -> LyricSyllable(word.text, word.startMs, word.durationMs) }
                        } else emptyList(),
                        channel = LyricVocalChannel.entries[line.vocalChannel.ordinal],
                        timed = prepared.perSyllableSource,
                    )
                }
                LyricRenderTimeline(prepared, rows, LyricMotion.releaseTimes(prepared.groups))
            }
        }
        if (open) {
            val now = System.nanoTime()
            val playbackRevision = c.playbackRevision()
            val seekRevision = c.seekRevision()
            val previous = mutableClock.value
            val running = c.isLyricClockRunning()
            val reset = !wasOpen || previous.playbackRevision != playbackRevision ||
                previous.seekRevision != seekRevision
            val changed = reset || previous.running != running
            if (changed || running && now - previous.clock.sampledAtNanos() >= 75_000_000L) {
                val position = c.lyricClockPosition()
                if (changed || position != previous.observedMs) {
                    val clock = previous.clock.sample(position, System.nanoTime(), running, reset)
                    mutableClock.value = LyricRenderClock(clock, position, running, playbackRevision, seekRevision)
                }
            }
        }
        wasOpen = open
    }

    override fun setLyricsOpen(open: Boolean) = core.act { c.setLyricsOpen(open) }
    override fun setTemperaOpen(open: Boolean) = core.act { c.setTemperaOpen(open) }
    override fun setLyricOffsetPanelOpen(open: Boolean) = core.act { c.setLyricOffsetPanelOpen(open) }
    override fun setLyricOffset(valueMs: Int) = core.act { c.setLyricOffset(valueMs) }
    override fun resetLyricOffset() = core.act { c.resetLyricOffset() }
    override fun setCoverMode(on: Boolean) = core.act { c.setCoverMode(on) }
    override fun openPlayingArtist() = core.act { c.openPlayingArtist() }
    override fun openPlayingAlbum() = core.act { c.openPlayingAlbum() }
    override fun setSongCommentsPanelOpen(open: Boolean) = core.act { c.setSongCommentsPanelOpen(open) }
    override fun setSongCommentsSort(sort: String) = core.act { c.setSongCommentsSort(sort) }
    override fun reloadSongComments() = core.act { c.reloadSongComments() }
    override fun loadMoreSongComments() = core.act { c.loadMoreSongComments() }
    override fun loadSongCommentReplies(commentId: String, append: Boolean) =
        core.act { c.loadSongCommentReplies(commentId, append) }

    override suspend fun resolveCommentAvatar(mediaId: String, avatarUrl: String): String {
        if (mediaId.isBlank() || avatarUrl.isBlank()) return ""
        return try {
            c.fetchSongCommentAvatar(mediaId, avatarUrl).await().orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            ""
        }
    }
}

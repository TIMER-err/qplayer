package dev.t1m3.qplayer.android.kmp

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.t1m3.qplayer.audio.AudioBackend
import dev.t1m3.qplayer.util.Logger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * [AudioBackend] over Media3 ExoPlayer.
 *
 * ExoPlayer is confined to its own looper thread. The controller calls in from its
 * owner thread: commands are posted, and queries wait for the player thread so
 * positions are exact rather than sampled. ExoPlayer owns audio focus, the
 * becoming-noisy pause and the wake lock.
 *
 * Callback contract, as for the previous MediaPlayer backend: `onStarted` fires once
 * per [play] when audio first runs, `onPaused`/`onResumed` only for pauses the
 * controller did not request (focus loss, unplugged headphones), `onError` instead
 * of `onComplete` when the source fails.
 */
@OptIn(UnstableApi::class)
class Media3AudioBackend(context: Context) : AudioBackend {

    private val thread = HandlerThread("qplayer-audio").apply { start() }
    private val handler = Handler(thread.looper)
    private val httpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && startPending) {
                startPending = false
                onStarted?.run()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) onComplete?.run()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val external = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
            if (!playWhenReady && external) markExternalPause()
            // Unplugging headphones / losing Bluetooth audio must clear playingIntent even with
            // screen off so returning to the app never blasts speaker audio.
            if (!playWhenReady && (
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS && power?.isInteractive != false)
            )) {
                onFocusLost?.run()
            }
        }

        override fun onPlaybackSuppressionReasonChanged(reason: Int) {
            if (reason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS) {
                markExternalPause()
            } else if (reason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                externallyPaused && player.playWhenReady
            ) {
                externallyPaused = false
                onResumed?.run()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Logger.error("Media3 playback failed: {}", error.errorCodeName)
            startPending = false
            // The controller retries stale URLs once and advances otherwise; also
            // reporting completion would race a second advance against that retry.
            onError?.run()
        }
    }

    private val player: ExoPlayer = onPlayer {
        ExoPlayer.Builder(context.applicationContext)
            .setLooper(thread.looper)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(context.applicationContext, httpFactory)),
            )
            .setAudioAttributes(MUSIC_AUDIO_ATTRIBUTES, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { it.addListener(listener) }
    }

    // Player-thread state.
    private var startPending = false
    private var externallyPaused = false
    private var handleAudioFocus = true

    @Volatile private var onComplete: Runnable? = null
    @Volatile private var onStarted: Runnable? = null
    @Volatile private var onPaused: Runnable? = null
    @Volatile private var onResumed: Runnable? = null
    @Volatile private var onError: Runnable? = null
    @Volatile private var onFocusLost: Runnable? = null
    @Volatile private var released = false
    private val power = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager

    override fun play(source: String, startMs: Long) = play(source, emptyMap(), startMs)

    override fun play(source: String, headers: Map<String, String>, startMs: Long) = post {
        // Request headers apply to this source only.
        httpFactory.setDefaultRequestProperties(headers)
        startPending = true
        externallyPaused = false
        player.setMediaItem(MediaItem.fromUri(Uri.parse(source)), startMs.coerceAtLeast(0L))
        player.prepare()
        player.playWhenReady = true
    }

    override fun pause() = post {
        externallyPaused = false
        player.playWhenReady = false
    }

    override fun resume() = post {
        externallyPaused = false
        player.playWhenReady = true
    }

    override fun isPlaying(): Boolean = !released && onPlayer { player.isPlaying }

    override fun seek(ms: Long) = post { player.seekTo(ms.coerceAtLeast(0L)) }

    override fun position(): Long = if (released) 0L else onPlayer { player.currentPosition }

    override fun duration(): Long = if (released) 0L else onPlayer {
        player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
    }

    override fun setVolume(volume: Float) = post { player.volume = volume.coerceIn(0f, 1f) }

    internal fun setHandleAudioFocus(handle: Boolean) = post {
        if (!released && handleAudioFocus != handle) {
            handleAudioFocus = handle
            player.setAudioAttributes(MUSIC_AUDIO_ATTRIBUTES, handle)
        }
    }

    override fun setOnComplete(callback: Runnable?) { onComplete = callback }
    override fun setOnStarted(callback: Runnable?) { onStarted = callback }
    override fun setOnPaused(callback: Runnable?) { onPaused = callback }
    override fun setOnResumed(callback: Runnable?) { onResumed = callback }
    override fun setOnError(callback: Runnable?) { onError = callback }
    override fun setOnFocusLost(callback: Runnable?) { onFocusLost = callback }

    override fun release() {
        if (released) return
        released = true
        onPlayer { player.release() }
        thread.quitSafely()
    }

    private fun markExternalPause() {
        if (externallyPaused) return
        externallyPaused = true
        onPaused?.run()
    }

    private fun post(action: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == thread.looper) action() else handler.post(action)
    }

    private fun <T> onPlayer(query: () -> T): T {
        if (Looper.myLooper() == thread.looper) return query()
        var result: Result<T>? = null
        val done = CountDownLatch(1)
        if (!handler.post { result = runCatching(query); done.countDown() }) {
            error("Media3 player thread has quit")
        }
        if (!done.await(QUERY_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            error("Media3 player thread did not answer within $QUERY_TIMEOUT_MS ms")
        }
        return result!!.getOrThrow()
    }

    private companion object {
        const val QUERY_TIMEOUT_MS = 2_000L
        val MUSIC_AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
    }
}

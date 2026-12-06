package dev.t1m3.qplayer.android.kmp

import android.content.Context
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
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
import kotlin.math.ln
import kotlin.math.roundToInt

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

    // Player-thread state (initialized before `player` so construction observes valid defaults).
    private var startPending = false
    private var externallyPaused = false
    private var playbackSpeed = 1.0f
    private var eqPreset = 0
    private var loudnessGainMb = 0
    private var audioSessionId = C.AUDIO_SESSION_ID_UNSET
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    @Volatile private var onComplete: Runnable? = null
    @Volatile private var onStarted: Runnable? = null
    @Volatile private var onPaused: Runnable? = null
    @Volatile private var onResumed: Runnable? = null
    @Volatile private var onError: Runnable? = null
    @Volatile private var released = false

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
        }

        override fun onPlaybackSuppressionReasonChanged(reason: Int) {
            if (reason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS) {
                markExternalPause()
            } else if (reason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                externallyPaused && player?.playWhenReady == true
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

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (released || audioSessionId == this@Media3AudioBackend.audioSessionId) return
            releaseAudioEffects()
            this@Media3AudioBackend.audioSessionId = audioSessionId
            if (isValidSessionId(audioSessionId)) {
                applyAudioEffects()
            }
        }
    }

    private var player: ExoPlayer? = null

    init {
        val appContext = context.applicationContext
        handler.post {
            if (released) return@post
            player = ExoPlayer.Builder(appContext)
                .setLooper(thread.looper)
                .setMediaSourceFactory(
                    DefaultMediaSourceFactory(DefaultDataSource.Factory(appContext, httpFactory)),
                )
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build()
                .also {
                    it.addListener(listener)
                    it.playbackParameters = PlaybackParameters(playbackSpeed)
                    val initialSessionId = it.audioSessionId
                    if (isValidSessionId(initialSessionId)) {
                        audioSessionId = initialSessionId
                        applyAudioEffects()
                    }
                }
        }
    }

    override fun play(source: String, startMs: Long) = play(source, emptyMap(), startMs)

    override fun play(source: String, headers: Map<String, String>, startMs: Long) = post {
        val p = player ?: return@post
        // Request headers apply to this source only.
        httpFactory.setDefaultRequestProperties(headers)
        startPending = true
        externallyPaused = false
        p.setMediaItem(MediaItem.fromUri(Uri.parse(source)), startMs.coerceAtLeast(0L))
        p.prepare()
        p.playWhenReady = true
    }

    override fun pause() = post {
        externallyPaused = false
        player?.playWhenReady = false
    }

    override fun resume() = post {
        externallyPaused = false
        player?.playWhenReady = true
    }

    override fun isPlaying(): Boolean = !released && onPlayer { player?.isPlaying == true }

    override fun seek(ms: Long) = post { player?.seekTo(ms.coerceAtLeast(0L)) }

    override fun position(): Long = if (released) 0L else onPlayer { player?.currentPosition ?: 0L }

    override fun duration(): Long = if (released) 0L else onPlayer {
        player?.duration?.takeIf { it != C.TIME_UNSET } ?: 0L
    }

    override fun setVolume(volume: Float) = post { player?.volume = volume.coerceIn(0f, 1f) }

    override fun setPlaybackSpeed(speed: Float) = post {
        if (released) return@post
        val clamped = speed.coerceIn(0.5f, 2.0f)
        if (clamped == playbackSpeed) return@post
        playbackSpeed = clamped
        player?.playbackParameters = PlaybackParameters(clamped)
    }

    override fun setEqualizerPreset(presetIndex: Int) = post {
        if (released) return@post
        val clamped = presetIndex.coerceIn(0, EQ_PRESET_CURVES.lastIndex)
        if (clamped == eqPreset && (clamped == 0 || equalizer != null)) return@post
        eqPreset = clamped
        applyEqualizer()
    }

    override fun setLoudnessGainMb(gainMb: Int) = post {
        if (released) return@post
        val clamped = gainMb.coerceIn(0, MAX_LOUDNESS_GAIN_MB)
        if (clamped == loudnessGainMb && (clamped == 0 || loudnessEnhancer != null)) return@post
        loudnessGainMb = clamped
        applyLoudnessEnhancer()
    }

    override fun setOnComplete(callback: Runnable?) { onComplete = callback }
    override fun setOnStarted(callback: Runnable?) { onStarted = callback }
    override fun setOnPaused(callback: Runnable?) { onPaused = callback }
    override fun setOnResumed(callback: Runnable?) { onResumed = callback }
    override fun setOnError(callback: Runnable?) { onError = callback }

    override fun release() {
        if (released) return
        released = true
        onPlayer {
            releaseAudioEffects()
            player?.release()
            player = null
        }
        thread.quitSafely()
    }

    private fun isValidSessionId(sessionId: Int): Boolean =
        sessionId > 0 && sessionId != C.AUDIO_SESSION_ID_UNSET

    private fun applyAudioEffects() {
        applyEqualizer()
        applyLoudnessEnhancer()
    }

    private fun applyEqualizer() {
        if (eqPreset <= 0) {
            releaseEqualizer()
            return
        }
        val sessionId = audioSessionId
        if (!isValidSessionId(sessionId)) return
        val curve = EQ_PRESET_CURVES.getOrNull(eqPreset) ?: return
        try {
            val eq = equalizer ?: Equalizer(0, sessionId).also { equalizer = it }
            val bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            if (bands > 0 && range != null && range.size >= 2) {
                val minLevel = range[0].toInt()
                val maxLevel = range[1].toInt()
                for (band in 0 until bands) {
                    val centerHz = (eq.getCenterFreq(band.toShort()) / 1000.0).coerceAtLeast(1.0)
                    val targetMb = interpolateEqGainMb(centerHz, curve)
                    eq.setBandLevel(band.toShort(), targetMb.coerceIn(minLevel, maxLevel).toShort())
                }
            }
            if (!eq.enabled) eq.enabled = true
        } catch (t: Throwable) {
            Logger.warn("Media3 Equalizer setup failed: {}", t.toString())
            releaseEqualizer()
        }
    }

    private fun applyLoudnessEnhancer() {
        val gainMb = loudnessGainMb
        if (gainMb <= 0) {
            releaseLoudnessEnhancer()
            return
        }
        val sessionId = audioSessionId
        if (!isValidSessionId(sessionId)) return
        try {
            val enhancer = loudnessEnhancer ?: LoudnessEnhancer(sessionId).also { loudnessEnhancer = it }
            enhancer.setTargetGain(gainMb)
            if (!enhancer.enabled) enhancer.enabled = true
        } catch (t: Throwable) {
            Logger.warn("Media3 LoudnessEnhancer setup failed: {}", t.toString())
            releaseLoudnessEnhancer()
        }
    }

    private fun releaseAudioEffects() {
        releaseEqualizer()
        releaseLoudnessEnhancer()
    }

    private fun releaseEqualizer() {
        val eq = equalizer ?: return
        equalizer = null
        try {
            eq.enabled = false
        } catch (_: Throwable) {
        }
        try {
            eq.release()
        } catch (_: Throwable) {
        }
    }

    private fun releaseLoudnessEnhancer() {
        val enhancer = loudnessEnhancer ?: return
        loudnessEnhancer = null
        try {
            enhancer.enabled = false
        } catch (_: Throwable) {
        }
        try {
            enhancer.release()
        } catch (_: Throwable) {
        }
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
        const val MAX_LOUDNESS_GAIN_MB = 1_500

        // Log-frequency anchor points (Hz) for device-independent 5-band interpolation.
        val EQ_ANCHOR_LOG_HZ = doubleArrayOf(
            ln(60.0),
            ln(230.0),
            ln(910.0),
            ln(3600.0),
            ln(14000.0),
        )

        // Gain curves in millibels (100 mB = 1 dB) matching SettingsCatalog EQ_PRESET_* indices:
        // 0 Off, 1 Pop, 2 Rock, 3 Jazz, 4 Classical, 5 Vocal, 6 Bass Boost.
        val EQ_PRESET_CURVES = arrayOf(
            intArrayOf(0, 0, 0, 0, 0),
            intArrayOf(200, 100, 0, 200, 300),
            intArrayOf(450, 200, -150, 250, 450),
            intArrayOf(300, 150, 150, 200, 300),
            intArrayOf(250, 100, -50, 150, 350),
            intArrayOf(-200, 0, 350, 400, 100),
            intArrayOf(600, 400, 50, 0, 0),
        )

        fun interpolateEqGainMb(centerHz: Double, curve: IntArray): Int {
            val logHz = ln(centerHz)
            if (logHz <= EQ_ANCHOR_LOG_HZ.first()) return curve.first()
            if (logHz >= EQ_ANCHOR_LOG_HZ.last()) return curve.last()
            for (i in 0 until EQ_ANCHOR_LOG_HZ.lastIndex) {
                val lo = EQ_ANCHOR_LOG_HZ[i]
                val hi = EQ_ANCHOR_LOG_HZ[i + 1]
                if (logHz <= hi) {
                    val t = (logHz - lo) / (hi - lo)
                    return (curve[i] + (curve[i + 1] - curve[i]) * t).roundToInt()
                }
            }
            return curve.last()
        }
    }
}

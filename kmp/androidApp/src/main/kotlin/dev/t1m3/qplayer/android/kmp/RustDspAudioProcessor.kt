package dev.t1m3.qplayer.android.kmp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.t1m3.qplayer.bridge.QPlayerNative
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-place zero-copy ExoPlayer [AudioProcessor] backed by `qplayer_native`'s 5-band RBJ
 * biquad equalizer, loudness gain, and soft-clipper. Operates directly on DirectByteBuffers
 * with zero per-buffer heap allocations on the audio thread.
 */
@OptIn(UnstableApi::class)
class RustDspAudioProcessor : BaseAudioProcessor() {

    @Volatile private var handle: Long = QPlayerNative.dspCreate()
    @Volatile private var eqPreset: Int = 0
    @Volatile private var loudnessMb: Int = 0
    private val configDirty = AtomicBoolean(true)

    fun setEqualizerPreset(presetIndex: Int) {
        if (eqPreset != presetIndex) {
            eqPreset = presetIndex
            configDirty.set(true)
        }
    }

    fun setLoudnessGainMb(gainMb: Int) {
        if (loudnessMb != gainMb) {
            loudnessMb = gainMb
            configDirty.set(true)
        }
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..8) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        val h = handle
        if (h != 0L) {
            QPlayerNative.dspConfigure(
                h,
                inputAudioFormat.sampleRate,
                inputAudioFormat.channelCount,
                eqPreset,
                loudnessMb,
            )
            configDirty.set(false)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val h = handle
        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()

        if (h != 0L) {
            if (configDirty.getAndSet(false)) {
                QPlayerNative.dspConfigure(
                    h,
                    inputAudioFormat.sampleRate,
                    inputAudioFormat.channelCount,
                    eqPreset,
                    loudnessMb,
                )
            }
            if (eqPreset != 0 || loudnessMb != 0) {
                QPlayerNative.dspProcessPcm16(h, out, remaining)
            }
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onFlush() {
        val h = handle
        if (h != 0L) QPlayerNative.dspResetFilters(h)
    }

    fun destroy() {
        val h = handle
        handle = 0L
        if (h != 0L) QPlayerNative.dspDestroy(h)
    }
}

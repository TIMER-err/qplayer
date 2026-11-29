/*
 * JNI bridge for the KMP desktop audio stack: a miniaudio playback device fed
 * from a lock-free PCM ring, plus the stb_vorbis entry points the Vorbis decoder
 * needs. The Java audio thread is the only producer and the only caller of every
 * output function; miniaudio's device thread is the only consumer. Nothing here
 * calls back into Java, so Native Image needs no JNI metadata for this library.
 */
#include <jni.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

/* Only the low-level device API is used; the rest of miniaudio stays out. */
#define MA_NO_DECODING
#define MA_NO_ENCODING
#define MA_NO_GENERATION
#define MA_NO_RESOURCE_MANAGER
#define MA_NO_NODE_GRAPH
#define MA_NO_ENGINE
#define MINIAUDIO_IMPLEMENTATION
#include "miniaudio/miniaudio.h"

#define STB_VORBIS_HEADER_ONLY
#include "miniaudio/extras/stb_vorbis.c"

typedef struct {
    ma_context context;
    ma_device device;
    ma_pcm_rb ring;
    ma_bool32 deviceReady;
    ma_bool32 ringReady;
    ma_uint32 channels;
    ma_uint32 sampleRate;
    /* Written by the device thread, read by the Java audio thread. */
    ma_uint64 framesPlayed;
    ma_uint32 stopRequested;
    ma_uint32 lost;
    ma_uint32 reroutes;
} qa_output;

static void qa_data(ma_device *device, void *out, const void *in, ma_uint32 frameCount) {
    (void) in;
    qa_output *o = (qa_output *) device->pUserData;
    ma_uint32 frameBytes = o->channels * 2;
    ma_uint8 *dst = (ma_uint8 *) out;
    ma_uint32 done = 0;
    /* At most two passes: the readable region can wrap once. */
    while (done < frameCount) {
        ma_uint32 frames = frameCount - done;
        void *src;
        if (ma_pcm_rb_acquire_read(&o->ring, &frames, &src) != MA_SUCCESS || frames == 0) break;
        memcpy(dst + (size_t) done * frameBytes, src, (size_t) frames * frameBytes);
        ma_pcm_rb_commit_read(&o->ring, frames);
        done += frames;
    }
    /* An underrun plays silence (miniaudio pre-silences `out`) and holds the clock. */
    if (done > 0) ma_atomic_fetch_add_64(&o->framesPlayed, done);
}

static void qa_notification(const ma_device_notification *n) {
    qa_output *o = (qa_output *) n->pDevice->pUserData;
    switch (n->type) {
        case ma_device_notification_type_stopped:
            /* A stop nobody asked for: the device went away. */
            if (!ma_atomic_load_32(&o->stopRequested)) ma_atomic_store_32(&o->lost, 1);
            break;
        case ma_device_notification_type_rerouted:
            ma_atomic_fetch_add_32(&o->reroutes, 1);
            break;
        default:
            break;
    }
}

static void qa_close_device(qa_output *o) {
    if (o->deviceReady) {
        ma_atomic_store_32(&o->stopRequested, 1);
        ma_device_uninit(&o->device);
        o->deviceReady = MA_FALSE;
    }
    if (o->ringReady) {
        ma_pcm_rb_uninit(&o->ring);
        o->ringReady = MA_FALSE;
    }
}

static qa_output *qa(jlong handle) { return (qa_output *) (intptr_t) handle; }

JNIEXPORT jlong JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nCreate(JNIEnv *env, jclass cls, jboolean nullBackend) {
    (void) env; (void) cls;
    qa_output *o = (qa_output *) calloc(1, sizeof(qa_output));
    if (o == NULL) return 0;
    ma_context_config config = ma_context_config_init();
    config.pulse.pApplicationName = "QPlayer";
    ma_backend nullOnly[] = { ma_backend_null };
    if (ma_context_init(nullBackend ? nullOnly : NULL, nullBackend ? 1 : 0, &config, &o->context) != MA_SUCCESS) {
        free(o);
        return 0;
    }
    return (jlong) (intptr_t) o;
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nOpen(JNIEnv *env, jclass cls, jlong handle,
                                                     jint sampleRate, jint channels, jint capacityFrames) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    qa_close_device(o);
    o->channels = (ma_uint32) channels;
    o->sampleRate = (ma_uint32) sampleRate;
    ma_atomic_store_64(&o->framesPlayed, 0);
    ma_atomic_store_32(&o->lost, 0);
    ma_atomic_store_32(&o->stopRequested, 1);
    ma_result result = ma_pcm_rb_init(ma_format_s16, o->channels, (ma_uint32) capacityFrames, NULL, NULL, &o->ring);
    if (result != MA_SUCCESS) return result;
    o->ringReady = MA_TRUE;

    ma_device_config config = ma_device_config_init(ma_device_type_playback);
    config.playback.format = ma_format_s16;
    config.playback.channels = o->channels;
    config.sampleRate = o->sampleRate;
    config.dataCallback = qa_data;
    config.notificationCallback = qa_notification;
    config.pUserData = o;
    /* Music playback: larger periods trade latency nobody hears for fewer wakeups. */
    config.performanceProfile = ma_performance_profile_conservative;
    config.pulse.pStreamNamePlayback = "QPlayer";
    result = ma_device_init(&o->context, &config, &o->device);
    if (result != MA_SUCCESS) {
        qa_close_device(o);
        return result;
    }
    o->deviceReady = MA_TRUE;
    return MA_SUCCESS;
}

JNIEXPORT jstring JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nDescribe(JNIEnv *env, jclass cls, jlong handle) {
    (void) cls;
    qa_output *o = qa(handle);
    char name[256] = "";
    if (o->deviceReady) ma_device_get_name(&o->device, ma_device_type_playback, name, sizeof(name), NULL);
    char text[320];
    snprintf(text, sizeof(text), "%s via %s", name[0] ? name : "default output",
             ma_get_backend_name(o->context.backend));
    return (*env)->NewStringUTF(env, text);
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nWrite(JNIEnv *env, jclass cls, jlong handle,
                                                      jbyteArray src, jint offset, jint frames) {
    (void) cls;
    qa_output *o = qa(handle);
    if (!o->ringReady || frames <= 0) return 0;
    ma_uint32 frameBytes = o->channels * 2;
    jbyte *bytes = (*env)->GetPrimitiveArrayCritical(env, src, NULL);
    if (bytes == NULL) return 0;
    ma_uint32 written = 0;
    while (written < (ma_uint32) frames) {
        ma_uint32 n = (ma_uint32) frames - written;
        void *dst;
        if (ma_pcm_rb_acquire_write(&o->ring, &n, &dst) != MA_SUCCESS || n == 0) break;
        memcpy(dst, bytes + offset + (size_t) written * frameBytes, (size_t) n * frameBytes);
        ma_pcm_rb_commit_write(&o->ring, n);
        written += n;
    }
    (*env)->ReleasePrimitiveArrayCritical(env, src, bytes, JNI_ABORT);
    return (jint) written;
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nQueued(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    return o->ringReady ? (jint) ma_pcm_rb_available_read(&o->ring) : 0;
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nFree(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    return o->ringReady ? (jint) ma_pcm_rb_available_write(&o->ring) : 0;
}

JNIEXPORT jlong JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nPlayed(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    return (jlong) ma_atomic_load_64(&qa(handle)->framesPlayed);
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nStart(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    if (!o->deviceReady) return MA_INVALID_OPERATION;
    if (ma_device_get_state(&o->device) == ma_device_state_started) return MA_SUCCESS;
    ma_atomic_store_32(&o->stopRequested, 0);
    ma_result result = ma_device_start(&o->device);
    if (result != MA_SUCCESS) ma_atomic_store_32(&o->stopRequested, 1);
    return result;
}

JNIEXPORT void JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nStop(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    if (!o->deviceReady) return;
    ma_atomic_store_32(&o->stopRequested, 1);
    if (ma_device_get_state(&o->device) == ma_device_state_started) ma_device_stop(&o->device);
}

JNIEXPORT jboolean JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nRunning(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    return o->deviceReady && ma_device_get_state(&o->device) == ma_device_state_started;
}

/* Drop queued PCM and restart the clock. The consumer must not run during the
 * reset, so the device is stopped first; callers restart it once refilled. */
JNIEXPORT void JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nFlush(JNIEnv *env, jclass cls, jlong handle) {
    qa_output *o = qa(handle);
    Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nStop(env, cls, handle);
    if (o->ringReady) ma_pcm_rb_reset(&o->ring);
    ma_atomic_store_64(&o->framesPlayed, 0);
}

JNIEXPORT void JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nSetVolume(JNIEnv *env, jclass cls, jlong handle, jfloat volume) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    if (o->deviceReady) ma_device_set_master_volume(&o->device, volume);
}

JNIEXPORT jboolean JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nLost(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    return ma_atomic_load_32(&qa(handle)->lost) != 0;
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nReroutes(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    return (jint) ma_atomic_load_32(&qa(handle)->reroutes);
}

JNIEXPORT void JNICALL
Java_dev_t1m3_qplayer_kmp_audio_MiniaudioOutput_nClose(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    qa_output *o = qa(handle);
    if (o == NULL) return;
    qa_close_device(o);
    ma_context_uninit(&o->context);
    free(o);
}

/* ── stb_vorbis ─────────────────────────────────────────────────────────── */

static stb_vorbis *sv(jlong handle) { return (stb_vorbis *) (intptr_t) handle; }

static const unsigned char *direct(JNIEnv *env, jobject buffer, jint position) {
    unsigned char *base = (unsigned char *) (*env)->GetDirectBufferAddress(env, buffer);
    return base == NULL ? NULL : base + position;
}

/* Same rounding and clamping as the previous Java conversion. */
static void put_s16(jbyte *dst, float value) {
    float scaled = floorf(value * 32768.0f + 0.5f);
    int sample = scaled > 32767.0f ? 32767 : scaled < -32768.0f ? -32768 : (int) scaled;
    dst[0] = (jbyte) (sample & 0xff);
    dst[1] = (jbyte) ((sample >> 8) & 0xff);
}

JNIEXPORT jlong JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nOpenMemory(JNIEnv *env, jclass cls, jobject buffer, jint length,
                                                     jintArray error) {
    (void) cls;
    const unsigned char *data = direct(env, buffer, 0);
    int err = VORBIS_unexpected_eof;
    stb_vorbis *f = data == NULL ? NULL : stb_vorbis_open_memory(data, length, &err, NULL);
    (*env)->SetIntArrayRegion(env, error, 0, 1, (const jint *) &err);
    return (jlong) (intptr_t) f;
}

/* result[0] = bytes consumed, result[1] = error. */
JNIEXPORT jlong JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nOpenPushdata(JNIEnv *env, jclass cls, jobject buffer, jint position,
                                                       jint length, jintArray result) {
    (void) cls;
    const unsigned char *data = direct(env, buffer, position);
    jint out[2] = { 0, VORBIS_unexpected_eof };
    int used = 0, err = VORBIS_unexpected_eof;
    stb_vorbis *f = data == NULL ? NULL : stb_vorbis_open_pushdata(data, length, &used, &err, NULL);
    out[0] = f != NULL ? used : 0;
    out[1] = f != NULL ? VORBIS__no_error : err;
    (*env)->SetIntArrayRegion(env, result, 0, 2, out);
    return (jlong) (intptr_t) f;
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nSampleRate(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    return (jint) stb_vorbis_get_info(sv(handle)).sample_rate;
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nChannels(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    return (jint) stb_vorbis_get_info(sv(handle)).channels;
}

JNIEXPORT jlong JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nLengthInSamples(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    return (jlong) stb_vorbis_stream_length_in_samples(sv(handle));
}

JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nError(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    return (jint) stb_vorbis_get_error(sv(handle));
}

/* Decode interleaved 16-bit LE PCM straight into dst. @return frames, 0 at EOF. */
JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nReadS16(JNIEnv *env, jclass cls, jlong handle, jint channels,
                                                  jbyteArray dst, jint offset, jint maxFrames) {
    (void) cls;
    short pcm[8192];
    int frameShorts = channels > 0 ? channels : 1;
    int limit = maxFrames * frameShorts;
    if (limit > (int) (sizeof(pcm) / sizeof(pcm[0]))) limit = (int) (sizeof(pcm) / sizeof(pcm[0]));
    limit -= limit % frameShorts;
    if (limit <= 0) return 0;
    int frames = stb_vorbis_get_samples_short_interleaved(sv(handle), channels, pcm, limit);
    if (frames > 0) {
        /* Every supported host is little-endian: the shorts are already 16-bit LE. */
        (*env)->SetByteArrayRegion(env, dst, offset, frames * frameShorts * 2, (const jbyte *) pcm);
    }
    return frames;
}

/*
 * Decode one pushdata frame into dst as interleaved 16-bit LE PCM.
 * result[0] = frames, result[1] = channels, result[2] = error (-1 when dst is too small).
 * @return bytes consumed from the input block.
 */
JNIEXPORT jint JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nDecodeFramePushdata(JNIEnv *env, jclass cls, jlong handle,
                                                              jobject buffer, jint position, jint length,
                                                              jbyteArray dst, jintArray result) {
    (void) cls;
    stb_vorbis *f = sv(handle);
    const unsigned char *data = direct(env, buffer, position);
    jint out[3] = { 0, 0, VORBIS__no_error };
    int channels = 0, samples = 0;
    float **planes = NULL;
    int used = data == NULL ? 0 : stb_vorbis_decode_frame_pushdata(f, data, length, &channels, &planes, &samples);
    out[2] = stb_vorbis_get_error(f);
    if (samples > 0 && planes != NULL) {
        jsize capacity = (*env)->GetArrayLength(env, dst);
        jlong bytes = (jlong) samples * channels * 2;
        if (bytes > capacity) {
            out[2] = -1;
        } else {
            jbyte *pcm = (*env)->GetPrimitiveArrayCritical(env, dst, NULL);
            if (pcm != NULL) {
                for (int c = 0; c < channels; c++) {
                    jbyte *p = pcm + (size_t) c * 2;
                    for (int s = 0; s < samples; s++, p += (size_t) channels * 2) put_s16(p, planes[c][s]);
                }
                (*env)->ReleasePrimitiveArrayCritical(env, dst, pcm, 0);
                out[0] = samples;
                out[1] = channels;
            }
        }
    }
    (*env)->SetIntArrayRegion(env, result, 0, 3, out);
    return used;
}

JNIEXPORT jboolean JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nSeek(JNIEnv *env, jclass cls, jlong handle, jlong sample) {
    (void) env; (void) cls;
    return stb_vorbis_seek(sv(handle), (unsigned int) sample) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_dev_t1m3_qplayer_kmp_audio_StbVorbis_nClose(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    if (handle != 0) stb_vorbis_close(sv(handle));
}

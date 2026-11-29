/*
 * JNI bridge for desktop local-file decoding. libavformat owns demuxing,
 * libavcodec decodes audio, and libswresample converts it to the PCM format
 * consumed by the desktop audio backend. No callbacks into Java are needed.
 */
#include <jni.h>
#include <errno.h>
#include <stdint.h>
#include <string.h>

#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/avconfig.h>
#include <libavutil/channel_layout.h>
#include <libavutil/common.h>
#include <libavutil/dict.h>
#include <libavutil/error.h>
#include <libavutil/mathematics.h>
#include <libavutil/mem.h>
#include <libavutil/samplefmt.h>
#include <libswresample/swresample.h>

#define PCM_FRAMES 4096
#define MAX_INPUT_CHANNELS 64 /* libswresample's channel limit */
#define JNI_PCM(name) Java_dev_t1m3_qplayer_kmp_audio_FfmpegPcmSource_##name

static const AVRational milliseconds = {1, 1000};

typedef struct {
    AVIOContext *io;
    AVFormatContext *format;
    AVStream *stream;
    AVCodecContext *codec;
    AVPacket *packet;
    AVFrame *frame;
    SwrContext *swr;
    AVChannelLayout input_layout;
    int input_rate;
    int input_format;
    int input_offset;
    int rate;
    int channels;
    int drain_sent;
    int decoder_eof;
    int64_t origin;              /* Track start in stream time base. */
    int64_t position;           /* End of current PCM chunk, in output samples. */
    int positioned;
    int seek_needs_timestamp;
    const uint8_t *pcm;
    int pcm_offset;
    int pcm_size;
    int16_t converted[PCM_FRAMES * 2];
} ffmpeg_pcm;

static void close_pcm(ffmpeg_pcm *d) {
    swr_free(&d->swr);
    av_channel_layout_uninit(&d->input_layout);
    av_frame_free(&d->frame);
    av_packet_free(&d->packet);
    avcodec_free_context(&d->codec);
    avformat_close_input(&d->format);
    avio_closep(&d->io);         /* AVFMT_FLAG_CUSTOM_IO leaves this to us. */
    av_free(d);
}

static int deny_secondary_io(AVFormatContext *s, AVIOContext **pb, const char *url,
                             int flags, AVDictionary **options) {
    (void)s;
    (void)pb;
    (void)url;
    (void)flags;
    (void)options;
    return AVERROR(EACCES);
}

/* Receive first, then send only when the decoder needs input. At EOF send a
 * NULL packet once and receive all remaining frames before draining swr. */
static int receive_frame(ffmpeg_pcm *d) {
    for (;;) {
        int ret = avcodec_receive_frame(d->codec, d->frame);
        if (ret != AVERROR(EAGAIN)) return ret;
        if (d->drain_sent) return AVERROR_BUG;

        do {
            ret = av_read_frame(d->format, d->packet);
            if (ret < 0 || d->packet->stream_index == d->stream->index) break;
            av_packet_unref(d->packet);
        } while (1);

        if (ret == AVERROR_EOF) {
            if (d->io->error < 0) return d->io->error;
            ret = avcodec_send_packet(d->codec, NULL);
            d->drain_sent = 1;
        } else if (ret >= 0) {
            ret = avcodec_send_packet(d->codec, d->packet);
            av_packet_unref(d->packet);
        }
        if (ret < 0) return ret;
    }
}

static int configure_input(ffmpeg_pcm *d) {
    const AVFrame *f = d->frame;
    if (f->sample_rate <= 0 || !av_channel_layout_check(&f->ch_layout) ||
        f->ch_layout.nb_channels > MAX_INPUT_CHANNELS || !av_get_bytes_per_sample(f->format))
        return AVERROR_INVALIDDATA;

    if (!d->rate) {
        d->rate = f->sample_rate;
        d->channels = f->ch_layout.nb_channels == 1 ? 1 : 2;
    }
    AVChannelLayout input = f->ch_layout;
    AVChannelLayout output;
    if (input.order == AV_CHANNEL_ORDER_UNSPEC) av_channel_layout_default(&input, input.nb_channels);
    av_channel_layout_default(&output, d->channels);

    /* Packed S16 already in the output layout can be copied straight from
     * the referenced frame to Java. Mono planar S16 is identical to packed. */
    if (AV_HAVE_BIGENDIAN || f->sample_rate != d->rate ||
        av_channel_layout_compare(&input, &output) != 0 ||
        (f->format != AV_SAMPLE_FMT_S16 && !(d->channels == 1 && f->format == AV_SAMPLE_FMT_S16P))) {
        int ret = swr_alloc_set_opts2(&d->swr, &output, AV_SAMPLE_FMT_S16, d->rate,
                                      &input, f->format, f->sample_rate, 0, NULL);
        if (ret < 0) return ret;
        ret = swr_init(d->swr);
        if (ret < 0) return ret;
    }
    av_channel_layout_uninit(&d->input_layout);
    int ret = av_channel_layout_copy(&d->input_layout, &f->ch_layout);
    if (ret < 0) return ret;
    d->input_rate = f->sample_rate;
    d->input_format = f->format;
    return 0;
}

static int note_timestamp(ffmpeg_pcm *d) {
    AVRational samples = {1, d->rate};
    AVRational ticks = d->stream->time_base;
    int64_t pts = d->frame->best_effort_timestamp;
    if (pts == AV_NOPTS_VALUE) {
        /* A coarse seek without a timestamp cannot establish its landing.
         * The caller retries from the beginning and counts samples instead. */
        if (d->seek_needs_timestamp) return AVERROR(ENOSYS);
    } else {
        d->seek_needs_timestamp = 0;
        if (d->origin == AV_NOPTS_VALUE)
            d->origin = av_sat_sub64(pts, av_rescale_q(d->position, samples, ticks));
        int64_t start = av_rescale_q(av_sat_sub64(pts, d->origin), ticks, samples);
        if (start == INT64_MIN) return AVERROR_INVALIDDATA;
        if (d->swr) start = av_sat_sub64(start, swr_get_delay(d->swr, d->rate));
        /* Don't let rounding in a coarse container clock move the sample
         * cursor on every frame. Only reanchor across a discontinuity. */
        int64_t tolerance = av_rescale_q_rnd(1, ticks, samples, AV_ROUND_UP);
        int64_t delta = av_sat_sub64(start, d->position);
        if (!d->positioned || delta > tolerance || delta < -tolerance) d->position = start;
    }
    d->positioned = 1;
    return 0;
}

static int set_pcm(ffmpeg_pcm *d, const uint8_t *pcm, int frames) {
    d->pcm = pcm;
    d->pcm_size = frames * d->channels * 2;
    d->position = av_sat_add64(d->position, frames);
    return frames;
}

static int set_converted(ffmpeg_pcm *d, int frames) {
    if (frames <= 0) return frames;
    uint8_t *bytes = (uint8_t *)d->converted;
#if AV_HAVE_BIGENDIAN
    for (int i = 0; i < frames * d->channels * 2; i += 2) {
        uint8_t high = bytes[i];
        bytes[i] = bytes[i + 1];
        bytes[i + 1] = high;
    }
#endif
    return set_pcm(d, bytes, frames);
}

static int drain_swr(ffmpeg_pcm *d) {
    if (!d->swr) return 0;
    uint8_t *out = (uint8_t *)d->converted;
    return set_converted(d, swr_convert(d->swr, &out, PCM_FRAMES, NULL, 0));
}

static int convert_frame(ffmpeg_pcm *d) {
    const AVFrame *f = d->frame;
    int frames = FFMIN(f->nb_samples - d->input_offset, PCM_FRAMES);
    if (!d->swr) {
        const uint8_t *pcm = f->extended_data[0] + (size_t)d->input_offset * d->channels * 2;
        d->input_offset += frames;
        return set_pcm(d, pcm, frames);
    }
    /* Keep both our output and swr's internal queue bounded, including when
     * an input sample rate change requires upsampling. */
    for (;;) {
        int bound = swr_get_out_samples(d->swr, frames);
        if (bound < 0) return bound;
        if (bound <= PCM_FRAMES) break;
        frames /= 2;
        if (!frames) return AVERROR_INVALIDDATA;
    }
    const uint8_t *in[MAX_INPUT_CHANNELS];
    int planar = av_sample_fmt_is_planar(f->format);
    int planes = planar ? f->ch_layout.nb_channels : 1;
    size_t offset = (size_t)d->input_offset * av_get_bytes_per_sample(f->format);
    if (!planar) offset *= f->ch_layout.nb_channels;
    for (int i = 0; i < planes; i++) in[i] = f->extended_data[i] + offset;

    uint8_t *out = (uint8_t *)d->converted;
    int ret = swr_convert(d->swr, &out, PCM_FRAMES, in, frames);
    if (ret < 0) return ret;
    d->input_offset += frames;
    return set_converted(d, ret);
}

/* Produces one chunk, leaving any unread PCM and partially converted frame
 * in the handle. Zero means EOF, never merely a packet with no output yet. */
static int fill_pcm(ffmpeg_pcm *d) {
    d->pcm_offset = d->pcm_size = 0;
    for (;;) {
        if (d->decoder_eof) return drain_swr(d);
        if (d->input_offset >= d->frame->nb_samples) {
            av_frame_unref(d->frame);
            d->input_offset = 0;
            int ret = receive_frame(d);
            if (ret == AVERROR_EOF) {
                d->decoder_eof = 1;
                continue;
            }
            if (ret < 0) return ret;
            if (d->frame->nb_samples <= 0) continue;
        }
        if (d->input_offset == 0) {
            if (!d->input_rate || d->input_rate != d->frame->sample_rate || d->input_format != d->frame->format ||
                av_channel_layout_compare(&d->input_layout, &d->frame->ch_layout) != 0) {
                int ret = drain_swr(d);
                if (ret != 0) return ret;
                swr_free(&d->swr);
                ret = configure_input(d);
                if (ret < 0) return ret;
            }
            int ret = note_timestamp(d);
            if (ret < 0) return ret;
        }
        int ret = convert_frame(d);
        if (ret != 0) return ret;
    }
}

static int open_pcm(ffmpeg_pcm *d, const char *url) {
    const AVCodec *decoder;
    int ret = avio_open2(&d->io, url, AVIO_FLAG_READ, NULL, NULL);
    if (ret < 0) return ret;
    d->format = avformat_alloc_context();
    if (!d->format) return AVERROR(ENOMEM);
    d->format->pb = d->io;
    d->format->flags |= AVFMT_FLAG_CUSTOM_IO;
    d->format->io_open = deny_secondary_io;
    AVDictionary *opts = NULL;
    ret = av_dict_set(&opts, "protocol_whitelist", "file", 0);
    if (ret >= 0) ret = avformat_open_input(&d->format, url, NULL, &opts);
    av_dict_free(&opts);
    if (ret < 0) return ret;
    ret = avformat_find_stream_info(d->format, NULL);
    if (ret < 0) return ret;
    /* Cover art and video have a different media type even when attached to
     * the chosen audio file. Only a decodable audio stream is usable. */
    ret = av_find_best_stream(d->format, AVMEDIA_TYPE_AUDIO, -1, -1, &decoder, 0);
    if (ret < 0) return ret;
    d->stream = d->format->streams[ret];
    if (d->stream->disposition & AV_DISPOSITION_ATTACHED_PIC) return AVERROR_STREAM_NOT_FOUND;
    if (d->stream->time_base.num <= 0 || d->stream->time_base.den <= 0) return AVERROR_INVALIDDATA;
    for (unsigned i = 0; i < d->format->nb_streams; i++) {
        if (d->format->streams[i] != d->stream) d->format->streams[i]->discard = AVDISCARD_ALL;
    }
    d->origin = d->stream->start_time;
    d->codec = avcodec_alloc_context3(decoder);
    d->frame = av_frame_alloc();
    d->packet = av_packet_alloc();
    if (!d->codec || !d->frame || !d->packet) return AVERROR(ENOMEM);
    ret = avcodec_parameters_to_context(d->codec, d->stream->codecpar);
    if (ret < 0) return ret;
    d->codec->pkt_timebase = d->stream->time_base;
    d->codec->max_samples = 8 * 1024 * 1024;
    ret = avcodec_open2(d->codec, decoder, NULL);
    if (ret < 0) return ret;
    /* Prime the actual output format rather than trusting the container's
     * sample rate (e.g. implicit AAC SBR). Keep this first PCM for read(). */
    ret = fill_pcm(d);
    return ret == 0 ? AVERROR_INVALIDDATA : ret;
}

JNIEXPORT jlong JNICALL JNI_PCM(nOpen)(JNIEnv *env, jclass cls, jbyteArray path, jlongArray info) {
    (void)cls;
    jsize len = (*env)->GetArrayLength(env, path);
    char *url = av_malloc((size_t)len + sizeof("file:"));
    ffmpeg_pcm *d = av_mallocz(sizeof(*d));
    int ret = AVERROR(ENOMEM);
    jlong props[3] = {0};
    if (url && d) {
        memcpy(url, "file:", 5);
        (*env)->GetByteArrayRegion(env, path, 0, len, (jbyte *)(url + 5));
        url[5 + (size_t)len] = '\0';
        if (!(*env)->ExceptionCheck(env)) ret = open_pcm(d, url);
    }
    av_free(url);
    if (ret < 0) {
        if (d) close_pcm(d);
        if (!(*env)->ExceptionCheck(env)) {
            props[0] = ret;
            (*env)->SetLongArrayRegion(env, info, 0, 1, props);
        }
        return 0;
    }
    props[0] = d->rate;
    props[1] = d->channels;
    if (d->stream->duration > 0)
        props[2] = av_rescale_q(d->stream->duration, d->stream->time_base, milliseconds);
    else if (d->format->duration > 0)
        props[2] = av_rescale_q(d->format->duration, AV_TIME_BASE_Q, milliseconds);
    if (props[2] < 0) props[2] = 0;
    (*env)->SetLongArrayRegion(env, info, 0, 3, props);
    if ((*env)->ExceptionCheck(env)) {
        close_pcm(d);
        return 0;
    }
    return (jlong)(intptr_t)d;
}

JNIEXPORT jint JNICALL JNI_PCM(nRead)(JNIEnv *env, jclass cls, jlong handle,
                                       jbyteArray dst, jint off, jint len) {
    (void)cls;
    ffmpeg_pcm *d = (ffmpeg_pcm *)(intptr_t)handle;
    if (d->pcm_offset == d->pcm_size) {
        int ret = fill_pcm(d);
        if (ret <= 0) return ret;
    }
    int bytes = FFMIN(len, d->pcm_size - d->pcm_offset);
    (*env)->SetByteArrayRegion(env, dst, off, bytes, (const jbyte *)(d->pcm + d->pcm_offset));
    d->pcm_offset += bytes;
    return bytes;
}

static int reset_at(ffmpeg_pcm *d, int64_t ts, int require_timestamp) {
    int ret = av_seek_frame(d->format, d->stream->index, ts, AVSEEK_FLAG_BACKWARD);
    if (ret < 0) return ret;
    avcodec_flush_buffers(d->codec);
    av_frame_unref(d->frame);
    swr_free(&d->swr);
    d->input_rate = d->input_offset = 0;
    d->drain_sent = d->decoder_eof = 0;
    d->positioned = d->pcm_offset = d->pcm_size = 0;
    d->position = 0;
    d->seek_needs_timestamp = require_timestamp;
    return 0;
}

static jlong landed_ms(int64_t sample, int rate) {
    return av_rescale_rnd(FFMAX(sample, 0), 1000, rate, AV_ROUND_DOWN);
}

JNIEXPORT jlong JNICALL JNI_PCM(nSeek)(JNIEnv *env, jclass cls, jlong handle, jlong ms, jboolean to_end) {
    (void)env;
    (void)cls;
    ffmpeg_pcm *d = (ffmpeg_pcm *)(intptr_t)handle;
    int64_t target = av_rescale_rnd(ms, d->rate, 1000, AV_ROUND_UP);
    if (target < 0) target = INT64_MAX;
    /* Decode some packets before the target to warm up codecs with overlap
     * or a bit reservoir; seek_preroll can request more. */
    int64_t earliest = FFMAX(0, target - FFMAX(d->rate / 4, d->codec->seek_preroll));
    int64_t origin = d->origin == AV_NOPTS_VALUE ? 0 : d->origin;
    int64_t hint = av_rescale_q(earliest, (AVRational){1, d->rate}, d->stream->time_base);
    int coarse = d->origin != AV_NOPTS_VALUE && hint > 0;
    int ret = coarse ? reset_at(d, av_sat_add64(origin, hint), 1) : reset_at(d, origin, 0);
    if (coarse && ret < 0) {
        coarse = 0;
        ret = reset_at(d, origin, 0);
    }
    if (ret < 0) return ret;
    for (;;) {
        int frames = fill_pcm(d);
        if (coarse && d->seek_needs_timestamp && (frames == AVERROR(ENOSYS) || frames == 0)) {
            coarse = 0;
            ret = reset_at(d, origin, 0);
            if (ret < 0) return ret;
            continue;
        }
        if (frames < 0) return frames;
        if (frames == 0) return landed_ms(d->position, d->rate);
        if (!to_end && target < d->position) {
            int64_t start = d->position - frames;
            int64_t actual = FFMAX(start, target);
            d->pcm_offset = (int)(actual - start) * d->channels * 2;
            return landed_ms(actual, d->rate);
        }
    }
}

JNIEXPORT void JNICALL JNI_PCM(nClose)(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    close_pcm((ffmpeg_pcm *)(intptr_t)handle);
}

JNIEXPORT jstring JNICALL JNI_PCM(nError)(JNIEnv *env, jclass cls, jint err) {
    (void)cls;
    char text[AV_ERROR_MAX_STRING_SIZE];
    av_strerror(err, text, sizeof(text));
    return (*env)->NewStringUTF(env, text);
}

/* vbench: software video decode benchmark for the MIB2 radio (QNX 6.5, ARMv7).
 * Decodes each given file with 1 and 2 threads as fast as possible and
 * writes frames/s, CPU use and frame-time statistics to a log file.
 * Usage: vbench <logfile> <file> [file...]
 */
#include <stdio.h>
#include <stdarg.h>
#include <unistd.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <sys/time.h>
#include <sys/resource.h>
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libavutil/cpu.h>

static FILE *lg;

static double now(void)
{
    struct timeval tv;
    gettimeofday(&tv, NULL);
    return tv.tv_sec + tv.tv_usec / 1e6;
}

static double cpu(void)
{
    struct rusage ru;
    if (getrusage(RUSAGE_SELF, &ru) != 0)
        return 0;
    return ru.ru_utime.tv_sec + ru.ru_utime.tv_usec / 1e6 +
           ru.ru_stime.tv_sec + ru.ru_stime.tv_usec / 1e6;
}

static void out(const char *fmt, ...)
{
    va_list ap;
    va_start(ap, fmt);
    vfprintf(lg, fmt, ap);
    va_end(ap);
    fflush(lg);
    fsync(fileno(lg));
}

static int cmpd(const void *a, const void *b)
{
    double x = *(const double *)a, y = *(const double *)b;
    return x < y ? -1 : x > y;
}

#define MAXF 4096

static void run(const char *path, int threads, int slice)
{
    AVFormatContext *fc = NULL;
    AVCodecContext *cc = NULL;
    AVCodec *codec;
    AVPacket *pkt = av_packet_alloc();
    AVFrame *fr = av_frame_alloc();
    static double ft[MAXF];
    int vs, n = 0, err = 0, eof = 0;
    double t0, t1, c0, c1, tp, sum = 0;
    unsigned chk = 0;

    if (avformat_open_input(&fc, path, NULL, NULL) < 0) {
        out("ERR open %s\n", path);
        goto end;
    }
    avformat_find_stream_info(fc, NULL);
    vs = av_find_best_stream(fc, AVMEDIA_TYPE_VIDEO, -1, -1, &codec, 0);
    if (vs < 0 || !codec) {
        out("ERR no decoder for %s\n", path);
        goto end;
    }
    cc = avcodec_alloc_context3(codec);
    avcodec_parameters_to_context(cc, fc->streams[vs]->codecpar);
    cc->thread_count = threads;
    if (threads > 1) {
        /* frame threads add (threads-1) frames of delay; slice threads none */
        cc->thread_type = slice ? FF_THREAD_SLICE : FF_THREAD_FRAME;
    } else {
        cc->flags |= AV_CODEC_FLAG_LOW_DELAY;
    }
    if (avcodec_open2(cc, codec, NULL) < 0) {
        out("ERR open codec %s\n", codec->name);
        goto end;
    }
    out("start %s thr=%d/%s\n", codec->name, threads, slice ? "slice" : "frame");
    t0 = now();
    c0 = cpu();
    tp = t0;
    while (!eof) {
        int r = av_read_frame(fc, pkt);
        if (r < 0) {
            eof = 1;
            avcodec_send_packet(cc, NULL);
        } else if (pkt->stream_index == vs) {
            if (avcodec_send_packet(cc, pkt) < 0)
                err++;
        }
        if (r >= 0)
            av_packet_unref(pkt);
        while (avcodec_receive_frame(cc, fr) == 0) {
            double t = now();
            if (n < MAXF)
                ft[n] = t - tp;
            tp = t;
            {
                /* sparse checksum over luma and chroma to compare with the PC */
                int x, y, pl;
                for (pl = 0; pl < 3 && fr->data[pl]; pl++) {
                    int w = pl ? fr->width / 2 : fr->width, h = pl ? fr->height / 2 : fr->height;
                    for (y = 0; y < h; y += 8)
                        for (x = 0; x < w; x += 16)
                            chk = chk * 31 + fr->data[pl][fr->linesize[pl] * y + x];
                }
            }
            n++;
            av_frame_unref(fr);
        }
    }
    t1 = now();
    c1 = cpu();
    if (n > 0 && t1 > t0) {
        int m = n < MAXF ? n : MAXF, i;
        double p50, p99, mx;
        for (i = 0; i < m; i++)
            sum += ft[i];
        qsort(ft, m, sizeof ft[0], cmpd);
        p50 = ft[m / 2];
        p99 = ft[(m * 99) / 100];
        mx = ft[m - 1];
        out("%-5s %dx%d thr=%d/%s frames=%d err=%d fps=%.1f cpu=%.0f%% ms/frame med=%.1f p99=%.1f max=%.1f chk=%08x\n",
            codec->name, cc->width, cc->height, threads, slice ? "slice" : "frame",
            n, err, n / (t1 - t0), 100.0 * (c1 - c0) / (t1 - t0),
            p50 * 1e3, p99 * 1e3, mx * 1e3, chk);
    } else {
        out("ERR %s: no frames decoded\n", path);
    }
end:
    av_frame_free(&fr);
    av_packet_free(&pkt);
    if (cc)
        avcodec_free_context(&cc);
    if (fc)
        avformat_close_input(&fc);
}

int main(int argc, char **argv)
{
    int i, f;
    if (argc < 3) {
        fprintf(stderr, "usage: vbench <logfile> <file> [file...]\n");
        return 2;
    }
    lg = strcmp(argv[1], "-") ? fopen(argv[1], "a") : stdout;
    if (!lg)
        return 1;
    av_log_set_level(AV_LOG_ERROR);
    f = av_get_cpu_flags();
    out("vbench 2 lavc %s cpuflags=0x%x neon=%d vfpv3=%d cpus=%d\n",
        LIBAVCODEC_IDENT, f, !!(f & AV_CPU_FLAG_NEON), !!(f & AV_CPU_FLAG_VFPV3), av_cpu_count());
    for (i = 2; i < argc; i++) {
        run(argv[i], 1, 0);
        run(argv[i], 2, 0);
        run(argv[i], 2, 1);
    }
    out("vbench done\n");
    return 0;
}

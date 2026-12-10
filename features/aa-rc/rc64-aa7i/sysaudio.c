/* RC63 sysaudio=1: own SYSTEM_AUDIO channel for the phone (wish list item 5, Daniel
 * 09.12.2026 F5 c: "eigenen System-Audiokanal bauen, AP-Protection strikt beachten").
 *
 * VW's AndroidAuto offers two AudioSinks (media 48000/16/2 type 3, guidance 16000/16/1
 * type 1). Without a SYSTEM_AUDIO sink the phone mixes its system sounds (clicks,
 * notification and assistant tones) into the media stream itself. Here a third lib
 * AudioSink is built with the OEM's own constructor and registered like radio.c does
 * with every GalReceiver:
 *   0x1217e8  AudioSink ctor (obj, u8 service id, GalReceiver*), 76 bytes, OEM copy of
 *             the inline lib constructor (MediaSinkBase 0x1215d8 + vptr AudioSink)
 *   +0x14 media codec type = 1 (AUDIO PCM), +0x1c max unacked frames = 4,
 *   +0x48 AudioStreamType = 2 (SYSTEM_AUDIO), +0x30/+0x34 shared_ptr<IAudioSinkCallbacks>
 *   {int *refcount, callbacks *} (OEM 0x1281e4 / 0x12817c layout), refcount never 0
 *   PLT 0x104b54 AudioSink::addSupportedConfiguration(16000, 16, 1)
 *   PLT 0x104df4 GalReceiver::registerService -> the lib adds the service to the SDR
 *   PLT 0x1048cc MediaSinkBase::ackFrames(sink, session, n)
 * Callback vtable (lib AudioSink 0x6dc34..0x6dcfc, byte offsets):
 *   +0x08 (session, u64) log only   +0x0c dataAvailable(session, u64 ts, shared_ptr *,
 *   u8 *data, u32 len)   +0x10 codecConfig(data, len)   +0x14 setup(codec) -> 0 = ok
 *   +0x18 playbackStart(session)    +0x1c playbackStop(session)
 *
 * Way to the speaker (no new VW audio source: /extbin/apps/bin/AudioManager must not be
 * created, AP protection): the PCM goes into a ring (16 kHz mono, 1 s) and is mixed in
 * place into the AA media data (48 kHz stereo, rx_media_data, vtable 0x175d7c) or, when
 * no media ran in the last 300 ms, into the guidance data (rx_guid_data, 0x175de4,
 * 16 or 48 kHz mono). Both OEM callbacks get the mixed buffer, nothing else changes.
 * Without AA media or a prompt playing (e.g. VW FM only) the system sound is dropped
 * (counted as drop=); with sysaudio=0 the phone mixes as before.
 * Every frame is acked at once (ackFrames n=1), so the phone never stalls.
 * Log <card>/mods/log/sysaudio.log: B/R registration, O setup/start/stop, S every 10 s.
 * All ARM code, no static variables. */
#ifndef PIPE_HOST_TEST
#define SA_CTOR      ((void (*)(void *, u32, void *))0x1217e8)
#define SA_ADDCFG    ((int (*)(void *, u32, u32, u32))0x104b54)
#define SA_ACK       ((int (*)(void *, int, u32))0x1048cc)
#define SA_OBJ_SIZE  76
#define SA_RING      16384u            /* samples, power of two, ~1 s at 16 kHz */
#define SA_KEEP      3200u             /* max backlog when mixing: 200 ms */
#define SA_LIVE_US   300000u           /* media/guidance counts as running for 300 ms */
#define SA_STALE_US  500000u           /* ring content older than 500 ms is thrown away */

typedef struct sa_state sa_state;
typedef struct {
    const u32 *vt;                     /* IAudioSinkCallbacks vptr */
    sa_state *s;
    void *sink;
} sa_cb;

struct sa_state {
    int fd;
    u32 sec0;
    void *gal;
    int refcount;                      /* shared_ptr refcount, never reaches 0 */
    u32 vt[8];
    volatile u32 wr, rd;               /* ring indices (free running) */
    volatile u32 media_us, guid_us;    /* now_us()|1 of the last media / guidance data */
    volatile u32 wr_us;                /* now_us() of the last system sound written to the ring */
    u32 phase;                         /* 16k -> 48k position 0..2 */
    u32 frames, bytes, drop, mixm, mixg, starts, last_s;
    short ring[SA_RING];
    char line[128];
};

static const char sa_default_log[] = "sysaudio.log";
static const char sa_head[] = "# aa-sysaudio v1 (RC63): SYSTEM_AUDIO sink 16000/16/1 | R id ok | O event | S frames bytes drop (no AA media/prompt running) mixm/mixg (samples mixed into media/guidance) starts\n";
static const char f_sareg[] = "%u.%03u R id=%d ok=%d gal=%x\n";
static const char f_saev[] = "%u.%03u O %s session=%d\n";
static const char f_sasum[] = "%u.%03u S frames=%u bytes=%u drop=%u mixm=%u mixg=%u starts=%u\n";
static const char sa_setup[] = "setup", sa_start[] = "start", sa_stop[] = "stop";

static sa_state *sa_get(void) { return (sa_state *)cfg_get()->sa; }

static void sa_log(sa_state *s, const char *fmt, u32 a, u32 b, u32 c, u32 d, u32 e, u32 f, u32 g)
{
    qnx_timespec ts;
    u32 sec = 0, ms = 0;
    int n;
    if (!s || s->fd < 0) return;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) {
        sec = ts.sec - s->sec0;
        ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
        if (ms > 999) ms = 999;
    }
    n = oem_snprintf(s->line, sizeof s->line, fmt, sec, ms, a, b, c, d, e, f, g);
    if (n > 0) oem_write(s->fd, s->line, n < (int)sizeof s->line ? (u32)n : sizeof s->line - 1);
}

static int sa_live(u32 t, u32 now) { return t && now - t < SA_LIVE_US; }

/* SD-77: summary every 10 s from whichever path runs (system data or AA media/guidance), so frames=0 is
 * visible when the phone opened the channel but never plays anything */
static void sa_sum(sa_state *s, u32 now)
{
    u32 l = s->last_s;
    if (now - l <= 10000000u) return;
    if (!__atomic_compare_exchange_n(&s->last_s, &l, now, 0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST)) return;   /* one thread per period */
    sa_log(s, f_sasum, s->frames, s->bytes, s->drop, s->mixm, s->mixg, s->starts, 0);
}

static short sa_sat(int v) { return (short)(v > 32767 ? 32767 : v < -32768 ? -32768 : v); }

/* ---- callbacks (lib receive thread of the system audio channel) ---- */
static int sa_nop(sa_cb *cb) { (void)cb; return 0; }
static int sa_cfg(sa_cb *cb, void *d, u32 n) { (void)cb; (void)d; (void)n; return 0; }
static int sa_setupcb(sa_cb *cb, int codec) { sa_log(cb->s, f_saev, (u32)sa_setup, (u32)codec, 0, 0, 0, 0, 0); return 0; }
static int sa_startcb(sa_cb *cb, int session) { ++cb->s->starts; sa_log(cb->s, f_saev, (u32)sa_start, (u32)session, 0, 0, 0, 0, 0); return 0; }
static int sa_stopcb(sa_cb *cb, int session) { sa_log(cb->s, f_saev, (u32)sa_stop, (u32)session, 0, 0, 0, 0, 0); return 0; }

__attribute__((used)) int sa_data(sa_cb *cb, int session, u32 ts_lo, u32 ts_hi, void *sp, const unsigned char *d, u32 len)
{
    sa_state *s = cb->s;
    u32 now = now_us(), i, n = len >> 1, wr = s->wr;
    (void)ts_lo; (void)ts_hi; (void)sp;
    ++s->frames;
    s->bytes += len;
    if (d && n && (sa_live(s->media_us, now) || sa_live(s->guid_us, now))) {
        for (i = 0; i < n; ++i) s->ring[(wr + i) & (SA_RING - 1)] = (short)(d[2 * i] | (d[2 * i + 1] << 8));
        if (wr + n - s->rd > SA_RING) s->rd = wr + n - SA_RING;   /* overrun: drop the oldest */
        s->wr_us = now;
        __atomic_store_n(&s->wr, wr + n, __ATOMIC_RELEASE);
    } else {
        s->drop += n;
    }
    SA_ACK(cb->sink, session, 1);
    sa_sum(s, now);
    return 0;
}

/* ---- mixers, called from the naked wrappers in front of the OEM callbacks ---- */
__attribute__((used)) void sa_mix_media(unsigned char *d, u32 len)
{
    sa_state *s = sa_get();
    u32 now, wr, rd, i, n, ph;
    int a, b, v;
    if (!s) return;
    now = now_us();
    s->media_us = now | 1u;
    sa_sum(s, now);
    wr = __atomic_load_n(&s->wr, __ATOMIC_ACQUIRE);
    rd = s->rd;
    if (rd != wr && now - s->wr_us > SA_STALE_US) { s->rd = wr; return; }   /* never play an old sound late */
    if (rd == wr || !d) return;
    if (wr - rd > SA_KEEP) rd = wr - SA_KEEP;
    n = len >> 2;                              /* 48 kHz stereo frames */
    ph = s->phase;
    a = rd != wr ? s->ring[rd & (SA_RING - 1)] : 0;
    for (i = 0; i < n && rd != wr; ++i) {
        b = rd + 1 != wr ? s->ring[(rd + 1) & (SA_RING - 1)] : a;
        v = ph == 0 ? a : ph == 1 ? ((2 * a + b) * 21846) >> 16 : ((a + 2 * b) * 21846) >> 16;   /* linear 16k -> 48k */
        {
            short *p = (short *)(d + 4 * i);
            p[0] = sa_sat(p[0] + v);
            p[1] = sa_sat(p[1] + v);
        }
        if (++ph == 3) { ph = 0; ++rd; a = b; }
    }
    s->phase = ph;
    s->mixm += i;
    s->rd = rd;
}

__attribute__((used)) void sa_mix_guid(unsigned char *d, u32 len)
{
    sa_state *s = sa_get();
    u32 now, wr, rd, i, n, up;
    if (!s) return;
    now = now_us();
    s->guid_us = now | 1u;
    sa_sum(s, now);
    if (sa_live(s->media_us, now) || !d) return;   /* media running: it carries the system sound */
    wr = __atomic_load_n(&s->wr, __ATOMIC_ACQUIRE);
    rd = s->rd;
    if (rd != wr && now - s->wr_us > SA_STALE_US) { s->rd = wr; return; }
    if (rd == wr) return;
    if (wr - rd > SA_KEEP) rd = wr - SA_KEEP;
    up = cfg_get()->guid_rate == 48000 ? 3 : 1;   /* guid48=1: 48 kHz mono, else 16 kHz */
    n = len >> 1;
    for (i = 0; i < n && rd != wr; ++i) {
        short *p = (short *)(d + 2 * i);
        int v = s->ring[rd & (SA_RING - 1)];
        *p = sa_sat(*p + v);
        if (up == 1 || ++s->phase == 3) { s->phase = 0; ++rd; }
    }
    s->mixg += i;
    s->rd = rd;
}

static void sa_gal(const struct cfg *c0, void *gal)
{
    struct cfg *c = (struct cfg *)c0;
    sa_state *s = (sa_state *)c->sa;
    unsigned char *o;
    sa_cb *cb;
    u32 i, id;
    int ok = 0;
    if (!c->num[K_SYSA]) return;
    if (!s) {
        qnx_timespec ts;
        s = (sa_state *)OEM_NEW(sizeof(sa_state));
        if (!s) return;
        for (i = 0; i < sizeof(sa_state); ++i) ((char *)s)[i] = 0;
        if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) s->sec0 = ts.sec;
        s->fd = log_open(0, sa_default_log);
        if (s->fd >= 0) oem_write(s->fd, sa_head, sizeof sa_head - 1);
        s->refcount = 0x10000000;
        s->vt[0] = s->vt[1] = s->vt[2] = (u32)sa_nop;
        s->vt[3] = (u32)sa_data;
        s->vt[4] = (u32)sa_cfg;
        s->vt[5] = (u32)sa_setupcb;
        s->vt[6] = (u32)sa_startcb;
        s->vt[7] = (u32)sa_stopcb;
        c->sa = s;
    }
    if (s->gal == gal) return;                 /* once per GalReceiver */
    o = (unsigned char *)OEM_NEW(SA_OBJ_SIZE);
    cb = (sa_cb *)OEM_NEW(sizeof(sa_cb));
    if (!o || !cb) return;
    for (i = 0; i < SA_OBJ_SIZE; ++i) o[i] = 0;
    cb->vt = s->vt;
    cb->s = s;
    cb->sink = o;
    SA_CTOR(o, NAV_FIRST_ID, gal);
    *(u32 *)(o + 0x14) = 1;                    /* MediaCodecType AUDIO PCM */
    *(u32 *)(o + 0x1c) = 4;                    /* max unacked frames */
    *(u32 *)(o + 0x48) = 2;                    /* AudioStreamType SYSTEM_AUDIO */
    *(int **)(o + 0x30) = &s->refcount;
    *(sa_cb **)(o + 0x34) = cb;
    SA_ADDCFG(o, 16000, 16, 1);
    for (id = NAV_FIRST_ID; id <= NAV_LAST_ID && !ok; ++id) {
        o[0xc] = (unsigned char)id;            /* ProtocolEndpointBase service id (MessageRouter::registerService reads +0xc) */
        ok = OEM_REGISTER(gal, o) != 0;
    }
    sa_log(s, f_sareg, ok ? id - 1 : 0, (u32)ok, (u32)gal, 0, 0, 0, 0);
    if (ok) s->gal = gal;
}
#else
static void sa_gal(const struct cfg *c, void *gal) { (void)c; (void)gal; }
#endif

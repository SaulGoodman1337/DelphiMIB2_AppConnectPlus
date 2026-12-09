/* RC14: RC13 pipeline.c (phone thread, 4f75d2d) plus copy_hook (copy=0..3),
 * cpy profiler column and gap = max (was sum). Based on aa-rc/rc9-profiler/pipeline.c.
 * RC9: RC7 two-slot decode/render pipeline (issue #27) plus an optional
 * profiler that logs one line per second to the SD card.
 *
 * Same logic as aa-rc/rc7-pipeline/pipeline.c, now compiled as Thumb-2 so
 * that the profiler fits into the OEM decode function bytes 0x126b88..0x126edb.
 * Included by aa.c after cfg.c (uses struct cfg / cfg_get()).
 *
 * Invariant (unchanged): the decoder never writes the slot the render thread
 * reads. decode -> wait previous render done -> hand slot to render thread -> flip.
 *
 * Profiler (config profile=1, log path profile_log=, default
 * /sdc1/mods/log/profile.log): the decode and render threads only add to
 * counters (two clock_gettime calls per measured step). A separate logger
 * thread wakes every second (delay(1000)), forms the deltas and appends one
 * text line with write(), so SD card latency never blocks decoding.
 * Off (default): no clock calls, no thread, no file.
 */
typedef struct { u32 w[4]; } sem_slot;   /* QNX sem_t is 8 bytes; 16 reserved */

/* AndroidAuto video object, offsets from static analysis (aa-output-buffer-selection.md) */
typedef struct {
    unsigned char ready;      /* +0x00 */
    unsigned char pad[3];
    u32 width;                /* +0x04 */
    u32 height;               /* +0x08 */
    u32 proxy;                /* +0x0c */
    unsigned char *in;        /* +0x10 */
    void *out1;               /* +0x14 */
    void *out2;               /* +0x18 */
    u32 in_cap;               /* +0x1c */
    u32 cap1;                 /* +0x20 */
    u32 cap2;                 /* +0x24 */
    u32 counter;              /* +0x28 */
    u32 unk2c;                /* +0x2c */
    u32 in_len;               /* +0x30 */
} video_obj;

typedef struct { u32 counter; void *in; u32 len; void *out; u32 cap; } vp_request;
typedef struct { u32 sec; long nsec; } qnx_timespec;   /* time_t is 32 bit on QNX 6.5 ARM */

/* Existing OEM code (ELF VAs of OEM SHA-256 797264de...1e0), called through
 * pointers so that blx switches from Thumb to ARM. Host tests define their own. */
#ifndef PIPE_HOST_TEST
#define oem_memcpy         ((void *(*)(void *, const void *, u32))0x104944)
#define oem_sem_init       ((int (*)(sem_slot *, int, u32))0x10480c)
#define oem_sem_wait       ((int (*)(sem_slot *))0x105214)
#define oem_sem_post       ((int (*)(sem_slot *))0x105058)
#define oem_pthread_create ((int (*)(u32 *, const void *, void *(*)(void *), void *))0x104cf8)
#define oem_vp_decode      ((int (*)(u32, vp_request *, u32 *, u32))0x13ed00)
#define oem_render         ((void (*)(void *, u32, u32))0x11d36c)
#define oem_flush          ((int (*)(void *))0x126864)
#define oem_uninit         ((int (*)(u32))0x13e47c)
#define oem_blank          ((void (*)(int, int))0x11d124)
#define oem_win_cleanup    ((void (*)(void))0x11cfb8)
#define oem_clock_gettime  ((int (*)(int, qnx_timespec *))0x1048b4)
#define oem_write_raw      ((int (*)(int, const void *, u32))0x104d04)
static int lb_write(int fd, const void *buf, u32 n);   /* RC45 logbuf.c */
static void cpu_pin(void);               /* RC45 crash.c */
static void jit_frame(unsigned long long ts, u32 len);   /* RC47 jitter.c */
static void pl_frame(void);                              /* RC64 plat.c */
static void tl_frame(u32 len);                           /* RC60 tlat.c */
static void vis_up(void);                /* RC48 vis.c */
static void vis_down(void);
static void vis_start(void);
static void vis_focus(int mode);         /* RC49 */
void vk_session(void);                   /* RC61 six.c */
void vk_tick(void);                      /* RC61 six.c */
static void lb_reg(int fd);
#define oem_write          lb_write
#define oem_snprintf       ((int (*)(char *, u32, const char *, ...))0x104af4)
#define oem_delay          ((unsigned (*)(unsigned))0x104adc)
#define oem_attr_init            ((int (*)(void *))0x1049bc)
#define oem_attr_setinheritsched ((int (*)(void *, int))0x10489c)
#define oem_attr_setschedpolicy  ((int (*)(void *, int))0x104e54)
#define oem_attr_setschedparam   ((int (*)(void *, const void *))0x10486c)
#define oem_create_window_buffers  ((int (*)(void *, int))0x1050d0)
#define oem_set_window_property_iv ((int (*)(void *, int, const int *))0x104fd4)
#else
void *oem_memcpy(void *d, const void *s, u32 n);
int oem_sem_init(sem_slot *s, int pshared, u32 value);
int oem_sem_wait(sem_slot *s);
int oem_sem_post(sem_slot *s);
int oem_pthread_create(u32 *tid, const void *attr, void *(*fn)(void *), void *arg);
int oem_vp_decode(u32 proxy, vp_request *req, u32 *resp, u32 timeout);
void oem_render(void *pixels, u32 width, u32 height);
int oem_flush(void *obj);
int oem_uninit(u32 proxy);
void oem_blank(int w, int h);
void oem_win_cleanup(void);
int oem_clock_gettime(int id, qnx_timespec *ts);
int oem_write(int fd, const void *buf, u32 n);
#define lb_reg(fd) ((void)0)
#define cpu_pin() ((void)0)
int oem_snprintf(char *buf, u32 n, const char *fmt, ...);
unsigned oem_delay(unsigned ms);
#endif

#define PIPE
#define QNX_CLOCK_MONOTONIC 2
#ifndef PIPE_HOST_TEST
static void EV(u32 kind, u32 a, u32 b, u32 c, u32 d);   /* RC22 crash.c */
static void cr_dec(void *o, u32 in_len, u32 in_cap, u32 in, u32 len);
static void cr_post(void);
#else
#define cr_dec(o, a, b, c, d) ((void)0)
#define cr_post() ((void)0)
#endif
#define QNX_LOG_FLAGS (0x1 | 0x8 | 0x100)   /* O_WRONLY | O_APPEND | O_CREAT */

/* State in the zero-initialised RW extension (p_memsz grown, see builder). */
typedef struct {
    sem_slot job, done;
    int inited;          /* 0 = not yet, 1 = thread running, -1 = setup failed */
    u32 next;
    void *job_ptr;
    u32 job_w, job_h;
    u32 tid;
} pipe_state;
extern pipe_state pipe;

enum { P_FRAMES, P_NOPIC, P_BYTES, P_DEC, P_WAIT, P_REN, P_CPY, P_LAT, P_SUMS,
       P_DEC_MAX = P_SUMS, P_WAIT_MAX, P_REN_MAX, P_CPY_MAX, P_LAT_MAX, P_GAP_MAX, P_N };
typedef struct {
    int on;              /* 0 = not checked, 1 = running, -1 = off */
    int fd;
    u32 tid, last_in, seconds;
    u32 v[P_N];          /* sums: monotonic; maxima: reset by the logger */
    u32 prev[P_SUMS];
    u32 job_t0;          /* RC17: arrival time of the frame handed to the render thread */
    int win_rc, vsync_rc, prio_rc;  /* RC17: results of the window/thread settings */
    char line[148];
} prof_state;
extern prof_state prof;
#ifndef PIPE_HOST_TEST
_Static_assert(sizeof(prof_state) <= 0x114, "aa.ld prof size");
_Static_assert(sizeof(pipe_state) <= 0x38, "aa.ld pipe size");
#endif

static const char prof_default_log[] = "profile.log";

/* RC18 stream trace (profile=1): per video packet, walk the Annex-B NAL units
 * up to the first slice. Counts I/P/B pictures, IDR, bytes in I pictures, the
 * largest packet and packets without a slice. SPS fields (profile, level,
 * size, cropping, reference frames, POC type, VUI) are kept and the logger
 * prints them whenever a different SPS arrives. Decode thread writes,
 * logger exchanges counters (diagnostic only, a torn SPS line is harmless). */
enum { S_I, S_P, S_B, S_IDR, S_IBYTES, S_FMAX, S_NOSLICE, S_N };
typedef struct {
    u32 c[S_N];
    u32 sps_gen, sps_shown;
    unsigned char prof_idc, cs, level, poc, refs, vui, mbs_only, chroma;
    unsigned short cw, ch, dw, dh;
} stream_state;
extern stream_state stream;
#ifndef PIPE_HOST_TEST
_Static_assert(sizeof(stream_state) <= 0x34, "aa.ld stream size");
#endif

/* RC19 zero copy state, see zc_setup. */
enum { ZC_OK, ZC_LIB, ZC_WIN, ZC_SIZE, ZC_DESTROY, ZC_CREATE, ZC_PROP, ZC_ATTACH, ZC_POST, ZC_TORN };
typedef struct {
    int state;           /* 0 = not tried, 1 = active, -1 = failed (copy=3 from then on) */
    int step;            /* ZC_* of the last attempt */
    u32 lib;             /* libscreen base */
    void *buf[2];
    u32 next;
    u32 gen, shown;      /* logger prints a "# zc" line when gen changes */
} zc_state;
extern zc_state zc;
#ifndef PIPE_HOST_TEST
_Static_assert(sizeof(zc_state) <= 0x20, "aa.ld zc size (RC20: media at zc+0x20)");
#endif

static const char zc_fmt[] = "# zc state=%d step=%d lib=%x buf=%x,%x\n";

typedef struct { const unsigned char *p, *end; u32 bit; int zeros; int bad; } bits;

static PIPE u32 bit1(bits *b)
{
    u32 v;
    if (b->p >= b->end) { b->bad = 1; return 0; }
    v = (*b->p >> (7 - b->bit)) & 1u;
    if (++b->bit == 8) {
        b->bit = 0;
        b->zeros = *b->p ? 0 : b->zeros + 1;
        ++b->p;
        if (b->zeros >= 2 && b->p < b->end && *b->p == 3) { ++b->p; b->zeros = 0; }  /* emulation prevention */
    }
    return v;
}

static PIPE u32 bitn(bits *b, int n)
{
    u32 v = 0;
    while (n-- > 0) v = (v << 1) | bit1(b);
    return v;
}

static PIPE u32 ue(bits *b)
{
    int lz = 0;
    while (!bit1(b) && !b->bad) if (++lz > 24) { b->bad = 1; return 0; }
    return ((1u << lz) - 1u) + bitn(b, lz);
}

static PIPE void scaling_skip(bits *b, int size)
{
    int last = 8, next = 8, j;
    for (j = 0; j < size && !b->bad; ++j) {
        if (next) {
            u32 u = ue(b);   /* se(v): magnitude only matters for next */
            int d = (u & 1u) ? (int)((u + 1u) >> 1) : -(int)(u >> 1);
            next = (last + d + 256) & 255;
        }
        if (next) last = next;
    }
}

static PIPE void parse_sps(const unsigned char *p, const unsigned char *end)
{
    bits b = { p, end, 0, 0, 0 };
    u32 pi, cs, lv, chroma = 1, poc, refs, mbw, mbh, only, crop, vui;
    u32 cl = 0, cr = 0, ct = 0, cb = 0, i;
    pi = bitn(&b, 8); cs = bitn(&b, 8); lv = bitn(&b, 8);
    ue(&b);                                         /* seq_parameter_set_id */
    if (pi == 100 || pi == 110 || pi == 122 || pi == 244 || pi == 44 ||
        pi == 83 || pi == 86 || pi == 118 || pi == 128 || pi == 138 || pi == 139 || pi == 134) {
        chroma = ue(&b);
        if (chroma == 3) bit1(&b);
        ue(&b); ue(&b); bit1(&b);                   /* bit depths, qpprime bypass */
        if (bit1(&b))
            for (i = 0; i < (chroma != 3 ? 8u : 12u); ++i)
                if (bit1(&b)) scaling_skip(&b, i < 6 ? 16 : 64);
    }
    ue(&b);                                         /* log2_max_frame_num_minus4 */
    poc = ue(&b);
    if (poc == 0) ue(&b);
    else if (poc == 1) {
        u32 n;
        bit1(&b); ue(&b); ue(&b);
        n = ue(&b);
        for (i = 0; i < n && i < 256 && !b.bad; ++i) ue(&b);
    }
    refs = ue(&b);
    bit1(&b);                                       /* gaps_in_frame_num_allowed */
    mbw = ue(&b) + 1;
    mbh = ue(&b) + 1;
    only = bit1(&b);
    if (!only) bit1(&b);
    bit1(&b);                                       /* direct_8x8_inference */
    crop = bit1(&b);
    if (crop) { cl = ue(&b); cr = ue(&b); ct = ue(&b); cb = ue(&b); }
    vui = bit1(&b);
    if (b.bad || mbw > 255 || mbh > 255) return;
    {   /* 4:2:0 crop units: 2 horizontally, 2 * (2 - frame_mbs_only) vertically */
        u32 cw = mbw * 16, ch = mbh * 16 * (2 - only);
        u32 ux = (chroma == 1 || chroma == 2) ? 2 : 1, uy = (chroma == 1 ? 2 : 1) * (2 - only);
        u32 dw = cw - ux * (cl + cr), dh = ch - uy * (ct + cb);
        if (stream.sps_gen && stream.prof_idc == pi && stream.cs == cs && stream.level == lv &&
            stream.poc == poc && stream.refs == refs && stream.vui == vui && stream.mbs_only == only &&
            stream.chroma == chroma && stream.cw == cw && stream.ch == ch && stream.dw == dw && stream.dh == dh)
            return;                                 /* same SPS as before */
        stream.prof_idc = (unsigned char)pi; stream.cs = (unsigned char)cs; stream.level = (unsigned char)lv;
        stream.poc = (unsigned char)poc; stream.refs = (unsigned char)refs; stream.vui = (unsigned char)vui;
        stream.mbs_only = (unsigned char)only; stream.chroma = (unsigned char)chroma;
        stream.cw = (unsigned short)cw; stream.ch = (unsigned short)ch;
        stream.dw = (unsigned short)dw; stream.dh = (unsigned short)dh;
    }
    __atomic_store_n(&stream.sps_gen, stream.sps_gen + 1, __ATOMIC_RELEASE);
}

static PIPE void sadd(int i, u32 v)
{
    __atomic_fetch_add(&stream.c[i], v, __ATOMIC_RELAXED);
}

/* Decode thread, profile=1 only. */
static PIPE void stream_scan(const unsigned char *d, u32 len)
{
    const unsigned char *p = d, *end = d + len;
    if (len > __atomic_load_n(&stream.c[S_FMAX], __ATOMIC_RELAXED))
        __atomic_store_n(&stream.c[S_FMAX], len, __ATOMIC_RELAXED);
    for (;;) {
        const unsigned char *nal, *q;
        u32 type;
        while (p + 3 <= end && !(p[0] == 0 && p[1] == 0 && p[2] == 1)) ++p;
        if (p + 4 > end) break;
        nal = p + 3;
        type = nal[0] & 0x1fu;
        if (type == 1 || type == 5) {
            bits b = { nal + 1, end, 0, 0, 0 };
            u32 st;
            ue(&b);                                 /* first_mb_in_slice */
            st = ue(&b);
            if (st >= 5) st -= 5;
            if (b.bad) break;
            if (type == 5) sadd(S_IDR, 1);
            if (st == 2 || st == 4) { sadd(S_I, 1); sadd(S_IBYTES, len); }
            else if (st == 1) sadd(S_B, 1);
            else sadd(S_P, 1);
            return;
        }
        for (q = nal; q + 3 <= end && !(q[0] == 0 && q[1] == 0 && q[2] == 1); ++q) { }
        if (q + 3 > end) q = end;
        if (type == 7) parse_sps(nal + 1, q);
        p = q;
    }
    sadd(S_NOSLICE, 1);
}

static const char stream_fmt[] = " I=%u P=%u B=%u idr=%u kBI=%u fmax=%u nos=%u\n";
static const char sps_fmt[] =
    "# sps profile=%u cs=%u level=%u coded=%ux%u shown=%ux%u chroma=%u frame_mbs=%u refs=%u poc=%u vui=%u\n";

/* RC15: no fixed card mount point (the card can sit in either slot).
 * A *_log value starting with '/' is used as is (the SD overlay writes
 * absolute paths into the RAM copy of aa.cfg). Otherwise the value, or the
 * default name, is a file name in <card>/mods/log/, with <card> read from
 * /ramdisk/sdmods/card (written by the overlay boot.sh). Without that file
 * the known mount points are tried; open(O_CREAT) only succeeds where
 * mods/log already exists, so no log lands on a card without that folder. */
static const char card_file[] = "/ramdisk/sdmods/card";
static const char card_probe[] = "/sdc1\0/sdc2\0/sdc0\0";
static const char log_dir[] = "/mods/log/";

static PIPE char *put(char *d, char *end, const char *s)
{
    while (*s && d < end) *d++ = *s++;
    return d;
}

static PIPE int log_try(const char *root, const char *name)
{
    char path[112], *d = path, *end = path + sizeof path - 1;
    d = put(d, end, root);
    d = put(d, end, log_dir);
    d = put(d, end, name);
    *d = 0;
    return OEM_OPEN(path, QNX_LOG_FLAGS, 0644);
}

static PIPE int log_open_raw(const char *val, const char *name);

/* RC45: every log fd is registered with the log ring (logbuf.c). */
static PIPE int log_open(const char *val, const char *name)
{
    int fd = log_open_raw(val, name);
    if (fd >= 0) lb_reg(fd);
    return fd;
}

static PIPE int log_open_raw(const char *val, const char *name)
{
    char root[32];
    const char *r;
    int fd, n;
    if (val && val[0] == '/') return OEM_OPEN(val, QNX_LOG_FLAGS, 0644);
    if (val) name = val;
    fd = OEM_OPEN(card_file, 0 /* O_RDONLY */);
    if (fd >= 0) {
        n = OEM_READ(fd, root, sizeof root - 1);
        OEM_CLOSE(fd);
        while (n > 0 && (root[n - 1] == '\n' || root[n - 1] == '\r' || root[n - 1] == ' ' || root[n - 1] == '/')) --n;
        if (n > 0 && root[0] == '/') {
            root[n] = 0;
            return log_try(root, name);
        }
    }
    for (r = card_probe; *r; r = next(r))
        if ((fd = log_try(r, name)) >= 0) return fd;
    return -1;
}
static const char prof_fmt[] =
    "%u n=%u np=%u kB=%u dec=%u/%u wait=%u/%u ren=%u/%u cpy=%u/%u lat=%u/%u gap=%u c=%u";
static const char prof_cfg[] =
    "# cfg copy=%d vsync=%d buffers=%d prio=%d -> win=%d vsync_rc=%d prio_rc=%d\n";
static const char prof_head[] =
    "# aa-profile v4: s n np kB dec=sum/max wait=sum/max ren=sum/max cpy=sum/max lat=sum/max gap=max (us) c=copy mode I P B idr kBI=kB in I pictures fmax=largest packet (B) nos=packets without slice\n";

static PIPE u32 now_us(void)
{
    qnx_timespec ts;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return 0;
    /* nsec / 1000 without a division helper: (nsec * ceil(2^32/1000)) >> 32 */
    return ts.sec * 1000000u + (u32)(((unsigned long long)(u32)ts.nsec * 4294968u) >> 32);
}

static PIPE u32 get(int i) { return __atomic_load_n(&prof.v[i], __ATOMIC_RELAXED); }

/* Single writer per index: decode thread (all but P_REN*), render thread (P_REN*). */
static PIPE void upd_max(int max, u32 us)
{
    if (us > get(max)) __atomic_store_n(&prof.v[max], us, __ATOMIC_RELAXED);
}

static PIPE void add(int sum, int max, u32 us)
{
    __atomic_store_n(&prof.v[sum], get(sum) + us, __ATOMIC_RELAXED);
    if (max) upd_max(max, us);
}

THREAD_ENTRY static PIPE void *prof_main(void *arg)
{
    (void)arg;
    oem_write(prof.fd, prof_head, sizeof prof_head - 1);
    {
        struct cfg *c = cfg_get();
        int n = oem_snprintf(prof.line, sizeof prof.line, prof_cfg, c->num[K_COPY],
                             c->num[K_VSYNC] == 2 ? 0 : c->num[K_VSYNC] ? 1 : -1, c->num[K_BUFFERS], c->num[K_PRIO],
                             prof.win_rc, prof.vsync_rc, prof.prio_rc);
        if (n > 0) oem_write(prof.fd, prof.line, (u32)n < sizeof prof.line ? (u32)n : sizeof prof.line - 1);
    }
    for (;;) {
        u32 d[P_N], i;
        int n;
        oem_delay(1000);
        for (i = 0; i < P_SUMS; ++i) {
            u32 cur = get(i);
            d[i] = cur - prof.prev[i];
            prof.prev[i] = cur;
        }
        for (; i < P_N; ++i) d[i] = __atomic_exchange_n(&prof.v[i], 0, __ATOMIC_RELAXED);
        n = oem_snprintf(prof.line, sizeof prof.line, prof_fmt, ++prof.seconds,
                         d[P_FRAMES], d[P_NOPIC], d[P_BYTES] >> 10, d[P_DEC], d[P_DEC_MAX],
                         d[P_WAIT], d[P_WAIT_MAX], d[P_REN], d[P_REN_MAX], d[P_CPY], d[P_CPY_MAX], d[P_LAT], d[P_LAT_MAX], d[P_GAP_MAX],
                         (u32)cfg_get()->num[K_COPY]);
        if (n > 0) oem_write(prof.fd, prof.line, (u32)n < sizeof prof.line ? (u32)n : sizeof prof.line - 1);
        for (i = 0; i < S_N; ++i) d[i] = __atomic_exchange_n(&stream.c[i], 0, __ATOMIC_RELAXED);
        n = oem_snprintf(prof.line, sizeof prof.line, stream_fmt, d[S_I], d[S_P], d[S_B], d[S_IDR],
                         d[S_IBYTES] >> 10, d[S_FMAX], d[S_NOSLICE]);
        if (n > 0) oem_write(prof.fd, prof.line, (u32)n < sizeof prof.line ? (u32)n : sizeof prof.line - 1);
        {
            u32 g = __atomic_load_n(&stream.sps_gen, __ATOMIC_ACQUIRE);
            if (g != stream.sps_shown) {
                stream.sps_shown = g;
                n = oem_snprintf(prof.line, sizeof prof.line, sps_fmt, stream.prof_idc, stream.cs, stream.level,
                                 stream.cw, stream.ch, stream.dw, stream.dh, stream.chroma, stream.mbs_only,
                                 stream.refs, stream.poc, stream.vui);
                if (n > 0) oem_write(prof.fd, prof.line, (u32)n < sizeof prof.line ? (u32)n : sizeof prof.line - 1);
            }
        }
        {   /* RC19 */
            u32 g = __atomic_load_n(&zc.gen, __ATOMIC_ACQUIRE);
            if (g != zc.shown) {
                zc.shown = g;
                n = oem_snprintf(prof.line, sizeof prof.line, zc_fmt, zc.state, zc.step, zc.lib,
                                 (u32)zc.buf[0], (u32)zc.buf[1]);
                if (n > 0) oem_write(prof.fd, prof.line, (u32)n < sizeof prof.line ? (u32)n : sizeof prof.line - 1);
            }
        }
    }
    return 0;
}

/* Decode thread only; decides once whether profiling runs. */
static PIPE int prof_ready(void)
{
    if (!prof.on) {
        struct cfg *c = cfg_get();
        int on = -1;
        if (c->num[K_PROF]) {
            prof.fd = log_open(c->str[S_PROF_LOG], prof_default_log);
            if (prof.fd >= 0 && oem_pthread_create(&prof.tid, 0, prof_main, 0) == 0)
                on = 1;
        }
        __atomic_store_n(&prof.on, on, __ATOMIC_RELAXED);
    }
    return prof.on == 1;
}

static PIPE void wait_sem(sem_slot *s)
{
    while (oem_sem_wait(s) != 0) { }
}

/* Returns the end time when timed (RC17: for lat), else 0. */
static PIPE u32 render_timed(void *px, u32 w, u32 h, int timed)
{
    u32 t = timed ? now_us() : 0, e = 0;
    oem_render(px, w, h);
    if (timed) { e = now_us(); add(P_REN, P_REN_MAX, e - t); }
    return e;
}

THREAD_ENTRY static PIPE void *render_main(void *arg)
{
    (void)arg;
    for (;;) {
        u32 e;
        wait_sem(&pipe.job);
        cpu_pin();                       /* RC45 */
        e = render_timed(pipe.job_ptr, pipe.job_w, pipe.job_h,
                         __atomic_load_n(&prof.on, __ATOMIC_RELAXED) == 1);
        if (e && prof.job_t0) add(P_LAT, P_LAT_MAX, e - prof.job_t0);
        oem_sem_post(&pipe.done);
    }
    return 0;
}

static PIPE void drain(void)
{
    if (pipe.inited == 1) { wait_sem(&pipe.done); oem_sem_post(&pipe.done); }
}

/* RC17: optional fixed priority (SCHED_RR) for the render thread, config
 * prio=10..30. 0 = inherit from the decode thread as before. Falls back to
 * default attributes if the explicit ones are refused. */
#define QNX_EXPLICIT_SCHED 2
#define QNX_SCHED_RR 2
static PIPE int start_render(void)
{
    int prio = cfg_get()->num[K_PRIO];
    if (prio) {
        u32 attr[32], param[16], i;
        for (i = 0; i < 32; ++i) attr[i] = 0;
        for (i = 0; i < 16; ++i) param[i] = 0;
        param[0] = (u32)prio;
        prof.prio_rc = oem_attr_init(attr);
        if (!prof.prio_rc) prof.prio_rc = oem_attr_setinheritsched(attr, QNX_EXPLICIT_SCHED);
        if (!prof.prio_rc) prof.prio_rc = oem_attr_setschedpolicy(attr, QNX_SCHED_RR);
        if (!prof.prio_rc) prof.prio_rc = oem_attr_setschedparam(attr, param);
        if (!prof.prio_rc) prof.prio_rc = oem_pthread_create(&pipe.tid, attr, render_main, 0);
        if (!prof.prio_rc) return 0;
    }
    return oem_pthread_create(&pipe.tid, 0, render_main, 0);
}

static PIPE int pipeline_ready(void)
{
    if (pipe.inited == 0) {
        pipe.inited = -1;
        if (oem_sem_init(&pipe.job, 0, 0) == 0 && oem_sem_init(&pipe.done, 0, 1) == 0 &&
            start_render() == 0)
            pipe.inited = 1;
    }
    return pipe.inited == 1;
}

/* RC17: redirect target for bl screen_create_window_buffers (PLT 0x1050d0)
 * at 0x11ce6c in the OEM window setup (count 2). buffers=3 asks for three
 * buffers (falls back to the OEM count if refused); vsync=0 sets
 * SCREEN_PROPERTY_SWAP_INTERVAL (45) to 0 so screen_post_window does not
 * wait for the display refresh (possible tearing). Results go to the
 * profile header. */
#define SCREEN_PROPERTY_SWAP_INTERVAL 45
__attribute__((used)) PIPE int win_buffers(void *win, int count)
{
    struct cfg *c = cfg_get();
    int rc = oem_create_window_buffers(win, c->num[K_BUFFERS] ? c->num[K_BUFFERS] : count);
    if (rc != 0 && c->num[K_BUFFERS] && c->num[K_BUFFERS] != count)
        rc = oem_create_window_buffers(win, count);
    prof.win_rc = rc;
    EV('W', (u32)win, (u32)count, (u32)rc, 0);
    if (c->num[K_VSYNC]) {
        int v = c->num[K_VSYNC] == 2 ? 0 : 1;
        prof.vsync_rc = oem_set_window_property_iv(win, SCREEN_PROPERTY_SWAP_INTERVAL, &v);
    }
    return rc;
}

/* RC19 zero copy (copy=4). The decoder output buffers out1/out2 (MCP memory,
 * physically contiguous, NV12 with stride = width, UV plane right after Y,
 * the same layout the OEM render copies) are attached to the AA window as
 * its two render buffers. The decode thread then decodes into one of them
 * and posts it directly: no copy, no render thread. While one buffer is on
 * screen the decoder writes the other one.
 * libscreen.so.1 calls that AndroidAuto does not import are reached through
 * the library base, taken from the resolved GOT slot of screen_create_context
 * and checked against screen_create_window and the first instructions of each
 * function used (libscreen.so.1 from EXTBIN, SHA-256 b553a3fa...1c1e).
 * Any failure falls back to normal window buffers and copy=3 (NEON copy). */
#define GOT_CREATE_CONTEXT 0x176224u
#define GOT_CREATE_WINDOW  0x176484u
#define LS_CREATE_CONTEXT  0x4e54u
#define LS_CREATE_WINDOW   0x13a44u
#define LS_CREATE_BUFFER   0x4484u
#define LS_DESTROY_BUFFER  0x4430u
#define LS_SET_BUF_IV      0x3d10u
#define LS_SET_BUF_PV      0x4364u
#define LS_ATTACH          0x11400u
#define LS_DESTROY_WBUFS   0x121e8u
#define LS_POST            0x128bcu
#define AA_WINDOW          0x176678u   /* screen_window_t used by the OEM render 0x11d36c */
#define SP_BUFFER_SIZE 5
#define SP_FORMAT 14
#define SP_CONTIGUOUS 32
#define SP_PLANAR_OFFSETS 33
#define SP_POINTER 34
#define SP_SIZE 40
#define SP_STRIDE 44
#define SCREEN_FORMAT_NV12 12


static PIPE int ls_ok(u32 lib, u32 off, u32 w0)
{
    return *(volatile u32 *)(lib + off) == w0;
}

static PIPE u32 zc_lib(void)
{
    u32 a = *(volatile u32 *)GOT_CREATE_CONTEXT, b = *(volatile u32 *)GOT_CREATE_WINDOW;
    u32 lib = a - LS_CREATE_CONTEXT;
    if (a < 0x1000000u || (lib & 0xfffu) || b - LS_CREATE_WINDOW != lib) return 0;
    if (!ls_ok(lib, LS_CREATE_CONTEXT, 0xe92d45f0u) || !ls_ok(lib, LS_CREATE_WINDOW, 0xe92d4010u) ||
        !ls_ok(lib, LS_CREATE_BUFFER, 0xe92d4010u) || !ls_ok(lib, LS_DESTROY_BUFFER, 0xe92d4010u) ||
        !ls_ok(lib, LS_SET_BUF_IV, 0xe92d4010u) || !ls_ok(lib, LS_SET_BUF_PV, 0xe92d4010u) ||
        !ls_ok(lib, LS_ATTACH, 0xe92d4ff0u) || !ls_ok(lib, LS_ATTACH + 4, 0xe24dd094u) ||
        !ls_ok(lib, LS_DESTROY_WBUFS, 0xe92d45f0u) || !ls_ok(lib, LS_POST, 0xe92d4ff0u))
        return 0;
    return lib;
}

#define LS(off, type) ((type)(zc.lib + (off)))
typedef int (*ls_create_buffer_t)(void **);
typedef int (*ls_destroy_buffer_t)(void *);
typedef int (*ls_set_iv_t)(void *, int, const int *);
typedef int (*ls_set_pv_t)(void *, int, void **);
typedef int (*ls_attach_t)(void *, int, void **);
typedef int (*ls_destroy_wbufs_t)(void *);
typedef int (*ls_post_t)(void *, void *, int, const int *, int);

static PIPE int zc_buffer(void **b, void *mem, int w, int h)
{
    int size[2], v, off[3];
    void *p = mem;
    if (LS(LS_CREATE_BUFFER, ls_create_buffer_t)(b) != 0) return ZC_CREATE;
    size[0] = w; size[1] = h;
    off[0] = 0; off[1] = w * h; off[2] = w * h + 1;
    if (LS(LS_SET_BUF_IV, ls_set_iv_t)(*b, SP_BUFFER_SIZE, size) != 0) return ZC_PROP;
    v = SCREEN_FORMAT_NV12;
    if (LS(LS_SET_BUF_IV, ls_set_iv_t)(*b, SP_FORMAT, &v) != 0) return ZC_PROP;
    v = w;
    if (LS(LS_SET_BUF_IV, ls_set_iv_t)(*b, SP_STRIDE, &v) != 0) return ZC_PROP;
    v = w * h + (w * h >> 1);
    if (LS(LS_SET_BUF_IV, ls_set_iv_t)(*b, SP_SIZE, &v) != 0) return ZC_PROP;
    if (LS(LS_SET_BUF_IV, ls_set_iv_t)(*b, SP_PLANAR_OFFSETS, off) != 0) return ZC_PROP;
    v = 1;
    if (LS(LS_SET_BUF_IV, ls_set_iv_t)(*b, SP_CONTIGUOUS, &v) != 0) return ZC_PROP;
    if (LS(LS_SET_BUF_PV, ls_set_pv_t)(*b, SP_POINTER, &p) != 0) return ZC_PROP;
    return ZC_OK;
}

static PIPE void zc_free(void)
{
    int i;
    for (i = 0; i < 2; ++i)
        if (zc.buf[i]) { LS(LS_DESTROY_BUFFER, ls_destroy_buffer_t)(zc.buf[i]); zc.buf[i] = 0; }
}

static PIPE void zc_done(int state, int step)
{
    zc.state = state;
    zc.step = step;
    __atomic_store_n(&zc.gen, zc.gen + 1, __ATOMIC_RELEASE);
}

/* Decode thread, with the render thread idle (drained). */
static PIPE void zc_setup(video_obj *o)
{
    void *win = *(void *volatile *)AA_WINDOW;
    u32 need = o->width * o->height + (o->width * o->height >> 1);
    int step;
    if (!zc.lib && !(zc.lib = zc_lib())) { zc_done(-1, ZC_LIB); return; }
    if (!win) { zc_done(-1, ZC_WIN); return; }
    if (!o->out1 || !o->out2 || o->cap1 < need || o->cap2 < need || ((u32)o->out1 | (u32)o->out2) & 0xfu) {
        zc_done(-1, ZC_SIZE); return;
    }
    drain();
    if (LS(LS_DESTROY_WBUFS, ls_destroy_wbufs_t)(win) != 0) { zc_done(-1, ZC_DESTROY); return; }
    step = zc_buffer(&zc.buf[0], o->out1, (int)o->width, (int)o->height);
    if (step == ZC_OK) step = zc_buffer(&zc.buf[1], o->out2, (int)o->width, (int)o->height);
    if (step == ZC_OK && LS(LS_ATTACH, ls_attach_t)(win, 2, zc.buf) != 0) step = ZC_ATTACH;
    if (step != ZC_OK) {
        zc_free();
        win_buffers(win, 2);                        /* back to normal buffers, copy=3 */
        zc_done(-1, step);
        EV('S', (u32)step, (u32)o->out1, (u32)o->out2, o->cap1);
        return;
    }
    zc.next = 0;
    zc_done(1, ZC_OK);
    EV('S', 0, (u32)zc.buf[0], (u32)zc.buf[1], (u32)o->out1 ^ (u32)o->out2);
}

/* Before the decoder memory goes away (uninit): give the window normal
 * buffers again so Screen never shows unmapped memory. Next session retries. */
static PIPE void zc_teardown(void)
{
    void *win = *(void *volatile *)AA_WINDOW;
    EV('T', (u32)zc.state, (u32)win, (u32)zc.buf[0], (u32)zc.buf[1]);
    if (zc.state != 1) return;
    if (win) {
        LS(LS_DESTROY_WBUFS, ls_destroy_wbufs_t)(win);
        win_buffers(win, 2);
    }
    zc_free();
    zc_done(0, ZC_TORN);                 /* RC24: video_blank skips the OEM blank */
}

/* Decode thread: show buffer s. Returns the end time when timed. */
static PIPE u32 zc_post(u32 s, u32 w, u32 h, int timed)
{
    int rect[4];
    u32 t = timed ? now_us() : 0, e = 0;
    void *win = *(void *volatile *)AA_WINDOW;
    rect[0] = 0; rect[1] = 0; rect[2] = (int)w; rect[3] = (int)h;
    int prc = LS(LS_POST, ls_post_t)(win, zc.buf[s], 1, rect, 0);
    EV('P', s, (u32)zc.buf[s], (u32)prc, (u32)win);
    cr_post();
    if (prc != 0 && zc.step == ZC_OK) {
        zc.step = ZC_POST;                          /* logged, keeps trying */
        __atomic_store_n(&zc.gen, zc.gen + 1, __ATOMIC_RELEASE);
    }
    if (timed) { e = now_us(); add(P_REN, P_REN_MAX, e - t); }
    return e;
}

#ifndef PIPE_HOST_TEST
static void gps_quiesce(void);           /* gps.c, RC44 */
static void gps_live(void);
#else
#define gps_quiesce() ((void)0)
#define gps_live() ((void)0)
#endif

/* RC50: one video packet through decoder and display. t_in = arrival time of
 * the packet (0 when the profiler is off). Runs on the receive thread
 * (pace=0) or on the pace thread (pace.c). */
static PIPE int decode_one(video_obj *o, const void *data, u32 len, u32 t_in, int timed)
{
    vp_request req;
    u32 resp[7];
    u32 i, slot, t0 = 0, t1 = 0;
    int two, zero, result = -1;
    void *dest;
    oem_memcpy(o->in + o->in_len, data, len);
    o->in_len += len;
    cr_dec(o, o->in_len, o->in_cap, (u32)o->in, len);   /* RC22 */
    if (cfg_get()->num[K_COPY] == 4 && zc.state == 0) zc_setup(o);   /* RC19 */
    zero = zc.state == 1;
    two = !zero && o->out2 && o->cap2 && pipeline_ready();
    slot = zero ? zc.next : two ? pipe.next : 0;
    dest = slot ? o->out2 : o->out1;
    req.counter = o->counter;
    req.in = o->in;
    req.len = o->in_len;
    req.out = dest;
    req.cap = slot ? o->cap2 : o->cap1;
    for (i = 0; i < 7; ++i) resp[i] = 0;
    if (timed) t0 = now_us();
    i = (u32)oem_vp_decode(o->proxy, &req, resp, 300);
    EV(i == 0 && resp[2] != 0 ? 'D' : 'd', o->in_len, slot | (u32)zero << 8 | (u32)two << 9, (u32)dest, i == 0 ? resp[2] : i);
    if (i == 0 && resp[2] != 0) {
        if (timed) { t1 = now_us(); add(P_DEC, P_DEC_MAX, t1 - t0); add(P_FRAMES, 0, 1); }
        ++o->counter;
        if (zero) {
            u32 e = zc_post(slot, o->width, o->height, timed);   /* RC19: the decoded buffer is the screen buffer */
            if (e) add(P_LAT, P_LAT_MAX, e - t_in);
            zc.next = slot ^ 1u;
        } else if (two) {
            wait_sem(&pipe.done);        /* render of the other slot finished */
            if (timed) add(P_WAIT, P_WAIT_MAX, now_us() - t1);
            pipe.job_ptr = dest;
            pipe.job_w = o->width;
            pipe.job_h = o->height;
            prof.job_t0 = t_in;          /* RC17: read by the render thread after sem_wait */
            oem_sem_post(&pipe.job);
            pipe.next = slot ^ 1u;
        } else {
            u32 e;
            drain();
            e = render_timed(dest, o->width, o->height, timed);
            if (e) add(P_LAT, P_LAT_MAX, e - t_in);
        }
        result = 0;
        vis_up();                        /* RC48 */
    } else if (timed) {
        add(P_DEC, P_DEC_MAX, now_us() - t0);
        add(P_NOPIC, 0, 1);
    }
    o->in_len = 0;
    return result;
}

#ifndef PIPE_HOST_TEST
static int pace_put(video_obj *o, unsigned long long ts, const void *data, u32 len, u32 t_in, int timed);   /* RC50 pace.c */
static void pace_quiesce(void);
#else
#define pace_put(o, ts, d, l, t, m) (0)
#define pace_quiesce() ((void)0)
#endif

/* Replaces 0x126b88: int decode(obj, unused, uint64 ts, data, len). */
__attribute__((section(".text.entry"), used))
int pipeline_decode(video_obj *o, u32 unused, unsigned long long ts,
                    const void *data, u32 len)
{
    u32 t_in = 0;
    int timed;
    (void)unused;
    if (!o->proxy || !o->ready) return -1;
    jit_frame(ts, len);                  /* RC47 */
    vk_tick();                           /* RC61: vkeep timeout -> NATIVE */
    tl_frame(len);                       /* RC60 */
    pl_frame();                          /* RC64 */
    gps_live();                          /* RC44 */
    cpu_pin();                           /* RC45 */
    timed = prof_ready();
    if (timed) {
        t_in = now_us();
        if (prof.last_in) upd_max(P_GAP_MAX, t_in - prof.last_in);   /* RC14: was add() = sum */
        prof.last_in = t_in;
        add(P_BYTES, 0, len);
        stream_scan((const unsigned char *)data, len);   /* RC18 */
    }
    if (pace_put(o, ts, data, len, t_in, timed)) return 0;   /* RC50: shown later by the pace thread */
    return decode_one(o, data, len, t_in, timed);
}

/* Redirect targets for bl 0x126864 (0x12567c, 0x126f20). */
__attribute__((used)) PIPE int pipeline_flush(void *obj)
{
    EV('F', (u32)obj, 0, 0, 0);
    pace_quiesce();                      /* RC50: no packet of ours in the decoder */
    drain();
    return oem_flush(obj);
}

/* Redirect targets for bl 0x13e47c (0x1267b0, 0x126f30). */
__attribute__((used)) PIPE int pipeline_uninit(u32 proxy)
{
    int r;
    EV('U', proxy, 0, 0, 0);
    gps_quiesce();                       /* RC44: no sensor reports of ours while the session goes down */
    pace_quiesce();                      /* RC50 */
    vis_down();                          /* RC48 */
    drain();
    zc_teardown();                       /* RC19 */
    r = oem_uninit(proxy);
    EV('U', proxy, 1, (u32)r, 0);
    return r;
}

/* RC24: redirect target for bl 0x11d124 at 0x127040, the last step of the
 * OEM video deinit 0x126edc (runs when AA loses the screen: radio menu,
 * standby, announcements). 0x11d124 fetches render buffer 0 of the AA window
 * (property 37, pointer 34), memsets it black with the cached stride 0x17668c
 * times h (Y 0x00, UV 0x80), posts it and then destroys window and context
 * (0x11cfb8). With zero copy the deinit runs after pipeline_uninit: the
 * decoder buffers that were the window buffers are already freed, and this
 * memset faulted (SIGSEGV ip libc 0x5c280, lr 0x11d240, 2026-11-30, while
 * driving and reproducibly on switching to the radio menu). After a zero copy
 * teardown only the cleanup runs: no memset, no post. */
__attribute__((used)) PIPE void video_blank(int w, int h)
{
    int torn = zc.state == 0 && zc.step == ZC_TORN;
    EV('B', (u32)w, (u32)h, (u32)torn, (u32)*(void *volatile *)AA_WINDOW);
    if (torn) {
        zc.step = ZC_OK;
        oem_win_cleanup();
        return;
    }
    oem_blank(w, h);
}

/* RC14: redirect target for bl memcpy (0x104944) at 0x11d498 inside the OEM
 * render function 0x11d36c (its only caller is our pipeline): copies the
 * decoded NV12 frame (w*h*1.5 bytes, 576000 at 800x480) from the decoder
 * output buffer into the screen buffer. Config copy=:
 *   0 (default) OEM memcpy, 1 ldm/stm 32-byte blocks, 2 ldm/stm 64-byte
 *   blocks with pld, 3 NEON vld1/vst1 64-byte blocks (only if the CPU has
 *   NEON, otherwise SIGILL: switch back to 0..2).
 * Misaligned buffers and the tail (< one block) always go to the OEM memcpy.
 * Timed as cpy when the profiler runs. Runs in the render thread (or in the
 * decode thread when the pipeline fell back to one slot): one writer. */
#define COPY_REGS "{r3, r4, r5, r6, r8, r9, r10, r12}"
#define COPY_CLOBBER "r3", "r4", "r5", "r6", "r8", "r9", "r10", "r12", "memory", "cc"
#ifndef PIPE_HOST_TEST
/* RC15: ARM, not Thumb. On the device a Thumb-2 ldm here died with SIGILL
 * (ip 0x2007be in RC14) after a few good frames: the QNX abort path seems to
 * handle a fault on these buffers only for ARM instructions (libc memcpy is
 * ARM). */
__attribute__((target("arm"), noinline)) static void copy_blocks(u32 mode, unsigned char *d, const unsigned char *s, u32 k)
{
    if (mode == 1)
        __asm__ volatile("1: ldmia %1!, " COPY_REGS "\n"
                         "   stmia %0!, " COPY_REGS "\n"
                         "   subs %2, %2, #1\n"
                         "   bne 1b\n"
                         : "+r"(d), "+r"(s), "+r"(k) : : COPY_CLOBBER);
    else if (mode == 2)
        __asm__ volatile("1: pld [%1, #192]\n"
                         "   ldmia %1!, " COPY_REGS "\n"
                         "   stmia %0!, " COPY_REGS "\n"
                         "   ldmia %1!, " COPY_REGS "\n"
                         "   stmia %0!, " COPY_REGS "\n"
                         "   subs %2, %2, #1\n"
                         "   bne 1b\n"
                         : "+r"(d), "+r"(s), "+r"(k) : : COPY_CLOBBER);
    else
        __asm__ volatile(".fpu neon\n"
                         "1: pld [%1, #192]\n"
                         "   vld1.64 {d0-d3}, [%1]!\n"
                         "   vld1.64 {d4-d7}, [%1]!\n"
                         "   vst1.64 {d0-d3}, [%0]!\n"
                         "   vst1.64 {d4-d7}, [%0]!\n"
                         "   subs %2, %2, #1\n"
                         "   bne 1b\n"
                         : "+r"(d), "+r"(s), "+r"(k) : : "d0", "d1", "d2", "d3", "d4", "d5", "d6", "d7", "memory", "cc");
}
#else
void copy_blocks(u32 mode, unsigned char *d, const unsigned char *s, u32 k);
#endif

__attribute__((used)) PIPE void *copy_hook(void *dst, const void *src, u32 n)
{
    int timed = __atomic_load_n(&prof.on, __ATOMIC_RELAXED) == 1;
    u32 t = timed ? now_us() : 0;
    u32 mode = (u32)cfg_get()->num[K_COPY];
    u32 shift = mode == 1 ? 5 : 6;
    u32 align = mode >= 3 ? 7 : 3;      /* RC19: copy=4 without zero copy = NEON */
    u32 done = 0;
    if (mode && !(((u32)dst | (u32)src) & align) && (n >> shift)) {
        copy_blocks(mode, dst, src, n >> shift);
        done = (n >> shift) << shift;
    }
    if (done < n) oem_memcpy((unsigned char *)dst + done, (const unsigned char *)src + done, n - done);
    EV('C', (u32)dst, (u32)src, n, mode);
    if (timed) add(P_CPY, P_CPY_MAX, now_us() - t);
    return dst;
}

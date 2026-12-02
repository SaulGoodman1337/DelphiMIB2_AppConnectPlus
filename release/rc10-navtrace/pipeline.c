/* Copied from release/rc9-profiler/pipeline.c; only change: thread entries
 * are compiled as ARM (THREAD_ENTRY), see below.
 * RC9: RC7 two-slot decode/render pipeline (issue #27) plus an optional
 * profiler that logs one line per second to the SD card.
 *
 * Same logic as release/rc7-pipeline/pipeline.c, now compiled as Thumb-2 so
 * that the profiler fits into the OEM decode function bytes 0x126b88..0x126edb.
 * Included by aa.c after cfg.c (uses struct cfg / cfg_get()).
 *
 * Invariant (unchanged): the decoder never writes the slot the render thread
 * reads. decode -> wait previous render done -> hand slot to render thread -> flip.
 *
 * Profiler (config profile=1, log path profile_log=, default
 * /sdc1/mods/aa/profile.log): the decode and render threads only add to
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
#define oem_clock_gettime  ((int (*)(int, qnx_timespec *))0x1048b4)
#define oem_write          ((int (*)(int, const void *, u32))0x104d04)
#define oem_snprintf       ((int (*)(char *, u32, const char *, ...))0x104af4)
#define oem_delay          ((unsigned (*)(unsigned))0x104adc)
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
int oem_clock_gettime(int id, qnx_timespec *ts);
int oem_write(int fd, const void *buf, u32 n);
int oem_snprintf(char *buf, u32 n, const char *fmt, ...);
unsigned oem_delay(unsigned ms);
#endif

#define PIPE
/* QNX starts a new thread at the raw entry address in ARM state; a Thumb
 * entry (bit 0 set) then executes as ARM and dies with SIGILL (device test
 * 30.11.2026, exit code 132). Thread entries must therefore be ARM code. */
#ifndef PIPE_HOST_TEST
#define THREAD_ENTRY __attribute__((target("arm"), noinline))
#else
#define THREAD_ENTRY
#endif
#define QNX_CLOCK_MONOTONIC 2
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

enum { P_FRAMES, P_NOPIC, P_BYTES, P_DEC, P_WAIT, P_REN, P_SUMS,
       P_DEC_MAX = P_SUMS, P_WAIT_MAX, P_REN_MAX, P_GAP_MAX, P_N };
typedef struct {
    int on;              /* 0 = not checked, 1 = running, -1 = off */
    int fd;
    u32 tid, last_in, seconds;
    u32 v[P_N];          /* sums: monotonic; maxima: reset by the logger */
    u32 prev[P_SUMS];
    char line[128];
} prof_state;
extern prof_state prof;
#ifndef PIPE_HOST_TEST
_Static_assert(sizeof(prof_state) == 0xd4, "aa.ld prof size");
_Static_assert(sizeof(pipe_state) <= 0x38, "aa.ld pipe size");
#endif

static const char prof_default_log[] = "/sdc1/mods/aa/profile.log";
static const char prof_fmt[] =
    "%u n=%u np=%u kB=%u dec=%u/%u wait=%u/%u ren=%u/%u gap=%u\n";
static const char prof_head[] =
    "# aa-profile v1: s n np kB dec=sum/max wait=sum/max ren=sum/max gap=max (us)\n";

static PIPE u32 now_us(void)
{
    qnx_timespec ts;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return 0;
    /* nsec / 1000 without a division helper: (nsec * ceil(2^32/1000)) >> 32 */
    return ts.sec * 1000000u + (u32)(((unsigned long long)(u32)ts.nsec * 4294968u) >> 32);
}

static PIPE u32 get(int i) { return __atomic_load_n(&prof.v[i], __ATOMIC_RELAXED); }

/* Single writer per index: decode thread (all but P_REN*), render thread (P_REN*). */
static PIPE void add(int sum, int max, u32 us)
{
    __atomic_store_n(&prof.v[sum], get(sum) + us, __ATOMIC_RELAXED);
    if (max && us > get(max)) __atomic_store_n(&prof.v[max], us, __ATOMIC_RELAXED);
}

static PIPE THREAD_ENTRY void *prof_main(void *arg)
{
    (void)arg;
    oem_write(prof.fd, prof_head, sizeof prof_head - 1);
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
                         d[P_WAIT], d[P_WAIT_MAX], d[P_REN], d[P_REN_MAX], d[P_GAP_MAX]);
        if (n > 0) oem_write(prof.fd, prof.line, (u32)n < sizeof prof.line ? (u32)n : sizeof prof.line - 1);
    }
    return 0;
}

/* Decode thread only; decides once whether profiling runs. */
static PIPE int prof_ready(void)
{
    if (!prof.on) {
        struct cfg *c = cfg_get();
        const char *path = c->str[S_PROF_LOG] ? c->str[S_PROF_LOG] : prof_default_log;
        int on = -1;
        if (c->num[K_PROF]) {
            prof.fd = OEM_OPEN(path, QNX_LOG_FLAGS, 0644);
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

static PIPE void render_timed(void *px, u32 w, u32 h, int timed)
{
    u32 t = timed ? now_us() : 0;
    oem_render(px, w, h);
    if (timed) add(P_REN, P_REN_MAX, now_us() - t);
}

static PIPE THREAD_ENTRY void *render_main(void *arg)
{
    (void)arg;
    for (;;) {
        wait_sem(&pipe.job);
        render_timed(pipe.job_ptr, pipe.job_w, pipe.job_h,
                     __atomic_load_n(&prof.on, __ATOMIC_RELAXED) == 1);
        oem_sem_post(&pipe.done);
    }
    return 0;
}

static PIPE void drain(void)
{
    if (pipe.inited == 1) { wait_sem(&pipe.done); oem_sem_post(&pipe.done); }
}

static PIPE int pipeline_ready(void)
{
    if (pipe.inited == 0) {
        pipe.inited = -1;
        if (oem_sem_init(&pipe.job, 0, 0) == 0 && oem_sem_init(&pipe.done, 0, 1) == 0 &&
            oem_pthread_create(&pipe.tid, 0, render_main, 0) == 0)
            pipe.inited = 1;
    }
    return pipe.inited == 1;
}

/* Replaces 0x126b88: int decode(obj, unused, uint64 ts, data, len). */
__attribute__((section(".text.entry"), used))
int pipeline_decode(video_obj *o, u32 unused, unsigned long long ts,
                    const void *data, u32 len)
{
    vp_request req;
    u32 resp[7];
    u32 i, slot, t0 = 0, t1 = 0;
    int two, result = -1, timed;
    void *dest;
    (void)unused; (void)ts;
    if (!o->proxy || !o->ready) return -1;
    timed = prof_ready();
    if (timed) {
        t0 = now_us();
        if (prof.last_in) add(P_GAP_MAX, P_GAP_MAX, t0 - prof.last_in);
        prof.last_in = t0;
        add(P_BYTES, 0, len);
    }
    oem_memcpy(o->in + o->in_len, data, len);
    o->in_len += len;
    two = o->out2 && o->cap2 && pipeline_ready();
    slot = two ? pipe.next : 0;
    dest = slot ? o->out2 : o->out1;
    req.counter = o->counter;
    req.in = o->in;
    req.len = o->in_len;
    req.out = dest;
    req.cap = slot ? o->cap2 : o->cap1;
    for (i = 0; i < 7; ++i) resp[i] = 0;
    if (timed) t0 = now_us();
    if (oem_vp_decode(o->proxy, &req, resp, 300) == 0 && resp[2] != 0) {
        if (timed) { t1 = now_us(); add(P_DEC, P_DEC_MAX, t1 - t0); add(P_FRAMES, 0, 1); }
        ++o->counter;
        if (two) {
            wait_sem(&pipe.done);        /* render of the other slot finished */
            if (timed) add(P_WAIT, P_WAIT_MAX, now_us() - t1);
            pipe.job_ptr = dest;
            pipe.job_w = o->width;
            pipe.job_h = o->height;
            oem_sem_post(&pipe.job);
            pipe.next = slot ^ 1u;
        } else {
            drain();
            render_timed(dest, o->width, o->height, timed);
        }
        result = 0;
    } else if (timed) {
        add(P_DEC, P_DEC_MAX, now_us() - t0);
        add(P_NOPIC, 0, 1);
    }
    o->in_len = 0;
    return result;
}

/* Redirect targets for bl 0x126864 (0x12567c, 0x126f20). */
__attribute__((used)) PIPE int pipeline_flush(void *obj)
{
    drain();
    return oem_flush(obj);
}

/* Redirect targets for bl 0x13e47c (0x1267b0, 0x126f30). */
__attribute__((used)) PIPE int pipeline_uninit(u32 proxy)
{
    drain();
    return oem_uninit(proxy);
}

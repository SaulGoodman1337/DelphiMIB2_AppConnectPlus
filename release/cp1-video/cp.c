/*
 * CP1-Video: CarPlay video path tuning for MIB2 Delphi (P0879D).
 *
 * Code blob appended to /extbin/apps/lib/libScreenStream.so (OEM SHA-256
 * 8ade6d6f...c5c583) as a third PT_LOAD (former PT_NOTE) at VA 0xd000.
 * The library is PIC: every call to the OEM goes through its own PLT with a
 * pc-relative bl (fixed distance inside the module), all data is addressed
 * pc-relative (-fropi). RW state lives in the RW segment tail 0xca40..0xd000
 * (p_memsz grown to the page end, zero-filled by the loader).
 *
 * Redirected calls (all inside libScreenStream, all ARM):
 *   0x4710 gfxInitInstanceOnce  bl screen_create_window_buffers(win, 2) -> cp_buffers
 *   0x5368 gfxDisplayFrame      bl memcpy(dst, src, w*h*1.5)            -> cp_copy
 *   0x53c8 gfxDisplayFrame      bl screen_post_window(...)              -> cp_post
 *   0x413c ScreenStreamProcessData bl VP_Decode(...)                    -> cp_decode
 *
 * Settings (RAM copy /ramdisk/sdmods/cp.cfg written by the CarPlay starter
 * from <card>/mods/cp/cp.cfg; missing key = OEM behaviour):
 *   vsync=0|1     SCREEN_PROPERTY_SWAP_INTERVAL (45) on the CarPlay window
 *   buffers=2|3   window buffers (OEM 2), falls back to 2 if Screen refuses
 *   copy=0|3      0 OEM memcpy, 3 NEON 64-byte blocks (as AA copy=3)
 *   prio=10..40   SCHED_RR priority for the AirPlay screen thread (OEM 13),
 *                 which receives, decodes and shows every frame
 *   profile=1     one line per second to <card>/mods/log/cp-profile.log
 */
typedef unsigned int u32;
typedef unsigned long long u64;

/* OEM PLT entries of libScreenStream.so (linker script) */
extern void *oem_memcpy(void *, const void *, u32);
extern int oem_create_buffers(void *win, int n);
extern int oem_set_window_iv(void *win, int prop, const int *val);
extern int oem_post_window(void *win, void *buf, int count, const int *dirty, int flags);
extern int oem_vp_decode(void *a, void *b, void *c, void *d);
extern int oem_clock_gettime(int clk, void *ts);
extern void *oem_fopen(const char *, const char *);
extern int oem_fclose(void *);
extern int oem_fscanf(void *, const char *, ...);
extern int oem_fprintf(void *, const char *, ...);
extern int oem_fflush(void *);
extern int oem_pthread_self(void);
extern int oem_getschedparam(int tid, int *policy, u32 *param);

#define LIBC_MEMSET     0x5c228u   /* device libc.so.3 sha 76ff9b07.. */
#define LIBC_SETSCHED   0x202f0u
#define SETSCHED_W0     0xe1a0c001u
#define SETSCHED_W1     0xe1a03002u
#define SCREEN_SWAP_INTERVAL 45
#define CLOCK_MONOTONIC 2
#define SCHED_RR 2

struct st {
    int loaded;
    int vsync, buffers, copy, prio, profile;
    int vsync_rc, buf_req, buf_rc, prio_tid, prio_old, prio_rc;
    u32 libc;
    void *log;
    int logged_cfg, log_tried;
    u32 t_sec, t_last;
    u32 n, dec, dec_max, cpy, cpy_max, post, post_max, gap_max, kb;
    char card[96];
    char path[128];
};
extern const struct st cp_state_ro;                 /* 0xca40, see cp.ld */
extern const u32 oem_got_memset;                    /* GOT slot of memset (resolved by the loader) */

static inline struct st *S(void)
{
    struct st *p;
    __asm__("" : "=r"(p) : "0"(&cp_state_ro));       /* pc-relative address, writable memory */
    return p;
}

static u32 udiv1000(u32 v) { return (u32)(((u64)v * 0x10624DD3ull) >> 38); }

static u32 now_us(void)
{
    struct { int s; int ns; } ts;
    if (oem_clock_gettime(CLOCK_MONOTONIC, &ts)) return 0;
    return (u32)ts.s * 1000000u + udiv1000((u32)ts.ns);
}

static int parse_int(const char *v, int *out)
{
    int n = 0, neg = 0, any = 0;
    if (*v == '-') { neg = 1; ++v; }
    for (; *v >= '0' && *v <= '9'; ++v) { n = n * 10 + (*v - '0'); any = 1; }
    if (!any || *v) return 0;
    *out = neg ? -n : n;
    return 1;
}

static int key_is(const char *a, const char *k)
{
    while (*k && *a == *k) { ++a; ++k; }
    return !*k && *a == '=';
}

static void read_line(const char *path, char *buf, u32 n)
{
    void *f = oem_fopen(path, "r");
    buf[0] = 0;
    if (!f) return;
    if (oem_fscanf(f, "%95s", buf) != 1) buf[0] = 0;
    oem_fclose(f);
    buf[n - 1] = 0;
}

static void load_cfg(struct st *s)
{
    char tok[96];
    void *f;
    if (s->loaded) return;
    s->loaded = 1;
    s->vsync = s->buffers = s->copy = s->prio = s->profile = -1;
    s->vsync_rc = s->buf_rc = s->prio_rc = -1000;
    f = oem_fopen("/ramdisk/sdmods/cp.cfg", "r");
    if (f) {
        while (oem_fscanf(f, "%95s", tok) == 1) {
            const char *v = tok;
            int *dst = 0, x;
            tok[95] = 0;
            if (key_is(tok, "vsync")) dst = &s->vsync;
            else if (key_is(tok, "buffers")) dst = &s->buffers;
            else if (key_is(tok, "copy")) dst = &s->copy;
            else if (key_is(tok, "prio")) dst = &s->prio;
            else if (key_is(tok, "profile")) dst = &s->profile;
            if (!dst) continue;
            while (*v != '=') ++v;
            if (parse_int(v + 1, &x)) *dst = x;
        }
        oem_fclose(f);
    }
    if (s->vsync != 0 && s->vsync != 1) s->vsync = -1;
    if (s->buffers != 2 && s->buffers != 3) s->buffers = -1;
    if (s->copy != 0 && s->copy != 3) s->copy = -1;
    if (s->prio < 10 || s->prio > 40) s->prio = -1;
    if (s->profile != 1) s->profile = 0;
    s->libc = oem_got_memset - LIBC_MEMSET;
    if (oem_got_memset < 0x1000000u || (s->libc & 0xfffu)) s->libc = 0;
}

static void open_log(struct st *s)
{
    char *p = s->path;
    const char *c = s->card, *n = "/mods/log/cp-profile.log";
    u32 i = 0;
    if (s->log || !s->profile || s->log_tried) return;
    s->log_tried = 1;
    read_line("/ramdisk/sdmods/card", s->card, sizeof s->card);
    if (s->card[0] != '/') return;               /* no card known: no log */
    while (*c && i < 90) p[i++] = *c++;
    while (*n) p[i++] = *n++;
    p[i] = 0;
    s->log = oem_fopen(p, "a");
}

static void log_cfg(struct st *s)
{
    if (!s->log || s->logged_cfg) return;
    s->logged_cfg = 1;
    oem_fprintf(s->log, "# cp-profile v1 (CP1-Video): s n kB dec=sum/max cpy=sum/max post=sum/max gap=max (us)\n"
                "# cfg vsync=%d buffers=%d copy=%d prio=%d -> vsync_rc=%d buf=%d/rc=%d prio tid=%d old=%d rc=%d libc=%x\n",
                s->vsync, s->buffers, s->copy, s->prio, s->vsync_rc, s->buf_req, s->buf_rc,
                s->prio_tid, s->prio_old, s->prio_rc, s->libc);
    oem_fflush(s->log);
}

/* screen_create_window_buffers(win, 2) in gfxInitInstanceOnce */
__attribute__((used)) int cp_buffers(void *win, int n)
{
    struct st *s = S();
    int rc;
    load_cfg(s);
    if (s->vsync >= 0) {
        int v = s->vsync;
        s->vsync_rc = oem_set_window_iv(win, SCREEN_SWAP_INTERVAL, &v);
    }
    s->buf_req = s->buffers > 0 ? s->buffers : n;
    rc = oem_create_buffers(win, s->buf_req);
    if (rc != 0 && s->buf_req != n) {
        s->buf_req = n;
        rc = oem_create_buffers(win, n);
    }
    s->buf_rc = rc;
    s->logged_cfg = 0;                               /* new window: log the result again */
    return rc;
}

static void raise_prio(struct st *s)
{
    int tid, policy = -1;
    u32 param[16], i;
    if (s->prio < 0) return;
    tid = oem_pthread_self();
    if (tid == s->prio_tid) return;
    s->prio_tid = tid;
    for (i = 0; i < 16; ++i) param[i] = 0;
    oem_getschedparam(tid, &policy, param);
    s->prio_old = (int)param[0];
    if (!s->libc || *(volatile u32 *)(s->libc + LIBC_SETSCHED) != SETSCHED_W0 ||
        *(volatile u32 *)(s->libc + LIBC_SETSCHED + 4) != SETSCHED_W1) {
        s->prio_rc = -100;
        return;
    }
    param[0] = (u32)s->prio;
    s->prio_rc = ((int (*)(int, int, const u32 *))(s->libc + LIBC_SETSCHED))(tid, SCHED_RR, param);
    s->logged_cfg = 0;
}

__attribute__((target("arm"), noinline)) static void copy_neon(unsigned char *d, const unsigned char *src, u32 k)
{
    __asm__ volatile(".fpu neon\n"
                     "1: pld [%1, #192]\n"
                     "   vld1.64 {d0-d3}, [%1]!\n"
                     "   vld1.64 {d4-d7}, [%1]!\n"
                     "   vst1.64 {d0-d3}, [%0]!\n"
                     "   vst1.64 {d4-d7}, [%0]!\n"
                     "   subs %2, %2, #1\n"
                     "   bne 1b\n"
                     : "+r"(d), "+r"(src), "+r"(k) : : "d0", "d1", "d2", "d3", "d4", "d5", "d6", "d7", "memory", "cc");
}

static void acc(u32 *sum, u32 *max, u32 v) { *sum += v; if (v > *max) *max = v; }

/* memcpy(screen buffer, decoder output, w*h*3/2) in gfxDisplayFrame */
__attribute__((used)) void *cp_copy(void *dst, const void *src, u32 n)
{
    struct st *s = S();
    u32 t = s->profile ? now_us() : 0, done = 0;
    load_cfg(s);
    raise_prio(s);                                   /* AirPlay screen thread, once */
    if (s->copy == 3 && !(((u32)dst | (u32)src) & 7) && (n >> 6)) {
        copy_neon(dst, src, n >> 6);
        done = (n >> 6) << 6;
    }
    if (done < n) oem_memcpy((unsigned char *)dst + done, (const unsigned char *)src + done, n - done);
    if (s->profile) { acc(&s->cpy, &s->cpy_max, now_us() - t); s->kb += n >> 10; }
    return dst;
}

static void tick(struct st *s, u32 now)
{
    if (!s->t_sec) { s->t_sec = now; return; }
    if (now - s->t_sec < 1000000u) return;
    open_log(s);
    log_cfg(s);
    if (s->log && s->n)
        oem_fprintf(s->log, "%u n=%u kB=%u dec=%u/%u cpy=%u/%u post=%u/%u gap=%u\n",
                    udiv1000(udiv1000(now)), s->n, s->kb, s->dec, s->dec_max, s->cpy, s->cpy_max,
                    s->post, s->post_max, s->gap_max);
    if (s->log && s->n) oem_fflush(s->log);
    s->t_sec = now;
    s->n = s->kb = s->dec = s->dec_max = s->cpy = s->cpy_max = s->post = s->post_max = s->gap_max = 0;
}

/* screen_post_window(win, buf, 1, dirty, 0) in gfxDisplayFrame */
__attribute__((used)) int cp_post(void *win, void *buf, int count, const int *dirty, int flags)
{
    struct st *s = S();
    u32 t;
    int rc;
    if (!s->profile) return oem_post_window(win, buf, count, dirty, flags);
    t = now_us();
    rc = oem_post_window(win, buf, count, dirty, flags);
    {
        u32 e = now_us();
        acc(&s->post, &s->post_max, e - t);
        if (s->t_last && e - s->t_last > s->gap_max) s->gap_max = e - s->t_last;
        s->t_last = e;
        s->n++;
        tick(s, e);
    }
    return rc;
}

/* VP_Decode(...) in ScreenStreamProcessData (synchronous MCP decode) */
__attribute__((used)) int cp_decode(void *a, void *b, void *c, void *d)
{
    struct st *s = S();
    u32 t;
    int rc;
    load_cfg(s);
    if (!s->profile) return oem_vp_decode(a, b, c, d);
    t = now_us();
    rc = oem_vp_decode(a, b, c, d);
    acc(&s->dec, &s->dec_max, now_us() - t);
    return rc;
}

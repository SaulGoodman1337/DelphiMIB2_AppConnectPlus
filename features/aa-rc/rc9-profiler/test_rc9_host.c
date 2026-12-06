/* Host logic test for RC9 (cfg.c + pipeline.c with profiler), fake OEM functions.
 * cc -std=gnu99 -pthread test_rc9_host.c */
#define _GNU_SOURCE
#include <assert.h>
#include <pthread.h>
#include <semaphore.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

typedef unsigned int u32;
static const char *cfg_text;              /* content of /ramdisk/sdmods/aa.cfg, NULL = missing */
static size_t cfg_pos;
static int log_opens, clock_calls;
static char log_buf[1 << 16];
static size_t log_len;
static pthread_mutex_t lm = PTHREAD_MUTEX_INITIALIZER;
static int m_open(const char *p, int f, ...)
{
    if (!strcmp(p, "/ramdisk/sdmods/aa.cfg") && cfg_text) { assert(f == 0); cfg_pos = 0; return 3; }
    if (!strcmp(p, "/sdc1/test.log")) { assert(f == (1 | 8 | 0x100)); ++log_opens; return 9; }
    return -1;
}
static int m_read(int fd, void *b, unsigned n)
{
    size_t left = strlen(cfg_text) - cfg_pos;
    (void)fd;
    if (left < n) n = (unsigned)left;
    memcpy(b, cfg_text + cfg_pos, n); cfg_pos += n; return (int)n;
}
static int m_close(int fd) { (void)fd; return 0; }
static void m_none(void) { }
#define CFG_HOST_TEST
#define PIPE_HOST_TEST
#define OEM_OPEN m_open
#define OEM_READ m_read
#define OEM_CLOSE m_close
#define OEM_SET_CREDITS(a, b) m_none()
#define OEM_ADD_CONFIG(a, b, c, d, e, f, g, h) 0
#define OEM_SET_CAR(a, b, c, d, e) m_none()
#define OEM_SET_HU(a, b, c, d, e) m_none()
#define OEM_ASSIGN(a, b) 0
#include "cfg.c"
#include "pipeline.c"
struct cfg cfg_state;
prof_state prof;

int oem_clock_gettime(int id, qnx_timespec *t)
{
    struct timespec ts;
    assert(id == 2);
    __atomic_add_fetch(&clock_calls, 1, __ATOMIC_RELAXED);
    clock_gettime(CLOCK_MONOTONIC, &ts);
    t->sec = (u32)ts.tv_sec; t->nsec = ts.tv_nsec;
    return 0;
}
int oem_write(int fd, const void *b, u32 n)
{
    assert(fd == 9 && n > 0 && n < 128);
    pthread_mutex_lock(&lm);
    memcpy(log_buf + log_len, b, n); log_len += n; log_buf[log_len] = 0;
    pthread_mutex_unlock(&lm);
    return (int)n;
}
int oem_snprintf(char *b, u32 n, const char *f, ...)
{
    va_list ap; int r;
    va_start(ap, f); r = vsnprintf(b, n, f, ap); va_end(ap);
    return r;
}
static void nap(unsigned us);
unsigned oem_delay(unsigned ms) { assert(ms == 1000); nap(30000); return 0; }
#define CAP 4096u
pipe_state pipe;
static unsigned char in_buf[1 << 16], out1[CAP], out2[CAP];
static sem_t real[2];
static int fail_thread, second_missing;
static int rendering_[2];
static pthread_mutex_t m = PTHREAD_MUTEX_INITIALIZER;
static unsigned rendered, last_seen, flushes, uninits, vp_calls, overlaps;
static unsigned rnd_state = 12345;

static unsigned rnd(void) { unsigned r; pthread_mutex_lock(&m); rnd_state = rnd_state * 1103515245u + 12345u; r = rnd_state >> 8; pthread_mutex_unlock(&m); return r; }
static void nap(unsigned us) { struct timespec t = {0, (long)us * 1000L}; nanosleep(&t, 0); }
static int rendering(int i) { int v; pthread_mutex_lock(&m); v = rendering_[i]; pthread_mutex_unlock(&m); return v; }
static void set_rendering(int i, int v) { pthread_mutex_lock(&m); rendering_[i] = v; pthread_mutex_unlock(&m); }
static sem_t *map(sem_slot *s) { return s == &pipe.job ? &real[0] : &real[1]; }
static int slot_of(void *p) { return p == out1 ? 0 : p == out2 ? 1 : -1; }

void *oem_memcpy(void *d, const void *s, u32 n) { return memcpy(d, s, n); }
int oem_sem_init(sem_slot *s, int ps, u32 v) { return sem_init(map(s), ps, v); }
int oem_sem_wait(sem_slot *s) { return sem_wait(map(s)); }
int oem_sem_post(sem_slot *s) { return sem_post(map(s)); }
int oem_pthread_create(u32 *tid, const void *a, void *(*fn)(void *), void *arg)
{
    pthread_t t; (void)a;
    if (fail_thread) return 1;
    if (pthread_create(&t, 0, fn, arg)) return 1;
    pthread_detach(t); *tid = 1; return 0;
}
int oem_vp_decode(u32 proxy, vp_request *req, u32 *resp, u32 timeout)
{
    int s = slot_of(req->out);
    (void)proxy; (void)timeout;
    assert(s >= 0 && req->cap == CAP && req->len > 0);
    if (!second_missing) assert(!rendering(s));   /* never write the slot being rendered */
    if (rendering(s ^ 1)) { pthread_mutex_lock(&m); ++overlaps; pthread_mutex_unlock(&m); }
    ++vp_calls;
    nap(rnd() % 200);
    if (rnd() % 10 == 0) { resp[2] = 0; return 0; }          /* no picture */
    if (rnd() % 50 == 0) return 5;                            /* error */
    memset(req->out, (int)(req->counter & 0xff), CAP);
    resp[2] = CAP;
    return 0;
}
void oem_render(void *px, u32 w, u32 h)
{
    int s = slot_of(px);
    unsigned char v = *(unsigned char *)px, want[CAP];
    assert(s >= 0 && w == 800 && h == 480);
    set_rendering(s, 1);
    memset(want, v, CAP);
    assert(memcmp(px, want, CAP) == 0);
    nap(rnd() % 200);
    assert(memcmp(px, want, CAP) == 0);   /* untouched while rendering */
    pthread_mutex_lock(&m);
    assert(rendered == 0 || v == (unsigned char)(last_seen + 1)); /* in order, none skipped */
    last_seen = v; ++rendered;
    pthread_mutex_unlock(&m);
    set_rendering(s, 0);
}
int oem_flush(void *o) { (void)o; assert(!rendering(0) && !rendering(1)); ++flushes; return 0; }
int oem_uninit(u32 p) { (void)p; assert(!rendering(0) && !rendering(1)); ++uninits; return 0; }

static video_obj obj(void)
{
    video_obj o;
    memset(&o, 0, sizeof o);
    o.ready = 1; o.width = 800; o.height = 480; o.proxy = 7;
    o.in = in_buf; o.out1 = out1; o.out2 = second_missing ? 0 : out2;
    o.in_cap = sizeof in_buf; o.cap1 = CAP; o.cap2 = second_missing ? 0 : CAP;
    return o;
}

static void run(unsigned frames)
{
    video_obj o = obj();
    unsigned char nal[64];
    unsigned i, ok = 0;
    memset(nal, 0x41, sizeof nal);
    rendered = last_seen = 0;
    for (i = 0; i < frames; ++i) {
        int r = pipeline_decode(&o, 0, 0, nal, sizeof nal);
        assert(o.in_len == 0);
        if (r == 0) ++ok;
        if (i % 500 == 499) { assert(pipeline_flush(&o) == 0); }
    }
    assert(pipeline_uninit(o.proxy) == 0);
    assert(o.counter == ok && rendered == ok);
}

static unsigned count_lines(const char *pfx)
{
    unsigned n = 0; const char *p = log_buf;
    while ((p = strstr(p, pfx))) { ++n; ++p; }
    return n;
}

int main(void)
{
    video_obj o = obj();
    cfg_text = NULL;                     /* no config: profiler off */
    o.proxy = 0; assert(pipeline_decode(&o, 0, 0, "x", 1) == -1);
    o = obj(); o.ready = 0; assert(pipeline_decode(&o, 0, 0, "x", 1) == -1);
    assert(pipe.inited == 0);
    run(3000);
    assert(pipe.inited == 1 && overlaps > 0);
    assert(prof.on == -1 && log_opens == 0 && clock_calls == 0);
    printf("PASS two-slot, profiler off: decodes=%u rendered=%u overlaps=%u flushes=%u uninits=%u clock_calls=0\n",
           vp_calls, rendered, overlaps, flushes, uninits);

    /* profiler on (fresh process state for cfg/prof; render thread keeps running) */
    memset(&cfg_state, 0, sizeof cfg_state); memset(&prof, 0, sizeof prof);
    cfg_text = "profile=1\nprofile_log=/sdc1/test.log\n";
    vp_calls = 0;
    run(3000);
    nap(100000);
    assert(prof.on == 1 && log_opens == 1 && clock_calls > 0);
    pthread_mutex_lock(&lm);
    {
        unsigned lines = count_lines(" n="), total = 0, n, np, kb, d, dm, w, wm, r, rm, g, s;
        const char *p = strstr(log_buf, "\n");
        assert(!strncmp(log_buf, "# aa-profile v1:", 16) && p && lines >= 3);
        for (++p; *p; p = strchr(p, '\n') + 1) {
            assert(sscanf(p, "%u n=%u np=%u kB=%u dec=%u/%u wait=%u/%u ren=%u/%u gap=%u",
                          &s, &n, &np, &kb, &d, &dm, &w, &wm, &r, &rm, &g) == 11);
            assert(dm <= d || n == 0); assert(rm <= r || r == 0); assert(wm <= w || w == 0);
            total += n + np;
        }
        assert(total <= vp_calls);
        printf("PASS profiler on: %u lines, %u of %u decodes logged; first line: %.*s",
               lines, total, vp_calls, (int)(strchr(strchr(log_buf, '\n') + 1, '\n') - strchr(log_buf, '\n')), strchr(log_buf, '\n') + 1);
    }
    pthread_mutex_unlock(&lm);

    second_missing = 1; vp_calls = 0;
    run(500);
    printf("PASS fallback without output 2 (profiler on): decodes=%u rendered=%u\n", vp_calls, rendered);
    memset(&pipe, 0, sizeof pipe); fail_thread = 1; second_missing = 0; vp_calls = 0;
    run(300);
    assert(pipe.inited == -1);
    printf("PASS fallback when thread creation fails: decodes=%u rendered=%u\n", vp_calls, rendered);
    return 0;
}

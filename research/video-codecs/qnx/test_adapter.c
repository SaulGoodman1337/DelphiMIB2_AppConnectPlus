/* Host and QNX build test for the two-buffer adapter. Fake decoder only;
 * no OEM interfaces. Build: cc -std=c99 -pthread test_adapter.c */
#define _POSIX_C_SOURCE 200112L
#include "two_buffer_adapter.c"

#include <assert.h>
#include <stdio.h>
#include <string.h>

#define CAP 4096u

static unsigned char out1[CAP], out2[CAP];

/* ---- deterministic fake: records the last request, never calls back ---- */
typedef struct { void *dest; uint32_t tag; int calls, fail; } rec;

static int rec_submit(void *ctx, void *dest, uint32_t cap, const void *in,
                      uint32_t len, uint32_t tag)
{
    rec *r = ctx;
    (void)cap; (void)in; (void)len;
    ++r->calls;
    if (r->fail) return -1;
    r->dest = dest; r->tag = tag;
    return 0;
}

static tba_adapter *make(rec *r, uint32_t dto, uint32_t rto)
{
    tba_ops ops;
    void *d[2];
    uint32_t c[2] = {CAP, CAP};
    tba_adapter *a;
    ops.submit = rec_submit; ops.ctx = r;
    d[0] = out1; d[1] = out2;
    a = tba_create(&ops, d, c, dto, rto);
    assert(a && tba_start(a) == TBA_OK);
    return a;
}

static const unsigned char nal[4] = {0, 0, 0, 1};

static void deterministic(void)
{
    rec r;
    tba_adapter *a;
    tba_frame f, g;
    uint32_t t1, t2;

    /* memset, not {0}: GCC 4.4 -Wextra rejects partial initializers. */
    memset(&r, 0, sizeof r);
    a = make(&r, 100, 100);

    /* normal frame, backpressure, overlap of decode and read on other slot */
    assert(tba_decode(a, nal, 4, 0) == TBA_OK); t1 = r.tag;
    assert(tba_decode(a, nal, 4, 0) == TBA_BUSY && r.calls == 1);
    assert(tba_acquire(a, &f, 0) == TBA_EMPTY);
    assert(tba_output_ready(a, t1, 100, 8, 8) == TBA_OK);
    assert(tba_output_ready(a, t1, 100, 8, 8) == TBA_REJECTED); /* duplicate */
    assert(tba_acquire(a, &f, 1) == TBA_OK && f.tag == t1 && f.bytes == 100);
    assert(tba_decode(a, nal, 4, 1) == TBA_OK); t2 = r.tag;
    assert(r.dest != f.pixels);
    assert(tba_output_ready(a, t2, 50, 8, 8) == TBA_OK);
    assert(tba_acquire(a, &g, 2) == TBA_EMPTY);          /* one reader */
    assert(tba_release(a, &f) == TBA_OK && tba_release(a, &f) == TBA_REJECTED);
    assert(tba_acquire(a, &g, 3) == TBA_OK && g.tag == t2 && g.pixels != f.pixels);
    assert(tba_release(a, &g) == TBA_OK);

    /* reordered output: no picture for A, picture of A arrives with B */
    assert(tba_decode(a, nal, 4, 4) == TBA_OK); t1 = r.tag;
    assert(tba_output_ready(a, t1, 0, 0, 0) == TBA_OK);
    assert(tba_decode(a, nal, 4, 4) == TBA_OK); t2 = r.tag;
    assert(tba_output_ready(a, t1, 64, 8, 8) == TBA_OK);
    assert(tba_acquire(a, &f, 5) == TBA_OK && f.tag == t1 && f.pixels == r.dest);
    assert(tba_release(a, &f) == TBA_OK);
    assert(tba_get_stats(a).reordered == 1 && tba_get_stats(a).no_picture == 1);
    (void)t2;

    /* submit failure frees the slot */
    r.fail = 1;
    assert(tba_decode(a, nal, 4, 6) == TBA_ERROR);
    r.fail = 0;
    assert(tba_decode(a, nal, 4, 6) == TBA_OK);
    assert(tba_output_ready(a, r.tag, 1, 1, 1) == TBA_OK);
    assert(tba_acquire(a, &f, 7) == TBA_OK && tba_release(a, &f) == TBA_OK);

    /* restart: tag from an earlier run is unknown, quarantines */
    t1 = r.tag;
    tba_stop(a);
    assert(tba_drained(a) && tba_start(a) == TBA_OK);
    assert(tba_decode(a, nal, 4, 8) == TBA_OK);
    assert(tba_output_ready(a, t1, 1, 1, 1) == TBA_FAULT && tba_faulted(a));
    assert(tba_decode(a, nal, 4, 9) == TBA_STOPPED && !tba_drained(a));
    tba_destroy(a);
    puts("PASS frames, backpressure, overlap, duplicate, reorder, submit failure, restart tag");

    /* unknown future tag, wrong no-picture tag, oversize */
    memset(&r, 0, sizeof r); a = make(&r, 100, 100);
    assert(tba_decode(a, nal, 4, 0) == TBA_OK);
    assert(tba_output_ready(a, r.tag + 1, 1, 1, 1) == TBA_FAULT);
    assert(tba_output_ready(a, r.tag, 1, 1, 1) == TBA_REJECTED);
    tba_destroy(a);
    memset(&r, 0, sizeof r); a = make(&r, 100, 100);
    assert(tba_decode(a, nal, 4, 0) == TBA_OK); t1 = r.tag;
    assert(tba_output_ready(a, t1, 0, 0, 0) == TBA_OK);
    assert(tba_decode(a, nal, 4, 0) == TBA_OK);
    assert(tba_output_ready(a, t1, 0, 0, 0) == TBA_FAULT); /* no picture must be current */
    tba_destroy(a);
    memset(&r, 0, sizeof r); a = make(&r, 100, 100);
    assert(tba_decode(a, nal, 4, 0) == TBA_OK);
    assert(tba_output_ready(a, r.tag, CAP + 1, 1, 1) == TBA_FAULT);
    tba_destroy(a);
    puts("PASS unknown tag, stale no-picture tag and oversize quarantine");

    /* decoder deadline, late callback rejected */
    memset(&r, 0, sizeof r); a = make(&r, 10, 10);
    assert(tba_decode(a, nal, 4, 0) == TBA_OK);
    assert(tba_poll(a, 9) == TBA_OK && tba_poll(a, 10) == TBA_FAULT);
    assert(tba_output_ready(a, r.tag, 1, 1, 1) == TBA_REJECTED);
    assert(tba_get_stats(a).late == 1 && !tba_drained(a));
    tba_destroy(a);
    /* reader deadline; stale decoder deadline during READING is ignored */
    memset(&r, 0, sizeof r); a = make(&r, 10, 50);
    assert(tba_decode(a, nal, 4, 0) == TBA_OK);
    assert(tba_output_ready(a, r.tag, 1, 1, 1) == TBA_OK);
    assert(tba_acquire(a, &f, 5) == TBA_OK);
    assert(tba_poll(a, 20) == TBA_OK && !tba_faulted(a));
    assert(tba_poll(a, 55) == TBA_FAULT && tba_release(a, &f) == TBA_REJECTED);
    tba_destroy(a);
    /* tag space exhaustion fails closed */
    memset(&r, 0, sizeof r); a = make(&r, 10, 10);
    a->p.last = UINT32_MAX;
    assert(tba_decode(a, nal, 4, 0) == TBA_STOPPED && r.calls == 0);
    tba_destroy(a);
    puts("PASS decoder/reader deadlines, late callback, tag exhaustion");
}

/* ---- threaded fake decoder: writes a tag pattern into the destination ---- */
typedef struct {
    pthread_mutex_t m;
    pthread_cond_t c;
    int pending, quit;
    void *dest;
    uint32_t tag, seed;
    tba_adapter *a;
} worker;

static uint32_t rnd(uint32_t *s)
{
    *s ^= *s << 13; *s ^= *s >> 17; *s ^= *s << 5;
    return *s;
}

static void nap_us(unsigned us)
{
    struct timespec ts;
    ts.tv_sec = 0;
    ts.tv_nsec = (long)us * 1000L;
    nanosleep(&ts, NULL);
}

static int w_submit(void *ctx, void *dest, uint32_t cap, const void *in,
                    uint32_t len, uint32_t tag)
{
    worker *w = ctx;
    (void)cap; (void)in; (void)len;
    pthread_mutex_lock(&w->m);
    assert(!w->pending);          /* adapter never sends two at once */
    w->pending = 1; w->dest = dest; w->tag = tag;
    pthread_cond_signal(&w->c);
    pthread_mutex_unlock(&w->m);
    return 0;
}

static void *w_main(void *arg)
{
    worker *w = arg;
    for (;;) {
        void *dest; uint32_t tag, bytes;
        pthread_mutex_lock(&w->m);
        while (!w->pending && !w->quit) pthread_cond_wait(&w->c, &w->m);
        if (!w->pending) { pthread_mutex_unlock(&w->m); return NULL; }
        dest = w->dest; tag = w->tag;
        bytes = rnd(&w->seed) % 8u ? CAP : 0;
        w->pending = 0;
        pthread_mutex_unlock(&w->m);
        nap_us(rnd(&w->seed) % 300u);
        if (bytes) memset(dest, (int)(tag & 0xffu), CAP);
        assert(tba_output_ready(w->a, tag, bytes, 16, 16) == TBA_OK);
    }
}

typedef struct {
    tba_adapter *a;
    pthread_mutex_t m;
    int quit;
    uint64_t frames;
    uint32_t seed;
} reader;

/* Mutex, not __sync_*: QNX 6.5.0 GCC 4.4.2 emits library calls for
 * __sync builtins that neither libgcc.a nor libc.so.3 provides. */
static int quitting(reader *r)
{
    int q;
    pthread_mutex_lock(&r->m); q = r->quit; pthread_mutex_unlock(&r->m);
    return q;
}

static void *r_main(void *arg)
{
    reader *r = arg;
    tba_frame f;
    unsigned char want[CAP];
    while (!quitting(r) || !tba_drained(r->a)) {
        if (tba_acquire(r->a, &f, tba_now_ms()) != TBA_OK) {
            if (quitting(r)) tba_stop(r->a);
            nap_us(50);
            continue;
        }
        memset(want, (int)(f.tag & 0xffu), CAP);
        assert(f.bytes == CAP && memcmp(f.pixels, want, CAP) == 0);
        nap_us(rnd(&r->seed) % 300u);
        /* decoder must not have touched the slot while we read it */
        assert(memcmp(f.pixels, want, CAP) == 0);
        assert(tba_release(r->a, &f) == TBA_OK);
        ++r->frames;
    }
    return NULL;
}

static void threaded(void)
{
    worker w;
    reader r;
    tba_ops ops;
    void *d[2];
    uint32_t c[2] = {CAP, CAP}, i = 0;
    pthread_t wt, rt;
    tba_stats st;
    memset(&w, 0, sizeof w); memset(&r, 0, sizeof r);
    pthread_mutex_init(&w.m, NULL); pthread_cond_init(&w.c, NULL);
    pthread_mutex_init(&r.m, NULL);
    w.seed = 0x1234567u; r.seed = 0x89abcdefu;
    ops.submit = w_submit; ops.ctx = &w;
    d[0] = out1; d[1] = out2;
    w.a = r.a = tba_create(&ops, d, c, 5000, 5000);
    assert(w.a && tba_start(w.a) == TBA_OK);
    pthread_create(&wt, NULL, w_main, &w);
    pthread_create(&rt, NULL, r_main, &r);
    while (i < 3000u) {
        tba_status s = tba_decode(w.a, nal, 4, tba_now_ms());
        assert(s == TBA_OK || s == TBA_BUSY);
        if (s == TBA_OK) ++i; else nap_us(20);
        assert(tba_poll(w.a, tba_now_ms()) == TBA_OK);
    }
    /* let the last decode finish before the reader stops the pool */
    while (tba_get_stats(w.a).completed < i) nap_us(50);
    pthread_mutex_lock(&r.m); r.quit = 1; pthread_mutex_unlock(&r.m);
    pthread_join(rt, NULL);
    pthread_mutex_lock(&w.m); w.quit = 1; pthread_cond_signal(&w.c); pthread_mutex_unlock(&w.m);
    pthread_join(wt, NULL);
    st = tba_get_stats(w.a);
    assert(tba_drained(w.a) && !tba_faulted(w.a));
    assert(st.submitted == i && st.completed == i && !st.late && !st.unknown_tag);
    assert(r.frames + st.no_picture <= i && r.frames > 0);
    printf("PASS threaded: submitted=%u completed=%llu rendered=%llu no_picture=%llu\n",
           i, (unsigned long long)st.completed, (unsigned long long)r.frames,
           (unsigned long long)st.no_picture);
    tba_destroy(w.a);
    pthread_cond_destroy(&w.c); pthread_mutex_destroy(&w.m);
    pthread_mutex_destroy(&r.m);
}

int main(void)
{
    deterministic();
    threaded();
    return 0;
}

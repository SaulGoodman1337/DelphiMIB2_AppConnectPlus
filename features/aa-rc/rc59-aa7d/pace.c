/* RC50 pace=<ms>: playout buffer against stutter.
 *
 * Measurement (docs/test-20261203-2233-jitter-rc48.md): the phone captures
 * pictures evenly (16.7 ms apart) but they arrive in bursts: 40..100 ms
 * nothing, then several pictures 7..9 ms apart. Shown on arrival, half of a
 * burst is never visible on a 60 Hz panel.
 *
 * With pace=N (20..150) a video packet is no longer decoded on the receive
 * thread. pipeline_decode copies it into a queue and returns 0 at once (the
 * OEM caller then acknowledges the frame to the phone as before). A thread of
 * our own decodes and shows it at
 *     due = phone timestamp + base + N ms
 * where base is the smallest (arrival - timestamp) seen, i.e. the fastest
 * path, slowly rising so that it follows clock drift, and reset when it jumps
 * by more than 2 s (new session). A picture that arrives later than its due
 * time is shown at once. So pictures that arrive in a burst leave it evenly
 * spaced, at the price of N ms more delay between phone and display.
 *
 * Queue: PACE_SLOTS packets of at most PACE_BYTES, single producer (receive
 * thread), single consumer (pace thread), on the heap. A larger packet, a
 * failed allocation or thread start: decoded directly as with pace=0.
 * Queue full: the receive thread waits (the consumer never holds a packet
 * longer than N + 50 ms, and stops holding when 24 are queued).
 *
 * Teardown (pipeline_flush, pipeline_uninit, both on the receive thread):
 * pace_quiesce() makes the consumer discard what is queued and waits until
 * it is idle, so no packet of ours is in the decoder and the video object is
 * not touched afterwards (rule from RC44).
 *
 * jitter.log (jitter=1), one line per second with pictures:
 *   P <us> n=<shown> late=<shown after their due time> hold=<longest hold us> q=<max queued>
 * profile.log: lat (arrival to display) now includes the hold time. */
#define PACE_SLOTS 32u
#define PACE_BYTES 0x18000u
typedef struct { video_obj *o; u32 len, due, t_in; int timed; } pace_slot;
typedef struct {
    sem_slot items;
    volatile u32 head, tail;
    volatile int busy, drop;
    int thread;                  /* 1 = running, -1 = could not start */
    u32 tid, base, have;
    u32 hold_max_us;             /* pace + 50 ms */
    u32 p_t0, p_n, p_late, p_hold, p_q;
    pace_slot s[PACE_SLOTS];
    unsigned char data[PACE_SLOTS][PACE_BYTES];
} pace_state;

static const char pace_p[] = "P %u n=%u late=%u hold=%u q=%u\n";

static void pace_stat(pace_state *st, u32 now, u32 held, int late, u32 q)
{
    jit_state *j = (jit_state *)cfg_state.jitter;
    char line[80];
    int n;
    if (!j || j->fd < 0) return;
    if (st->p_n && now - st->p_t0 >= 1000000u) {
        n = oem_snprintf(line, sizeof line, pace_p, now, st->p_n, st->p_late, st->p_hold, st->p_q);
        if (n > 0) oem_write(j->fd, line, (u32)n < sizeof line ? (u32)n : sizeof line - 1);
        st->p_n = 0; st->p_late = 0; st->p_hold = 0; st->p_q = 0;
    }
    if (!st->p_n) st->p_t0 = now;
    ++st->p_n;
    if (late) ++st->p_late;
    if (held > st->p_hold) st->p_hold = held;
    if (q > st->p_q) st->p_q = q;
}

THREAD_ENTRY static void *pace_main(void *arg)
{
    pace_state *st = (pace_state *)arg;
    for (;;) {
        u32 t, t_start, now;
        pace_slot *sl;
        int late = 0;
        wait_sem(&st->items);
        __atomic_store_n(&st->busy, 1, __ATOMIC_SEQ_CST);
        cpu_pin();
        t = __atomic_load_n(&st->tail, __ATOMIC_SEQ_CST);
        sl = &st->s[t & (PACE_SLOTS - 1)];
        t_start = now = now_us();
        for (;;) {
            u32 d = sl->due - now;
            if (__atomic_load_n(&st->drop, __ATOMIC_SEQ_CST)) break;
            if ((int)d <= 0) { late = (int)d < -2000; break; }
            if (d > st->hold_max_us) break;                                     /* clock jump: do not hold */
            if (__atomic_load_n(&st->head, __ATOMIC_SEQ_CST) - t > 24u) break;   /* backlog: catch up */
            if (d < 1000u) break;
            oem_delay(d >= 5000u ? 5u : 1u);
            now = now_us();
        }
        if (!__atomic_load_n(&st->drop, __ATOMIC_SEQ_CST)) {
            u32 q = __atomic_load_n(&st->head, __ATOMIC_SEQ_CST) - t;
            decode_one(sl->o, st->data[t & (PACE_SLOTS - 1)], sl->len, sl->t_in, sl->timed);
            pace_stat(st, now, now - t_start, late, q);
        }
        __atomic_store_n(&st->tail, t + 1, __ATOMIC_SEQ_CST);
        __atomic_store_n(&st->busy, 0, __ATOMIC_SEQ_CST);
    }
    return 0;
}

static void pace_wait_idle(pace_state *st)
{
    while (__atomic_load_n(&st->head, __ATOMIC_SEQ_CST) != __atomic_load_n(&st->tail, __ATOMIC_SEQ_CST)
           || __atomic_load_n(&st->busy, __ATOMIC_SEQ_CST))
        oem_delay(1);
}

/* receive thread: discard what is queued, wait until the pace thread is idle */
static void pace_quiesce(void)
{
    pace_state *st = (pace_state *)cfg_state.pace;
    if (!st || st->thread != 1) return;
    __atomic_store_n(&st->drop, 1, __ATOMIC_SEQ_CST);
    pace_wait_idle(st);
    __atomic_store_n(&st->drop, 0, __ATOMIC_SEQ_CST);
    st->have = 0;
}

/* receive thread: 1 = packet queued, 0 = caller decodes it now */
static int pace_put(video_obj *o, unsigned long long ts, const void *data, u32 len, u32 t_in, int timed)
{
    int ms = cfg_get()->num[K_PACE];
    pace_state *st;
    pace_slot *sl;
    u32 now, off, h, i;
    if (!ms) return 0;
    st = (pace_state *)cfg_state.pace;
    if (!st) {
        st = (pace_state *)CFG_NEW(sizeof(pace_state));
        if (!st) return 0;
        st->head = 0; st->tail = 0; st->busy = 0; st->drop = 0; st->have = 0; st->base = 0;
        st->p_t0 = 0; st->p_n = 0; st->p_late = 0; st->p_hold = 0; st->p_q = 0;
        st->hold_max_us = 50000u;
        for (i = 0; i < (u32)ms; ++i) st->hold_max_us += 1000u;     /* ms * 1000 */
        st->thread = -1;
        if (oem_sem_init(&st->items, 0, 0) == 0 && oem_pthread_create(&st->tid, 0, pace_main, st) == 0)
            st->thread = 1;
        cfg_state.pace = st;
    }
    if (st->thread != 1) return 0;
    if (len > PACE_BYTES) { pace_wait_idle(st); return 0; }   /* keeps the order */
    now = t_in ? t_in : now_us();
    off = now - (u32)ts;
    if (!st->have || (int)(off - st->base) < 0 || off - st->base > 2000000u) st->base = off;
    else st->base += 30u;                /* follows clock drift up to 1.8 ms/s at 60 pictures/s */
    st->have = 1;
    h = __atomic_load_n(&st->head, __ATOMIC_SEQ_CST);
    while (h - __atomic_load_n(&st->tail, __ATOMIC_SEQ_CST) >= PACE_SLOTS) oem_delay(1);
    sl = &st->s[h & (PACE_SLOTS - 1)];
    sl->o = o; sl->len = len; sl->t_in = t_in; sl->timed = timed;
    sl->due = (u32)ts + st->base + st->hold_max_us - 50000u;
    oem_memcpy(st->data[h & (PACE_SLOTS - 1)], data, len);
    __atomic_store_n(&st->head, h + 1, __ATOMIC_SEQ_CST);
    oem_sem_post(&st->items);
    return 1;
}

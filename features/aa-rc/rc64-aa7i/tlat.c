/* RC60 tlat=1: touch -> first video picture, measured inside AndroidAuto.
 * -> <card>/mods/log/tlat.log
 *
 * Counterpart of the HMI component aatouch (aatouch.log), which measures the
 * Java part of the path (DSI updateGesture2 -> DSIAndroidAuto2.postTouchEvent).
 * This file measures the native part behind it:
 *
 *   T <us> a=<action> n=<pointers> x=<x> y=<y> mv=<moves> tid=<thread>
 *       InputSource::reportTouch is called (six_touch, AA GOT 0x1761b0), i.e.
 *       the moment the radio hands the touch to the library that sends it to
 *       the phone. One line per DOWN (0), UP (1), POINTER_DOWN/UP (5/6) and
 *       for the first MOVE (2) after a DOWN; further MOVEs are only counted
 *       (mv on the next DOWN/UP line = MOVEs since the last DOWN/UP, the logged first one included), so a drag does not flood the log.
 *   V <us> rt=<us> gap=<us> len=<bytes>
 *       the first video picture handed to the decoder after a T line
 *       (pipeline_decode, decode thread). rt = time since the T line, i.e. the
 *       round trip radio -> dongle -> phone (input, app, render, encode) ->
 *       dongle -> radio up to the decoder input. gap = time since the picture
 *       before: if gap is close to rt, the phone sent nothing in between and
 *       this picture is most likely the answer to the touch; a small gap means
 *       the stream was running anyway (animation/map) and rt is only an upper
 *       bound for the answer.
 *   S <us> n=<V lines> sum=<rt us total, avg = sum/n> max=<rt us> miss=<T without V within 1 s>
 *       every 10 s with touches: summary for reading on the card.
 *
 * Decoder time (6.7 ms average, profile.log) and display come on top of rt.
 * The touch line is written on the library thread that calls reportTouch,
 * the V line on the decode thread; the hand over is one word (t_arm) that the
 * decode thread swaps to 0, so each T gets at most one V. State on the heap,
 * pointer in cfg_state.tlat (RC60, directly after buf). Lines go through the
 * log ring (logbuf.c): no card I/O on either thread. */
typedef struct {
    int fd;
    volatile u32 t_arm;          /* now_us()|1 of the last T line, 0 = no T waiting */
    u32 last_frame, mv, win0, n, sum, max, miss, any;
} tl_state;

static const char tl_name[] = "tlat.log";
static const char tl_head[] =
    "# aa-tlat v1 (RC60): T=reportTouch V=1st picture after T S=10s sum\n";
static const char tl_t[] = "T %u a=%d n=%d x=%u y=%u mv=%u tid=%d\n";
static const char tl_v[] = "V %u rt=%u gap=%u len=%u\n";
static const char tl_s[] = "S %u n=%u sum=%u max=%u miss=%u\n";

static tl_state *tl_get(int make)
{
    tl_state *t = (tl_state *)cfg_state.tlat;
    u32 i;
    if (t || !make || !cfg_get()->num[K_TLAT]) return t;
    t = (tl_state *)CFG_NEW(sizeof(tl_state));
    if (!t) return 0;
    for (i = 0; i < sizeof(tl_state); ++i) ((char *)t)[i] = 0;
    t->fd = log_open(0, tl_name);
    if (t->fd >= 0) oem_write(t->fd, tl_head, sizeof tl_head - 1);
    if (!__atomic_compare_exchange_n(&cfg_state.tlat, &(void *){0}, t, 0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST))
        return (tl_state *)cfg_state.tlat;   /* the other thread was first; ours stays unused (one small leak, once) */
    return t;
}

static void tl_line(tl_state *t, const char *f, u32 a, u32 b, u32 c, u32 d, u32 e, u32 g, u32 h)
{
    char line[96];
    int n = oem_snprintf(line, sizeof line, f, a, b, c, d, e, g, h);
    if (n > 0) oem_write(t->fd, line, (u32)n < sizeof line ? (u32)n : sizeof line - 1);
}

/* library thread, from six_touch before the real reportTouch */
static void tl_touch(int a, int n, u32 x, u32 y)
{
    tl_state *t = tl_get(1);
    u32 now, arm;
    if (!t || t->fd < 0) return;
    if (a == 2 && t->mv++) return;       /* only the first MOVE after DOWN */
    if (a != 2 && a != 0 && a != 1 && a != 5 && a != 6) return;
    now = now_us();
    arm = __atomic_exchange_n(&t->t_arm, now | 1, __ATOMIC_SEQ_CST);
    if (arm && now - arm > 1000000u) ++t->miss;
    tl_line(t, tl_t, now, (u32)a, (u32)n, x, y, a == 2 ? 0 : t->mv, (u32)CR_PTHREAD_SELF());
    if (a != 2) t->mv = 0;
}

/* decode thread, from pipeline_decode */
static void tl_frame(u32 len)
{
    tl_state *t = tl_get(0);
    u32 now, arm, rt;
    if (!t || t->fd < 0) return;
    now = now_us();
    arm = t->t_arm ? __atomic_exchange_n(&t->t_arm, 0, __ATOMIC_SEQ_CST) : 0;
    if (arm) {
        rt = now - (arm & ~1u);
        if (rt > 1000000u) {
            ++t->miss;
        } else {
            tl_line(t, tl_v, now, rt, t->last_frame ? now - t->last_frame : 0, len, 0, 0, 0);
            ++t->n; t->sum += rt;
            if (rt > t->max) t->max = rt;
        }
        if (!t->any) { t->any = 1; t->win0 = now; }
    }
    if (t->any && now - t->win0 >= 10000000u) {
        tl_line(t, tl_s, now, t->n, t->sum, t->max, t->miss, 0, 0);
        t->any = 0; t->n = 0; t->sum = 0; t->max = 0; t->miss = 0;
    }
    t->last_frame = now;
}

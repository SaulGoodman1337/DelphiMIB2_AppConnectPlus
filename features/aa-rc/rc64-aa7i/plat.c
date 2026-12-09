/* RC64 plat=1: transport round trip radio <-> phone, measured with the
 * protocol's own ping. -> <card>/mods/log/plat.log
 *
 * tlat.log (RC60) measures touch -> first changed picture: radio -> dongle ->
 * WLAN -> phone (input, app, render, encode) -> WLAN -> dongle -> radio. It
 * cannot tell the transport from the phone's render and encode time. This
 * module measures the transport alone: the radio sends a PingRequest (control
 * channel, type 0x000b) and the phone answers with a PingResponse (0x000c)
 * that carries the same time stamp. The answer is made by the phone's
 * receiver thread, no app, no rendering, no encoder. So
 *   rtt            = USB + dongle + WLAN down + phone + WLAN up + dongle + USB
 *   tlat rt - rtt  = what the phone needs for input, render and encode.
 *
 * Two kinds of ping:
 *   k=1  with a touch DOWN (six_touch, after the real reportTouch, at most
 *        every 200 ms): sent at a moment the phone did not choose, exactly
 *        when a touch travels. If the phone's WLAN sleeps between two
 *        beacons while the picture is still, these are slow.
 *   k=2  right after a PingRequest of the phone arrived (about once a
 *        second, receive thread): the phone's WLAN is awake for sure. This is
 *        the floor.
 * k=1 clearly slower than k=2 = power save / wake up on the way down.
 *
 * Time stamp: 35 bit varint, low 32 bit = now_us(), bits 32..34 = kind. The
 * OEM never sends a PingRequest itself and the dongle's replacement pings
 * (link, MITM only) carry 0, so kind != 0 marks our answers; they are not
 * shown to the library.
 *
 *   P <us> k=<1|2> rtt=<us> vgap=<us since the last video picture at send time>
 *   S <us> t=<n>/<sum us>/<max us> p=<n>/<sum us>/<max us> lost=<pings without answer>
 *       every 10 s with answers (t = k=1, p = k=2; average = sum/n)
 *
 * Sending: MessageRouter::queueOutgoing through six.c (s->qout), the same way
 * the once-per-session messages and the link answers go. From the touch
 * thread only while the session lives: router known, its ChannelManager
 * pointer set (cleared by MessageRouter::shutdown, RC62) and a video picture
 * within the last second (the phone sends one every 100 ms even when nothing
 * moves). State on the heap, pointer in cfg_state.plat (RC64, directly after
 * buf). Lines go through the log ring (logbuf.c). All ARM code. */
#ifndef PIPE_HOST_TEST
#define PL_MR_CM 0x4fcu      /* MessageRouter: ChannelManager *, 0 after shutdown (radio.c LIB_MR_CM) */
#define PL_TOUCH_GAP 200000u
#define PL_LOST 2000000u

typedef struct {
    int fd;
    volatile u32 last_frame;     /* now_us()|1 of the last video picture */
    volatile u32 sent[3];        /* now_us()|1 of the ping of kind 1/2 that is still open, 0 = none */
    u32 last_touch;
    u32 vgap[3];                 /* time since the last picture when the open ping was sent */
    u32 win0, any;
    u32 n[3], sum[3], max[3], lost;
} pl_state;

static const char pl_name[] = "plat.log";
static const char pl_head[] =
    "# aa-plat v1 (RC64): P us k(1=with touch DOWN 2=after phone ping) rtt us vgap us | S 10 s: t=n/sum/max p=n/sum/max lost\n";
static const char pl_p[] = "P %u k=%u rtt=%u vgap=%u\n";
static const char pl_s[] = "S %u t=%u/%u/%u p=%u/%u/%u lost=%u\n";

static pl_state *pl_get(int make)
{
    pl_state *p = (pl_state *)cfg_state.plat;
    u32 i;
    if (p || !make || !cfg_get()->num[K_PLAT]) return p;
    p = (pl_state *)CFG_NEW(sizeof(pl_state));
    if (!p) return 0;
    for (i = 0; i < sizeof(pl_state); ++i) ((char *)p)[i] = 0;
    p->fd = log_open(0, pl_name);
    if (p->fd >= 0) oem_write(p->fd, pl_head, sizeof pl_head - 1);
    if (!__atomic_compare_exchange_n(&cfg_state.plat, &(void *){0}, p, 0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST))
        return (pl_state *)cfg_state.plat;   /* the other thread was first (one small leak, once) */
    return p;
}

static void pl_line(pl_state *p, const char *f, u32 a, u32 b, u32 c, u32 d, u32 e, u32 g, u32 h, u32 i)
{
    char line[112];
    int n = oem_snprintf(line, sizeof line, f, a, b, c, d, e, g, h, i);
    if (n > 0) oem_write(p->fd, line, (u32)n < sizeof line ? (u32)n : sizeof line - 1);
}

/* decode thread, from pipeline_decode */
static void pl_frame(void)
{
    pl_state *p = (pl_state *)cfg_state.plat;
    if (p) p->last_frame = now_us() | 1;
}

/* kind 1: touch thread (six_touch), kind 2: receive thread (six_route) */
static void pl_ping(int kind)
{
    six_state *s = six_get();
    pl_state *p = pl_get(1);
    void *router;
    u8 m[8];
    u32 now, old, lf;
    if (!p || p->fd < 0 || !s || !s->qout || !(router = s->router)) return;
    now = now_us();
    if (kind == 1) {
        if (p->last_touch && now - p->last_touch < PL_TOUCH_GAP) return;
        lf = p->last_frame;
        if (!lf || now - lf > 1000000u) return;                           /* no running session */
        if (!*(void *volatile *)((u8 *)router + PL_MR_CM)) return;        /* router shut down */
        p->last_touch = now | 1;
    }
    lf = p->last_frame;
    p->vgap[kind] = lf ? now - (lf & ~1u) : 0;
    old = __atomic_exchange_n(&p->sent[kind], now | 1, __ATOMIC_SEQ_CST);
    if (old && now - old > PL_LOST) ++p->lost;
    m[0] = 0; m[1] = 0x0b;                       /* PingRequest {1: timestamp} */
    m[2] = 0x08;
    m[3] = (u8)(now | 0x80); m[4] = (u8)((now >> 7) | 0x80); m[5] = (u8)((now >> 14) | 0x80);
    m[6] = (u8)((now >> 21) | 0x80); m[7] = (u8)(((now >> 28) & 0x0f) | ((u32)kind << 4));
    tr_note_buf('>', 0, m, sizeof m);
    s->qout(router, 0, m, sizeof m);
}

/* receive thread, from six_route for type 0x000c. 1 = ours, not for the library */
static int pl_pong(const void *spp)
{
    pl_state *p = (pl_state *)cfg_state.plat;
    const u32 *io = spp ? ((const u32 *const *)spp)[1] : 0;
    const u8 *b;
    u32 n, ts, kind, now, rtt;
    if (!io || !io[0] || io[3] < io[2] + 2) return 0;
    b = (const u8 *)io[0] + io[2] + 2;
    n = io[3] - io[2] - 2;
    if (n < 6 || b[0] != 0x08 || !(b[1] & b[2] & b[3] & b[4] & 0x80) || (b[5] & 0x80)) return 0;
    kind = b[5] >> 4;
    if (kind != 1 && kind != 2) return 0;
    if (!p || p->fd < 0) return 1;
    ts = (b[1] & 0x7fu) | ((b[2] & 0x7fu) << 7) | ((b[3] & 0x7fu) << 14) | ((b[4] & 0x7fu) << 21) | ((b[5] & 0x0fu) << 28);
    now = now_us();
    rtt = now - ts;
    __atomic_compare_exchange_n(&p->sent[kind], &(u32){ts | 1}, 0, 0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
    if (rtt > PL_LOST) { ++p->lost; return 1; }
    pl_line(p, pl_p, now, kind, rtt, p->vgap[kind], 0, 0, 0, 0);
    ++p->n[kind]; p->sum[kind] += rtt;
    if (rtt > p->max[kind]) p->max[kind] = rtt;
    if (!p->any) { p->any = 1; p->win0 = now; }
    if (now - p->win0 >= 10000000u) {
        pl_line(p, pl_s, now, p->n[1], p->sum[1], p->max[1], p->n[2], p->sum[2], p->max[2], p->lost);
        p->any = 0; p->lost = 0;
        p->n[1] = p->n[2] = p->sum[1] = p->sum[2] = p->max[1] = p->max[2] = 0;
    }
    return 1;
}
#else
static void pl_frame(void) {}
#endif

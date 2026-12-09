/* RC10 nav trace (issue #5). RC11-RC13 changes: phone_gal() call in
 * nav_gal_start, ARM thread entry (RC12), vtable check accepts AndroidAuto
 * PLT addresses and log in /sdc1/mods/log (RC13) (copied from aa-rc/rc10-navtrace, commit 162c0cc): announce the OEM NavigationStatusEndpoint of
 * libautoreceiver to the phone and log what the phone sends. Log only: no
 * cluster, DSI, BAP or datapool write.
 *
 * AndroidAuto (OEM SHA-256 797264de...1e0) never instantiates this endpoint
 * (PR #41), but the class is complete in libautoreceiver (SHA-256
 * e14aa58d...c92d). We build one object of it and attach our own callback
 * object; OEM code does discovery, parsing and channel handling.
 *
 * Hook: the ARM bl GalReceiver::start at 0x11eb94 becomes blx nav_gal_start.
 * All AA services (IDs 1..8) are registered by then and the phone has not
 * connected yet, so the extra service is part of the service discovery.
 *
 * Config (aa.cfg): navtrace=0 (default) does nothing at all: no allocation,
 * no thread, no file, no registration -> exactly RC9. navtrace=1 announces
 * the service and sends NavigationStatusStart (0x8001) once the phone opens
 * the channel. navtrace=2 announces only (no start message), for comparison.
 * navtrace_log= path, default /sdc1/mods/log/nav.log.
 *
 * Callbacks run on the receiver thread. They only format one line into a ring
 * buffer (try-lock, drop on contention, never wait). A logger thread wakes
 * every 200 ms, sends the deferred start message and writes the ring to the
 * file, so SD card latency never blocks the receiver.
 *
 * Layout evidence (ELF VAs; see docs/analysis/aa-cluster-navigation-trace-design.md):
 *   ProtocolEndpointBase ctor inline in AndroidAuto 0x1208fc: +0 vtable,
 *   +4 open, +5 channel, +8 MessageRouter* (= GalReceiver*, 0x120d84),
 *   +0xc service id, +0x10 raw-message flag (MessageRouter::routeMessage).
 *   NavigationStatusEndpoint (lib): +0x14 minimum_interval_ms, +0x18..+0x20
 *   ImageOptions (type 1 only), +0x24 type, +0x28 refcount*, +0x2c callback*.
 *   The refcount is only touched by the endpoint destructors, which never run.
 */

#ifndef NAV_HOST_TEST
#define OEM_NEW        ((void *(*)(u32))0x10513c)                 /* operator new */
#define OEM_GAL_START  ((int (*)(void *))0x104aac)                /* GalReceiver::start */
#define OEM_REGISTER   ((int (*)(void *, void *))0x104df4)        /* GalReceiver::registerService */
#define GOT_BT_VTABLE  0x176520     /* R_ARM_GLOB_DAT "vtable for BluetoothEndpoint" */
#endif

/* libautoreceiver offsets (relative to the library load base) */
#define LIB_BT_VTABLE   0x116f80u
#define LIB_NAV_VTABLE  0x117168u
#define LIB_NAV_START   0x7fe30u    /* NavigationStatusEndpoint::start() */
#define LIB_EP_CLOSED   0x82850u    /* ProtocolEndpointBase::onChannelClosed */
#define LIB_EP_OPENED   0x82834u    /* ProtocolEndpointBase::onChannelOpened */
#define LIB_NAV_ROUTE   0x805f4u
#define LIB_NAV_DISC    0x7fef8u
/* RC13: AndroidAuto imports the ProtocolEndpointBase channel functions
 * through PLT entries with a non-zero st_value (canonical address). The
 * dynamic linker therefore resolves the R_ARM_ABS32 vtable relocations of
 * libautoreceiver to these AndroidAuto PLT stubs, not to the library code
 * (RC12 on the device: "E vtable mismatch", lib=78100000). Both are the same
 * function; the wrappers always call the library function directly. */
#define AA_EP_OPENED    0x104914u   /* PLT ProtocolEndpointBase::onChannelOpened */
#define AA_EP_CLOSED    0x104bc0u   /* PLT ProtocolEndpointBase::onChannelClosed */
static int ep_slot_ok(u32 v, u32 in_lib, u32 aa_plt) { return v == in_lib || v == aa_plt; }

enum { VT_WORDS = 10, VT_CLOSED = 4, VT_OPENED = 6, VT_ROUTE = 7, VT_DISC = 9 };

#define NAV_FIRST_ID 9      /* AA itself uses 1..8 (counter at sp+0x1ff, 0x11e4f8) */
#define NAV_LAST_ID 32
#define NAV_TYPE_ENUM 2     /* InstrumentClusterType: 1 IMAGE, 2 ENUM (validator 0x92bbc: 1..2) */
#define NAV_MIN_INTERVAL_MS 500
#define NAV_SLOTS 64        /* power of two */
#define NAV_LINE 256
#define NAV_ROAD_MAX 64

typedef struct {
    const u32 *vt;
    unsigned char open, channel, pad0[2];
    void *router;
    u32 id;
    unsigned char raw, pad1[3];
    int min_interval_ms;
    int img_w, img_h, img_depth;
    int type;
    volatile int *refcount;
    void *callback;
} nav_ep;

typedef struct {
    int fd;
    u32 sec0;
    u32 tid;
    int mode;                     /* navtrace value 1 or 2 */
    void *gal;
    nav_ep *volatile ep;
    volatile int open_pending;
    volatile int refcount;
    const void *callback_vt;      /* the callback object: just its vtable */
    u32 lib;
    u32 vt[VT_WORDS];             /* copy of the OEM vtable, two slots wrapped */
    volatile int lock;
    u32 head, tail, dropped;
    char out[NAV_LINE];
    char slot[NAV_SLOTS][NAV_LINE];
    volatile int nstatus;   /* RC38: last NavigationStatus (1 ACTIVE, 2 INACTIVE, 3 REROUTING), -1 = none yet */
    volatile u32 guide_sec; /* RC38: monotonic second of the last guidance message, 0 = none */
} nav_state;

extern nav_state *nav;            /* aa.ld: zero-filled RW tail */

static const char nav_default_log[] = "nav.log";   /* RC15: name in <card>/mods/log, see log_open */
static const char nav_head[] = "# aa-nav v1: s.ms kind fields (RC10 nav trace)\n";
static const char f_begin[] = "B mode=%d lib=%x gal=%x\n";
static const char f_vt[] = "E vtable mismatch, not registered\n";
static const char f_reg[] = "R id=%u ok=%d\n";
static const char f_open[] = "O ch=%u\n";
static const char f_close[] = "C ch=%u\n";
static const char f_start[] = "N start sent\n";
static const char f_status[] = "S %d\n";
static const char f_turn[] = "T side=%d ev=%d ang=%d num=%d img=%u rlen=%u road=%s\n";
static const char f_dist[] = "D m=%d s=%d e3=%d u=%d\n";
static const char f_drop[] = "X dropped=%u\n";
static const char f_time[] = "%u.%03u ";
static const char hexdig[] = "0123456789abcdef";

static int try_lock(nav_state *n)
{
    return __atomic_exchange_n(&n->lock, 1, __ATOMIC_ACQUIRE) == 0;
}

static void unlock(nav_state *n)
{
    __atomic_store_n(&n->lock, 0, __ATOMIC_RELEASE);
}

static u32 nav_len(const char *s)
{
    u32 i = 0;
    while (s[i]) ++i;
    return i;
}

/* "s.ms " since the trace started; no division helper needed. */
static int stamp(nav_state *n, char *buf)
{
    qnx_timespec ts;
    u32 ms = 0, s = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) {
        s = ts.sec - n->sec0;
        ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);   /* nsec / 10^6 */
        if (ms > 999) ms = 999;
    }
    return oem_snprintf(buf, NAV_LINE, f_time, s, ms);
}

/* Any thread. Never blocks: a busy ring or a full ring drops the line. */
static void emit(nav_state *n, const char *line)
{
    u32 i, len = nav_len(line);
    char *dst;
    if (len >= NAV_LINE) len = NAV_LINE - 1;
    if (!try_lock(n)) { __atomic_fetch_add(&n->dropped, 1, __ATOMIC_RELAXED); return; }
    if (n->head - n->tail >= NAV_SLOTS) {
        unlock(n);
        __atomic_fetch_add(&n->dropped, 1, __ATOMIC_RELAXED);
        return;
    }
    dst = n->slot[n->head & (NAV_SLOTS - 1)];
    for (i = 0; i < len; ++i) dst[i] = line[i];
    dst[len] = 0;
    ++n->head;
    unlock(n);
}

/* printf-style line with timestamp; up to six int arguments. */
static void logf6(nav_state *n, const char *fmt, int a, int b, int c, int d, int e, int f, const char *s)
{
    char buf[NAV_LINE];
    int t = stamp(n, buf);
    if (t < 0 || t >= NAV_LINE) t = 0;
    oem_snprintf(buf + t, NAV_LINE - t, fmt, a, b, c, d, e, f, s);
    emit(n, buf);
}

#define LOG0(n, f) logf6(n, f, 0, 0, 0, 0, 0, 0, 0)
#define LOG1(n, f, a) logf6(n, f, a, 0, 0, 0, 0, 0, 0)
#define LOG3(n, f, a, b, c) logf6(n, f, a, b, c, 0, 0, 0, 0)
#define LOG4(n, f, a, b, c, d) logf6(n, f, a, b, c, d, 0, 0, 0)

/* std::string as used by both binaries (0x1c bytes): +4 inline buffer or
 * heap pointer (capacity > 15), +0x14 size, +0x18 capacity. */
static const unsigned char *str_data(const void *s, u32 *len)
{
    const u32 *w = (const u32 *)s;
    if (!s) { *len = 0; return 0; }
    *len = w[5];
    return w[6] <= 15 ? (const unsigned char *)s + 4 : (const unsigned char *)w[1];
}

/* ---- callback object (vtable called by the OEM endpoint) ---- */

static void cb_dtor(void *self) { (void)self; }   /* static object, never freed */

static u32 nav_mono_sec(void)
{
    qnx_timespec ts;
    return oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0 ? ts.sec : 0;
}

/* RC38 (nav_back): 1 while the phone is guiding. Status ACTIVE/REROUTING, or,
 * when the phone never sent a status, a guidance message in the last 30 s. */
static int nav_active(void)
{
    nav_state *n = nav;
    u32 g;
    if (!n) return 0;
    if (n->nstatus == 1 || n->nstatus == 3) return 1;
    if (n->nstatus == 2 || n->nstatus == 0) return 0;
    g = n->guide_sec;
    return g && nav_mono_sec() - g < 30;
}

static void cb_status(void *self, int status)
{
    (void)self;
    if (nav) { nav->nstatus = status; LOG1(nav, f_status, status); }
}

static void cb_turn(void *self, const void *road, int side, int event,
                    const void *image, int angle, int number)
{
    nav_state *n = nav;
    char hex[2 * NAV_ROAD_MAX + 1];
    u32 rlen, ilen, i, k;
    const unsigned char *r;
    (void)self;
    if (!n) return;
    n->guide_sec = nav_mono_sec();
    r = str_data(road, &rlen);
    str_data(image, &ilen);
    k = rlen < NAV_ROAD_MAX ? rlen : NAV_ROAD_MAX;
    for (i = 0; i < k; ++i) {
        hex[2 * i] = hexdig[r[i] >> 4];
        hex[2 * i + 1] = hexdig[r[i] & 15];
    }
    hex[2 * k] = 0;
    logf6(n, f_turn, side, event, angle, number, (int)ilen, (int)rlen, hex);
}

static void cb_distance(void *self, int meters, int seconds, int display_e3, int unit)
{
    (void)self;
    if (nav) { nav->guide_sec = nav_mono_sec(); LOG4(nav, f_dist, meters, seconds, display_e3, unit); }
}

/* +0 / +4 destructors, +8 status, +0xc turn, +0x10 distance */
static const void *const cb_vtable[] = {
    (const void *)cb_dtor, (const void *)cb_dtor, (const void *)cb_status,
    (const void *)cb_turn, (const void *)cb_distance,
};

/* ---- wrapped endpoint slots ---- */

static void nav_opened(nav_ep *ep, unsigned char ch)
{
    nav_state *n = nav;
    ((void (*)(nav_ep *, unsigned char))(n->lib + LIB_EP_OPENED))(ep, ch);
    LOG1(n, f_open, ch);
    if (n->mode == 1) __atomic_store_n(&n->open_pending, 1, __ATOMIC_RELEASE);
}

static int nav_closed(nav_ep *ep, unsigned char ch)
{
    nav_state *n = nav;
    __atomic_store_n(&n->open_pending, 0, __ATOMIC_RELEASE);
    LOG1(n, f_close, ch);
    return ((int (*)(nav_ep *, unsigned char))(n->lib + LIB_EP_CLOSED))(ep, ch);
}

/* RC21: routeMessage of our own nav endpoint. The legacy IDs 0x8003 status,
 * 0x8004 next turn and 0x8005 distance go unchanged to libautoreceiver
 * (lib + 0x805f4). Every other ID (sent by phones on protocol 1.6/1.7) is
 * logged with its raw bytes and acknowledged with 0, so MessageRouter never
 * reaches sendUnexpectedMessage (device crash 2026-11-30, channel 9).
 * Buffer layout as read at lib 0x80608..0x80624: IoBuffer *b = sp[1],
 * payload = b[0] + b[2] + 2, length = b[3] - b[2] - 2 (type bytes removed).
 * Runs in the receiver thread: format into the ring only. */
static const char f_unk[] = "U type=%x len=%u hex=%s\n";
static const char f_leg[] = "L type=%x len=%u hex=%s\n";   /* RC30 */
#define NAV_UNK_MAX 96            /* 2*96 hex + head < NAV_LINE (256) */

static int nav_route(nav_ep *ep, unsigned char ch, unsigned short type, const u32 *sp)
{
    nav_state *n = nav;
    int legacy = type >= 0x8003 && type <= 0x8005;
    {
        char hex[2 * NAV_UNK_MAX + 1];
        const u32 *b = sp ? (const u32 *)sp[1] : 0;
        const unsigned char *p = 0;
        u32 len = 0, i, k;
        if (b && b[3] >= b[2] + 2) {
            p = (const unsigned char *)(b[0] + b[2] + 2);
            len = b[3] - b[2] - 2;
        }
        k = len < NAV_UNK_MAX ? len : NAV_UNK_MAX;
        for (i = 0; i < k; ++i) {
            hex[2 * i] = hexdig[p[i] >> 4];
            hex[2 * i + 1] = hexdig[p[i] & 15];
        }
        hex[2 * k] = 0;
        /* RC38: keep the guidance state for nav_back, also when the library
         * does not call back (0x8003 {1: status}; 0x8006/0x8007 = 1.7 guidance) */
        if (type == 0x8003 && len >= 2 && p[0] == 0x08) n->nstatus = p[1];
        else if (type >= 0x8004 && type <= 0x8007) n->guide_sec = nav_mono_sec();
        /* RC30: legacy 1.3 messages are logged raw too ("L", ignored by
         * aanav), so a 6.x parse failure in the lib can be decoded later. */
        LOG3(n, legacy ? f_leg : f_unk, (int)type, (int)len, (int)hex);
        if (!legacy) EV('N', type, len, 0, 0);
    }
    if (legacy)
        return ((int (*)(nav_ep *, unsigned char, unsigned short, const u32 *))
                (n->lib + LIB_NAV_ROUTE))(ep, ch, type, sp);
    return 0;
}

/* ---- logger thread ---- */

THREAD_ENTRY static void *nav_main(void *arg)
{
    nav_state *n = (nav_state *)arg;
    oem_write(n->fd, nav_head, sizeof nav_head - 1);
    for (;;) {
        u32 dropped;
        oem_delay(200);
        if (__atomic_exchange_n(&n->open_pending, 0, __ATOMIC_ACQUIRE)) {
            nav_ep *ep = n->ep;
            /* Sends 0x8001 only while the channel is open (start() checks +4). */
            ((void (*)(nav_ep *))(n->lib + LIB_NAV_START))(ep);
            LOG0(n, f_start);
        }
        dropped = __atomic_exchange_n(&n->dropped, 0, __ATOMIC_RELAXED);
        if (dropped) LOG1(n, f_drop, (int)dropped);
        for (;;) {
            u32 len;
            if (!try_lock(n)) break;
            if (n->tail == n->head) { unlock(n); break; }
            {
                const char *src = n->slot[n->tail & (NAV_SLOTS - 1)];
                for (len = 0; src[len]; ++len) n->out[len] = src[len];
            }
            ++n->tail;
            unlock(n);
            oem_write(n->fd, n->out, len);
        }
    }
    return 0;
}

/* ---- setup ---- */

static nav_state *nav_init(const struct cfg *c)
{
    nav_state *n = (nav_state *)OEM_NEW(sizeof(nav_state));
    qnx_timespec ts;
    u32 i;
    if (!n) return 0;
    for (i = 0; i < sizeof(nav_state); ++i) ((char *)n)[i] = 0;
    n->nstatus = -1;
    n->mode = c->num[K_NAV];
    n->refcount = 0x10000000;     /* never reaches 0: nothing ever deletes */
    n->callback_vt = cb_vtable;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) n->sec0 = ts.sec;
    n->fd = log_open(c->str[S_NAV_LOG], nav_default_log);
    if (n->fd < 0) return 0;      /* no log, no announcement */
    if (oem_pthread_create(&n->tid, 0, nav_main, n) != 0) return 0;
    return n;
}

static void nav_register(nav_state *n, void *gal)
{
    u32 lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    const u32 *ov = (const u32 *)(lib + LIB_NAV_VTABLE);
    nav_ep *ep;
    u32 i, id;
    int ok = 0;
    LOG3(n, f_begin, n->mode, (int)lib, (int)gal);
    if (!(*(volatile u32 *)GOT_BT_VTABLE) || ov[VT_ROUTE] != lib + LIB_NAV_ROUTE ||
        ov[VT_DISC] != lib + LIB_NAV_DISC || !ep_slot_ok(ov[VT_OPENED], lib + LIB_EP_OPENED, AA_EP_OPENED) ||
        !ep_slot_ok(ov[VT_CLOSED], lib + LIB_EP_CLOSED, AA_EP_CLOSED)) {
        LOG0(n, f_vt);
        return;
    }
    ep = (nav_ep *)OEM_NEW(sizeof(nav_ep));
    if (!ep) return;
    n->lib = lib;
    for (i = 0; i < VT_WORDS; ++i) n->vt[i] = ov[i];
    n->vt[VT_OPENED] = (u32)nav_opened;
    n->vt[VT_CLOSED] = (u32)nav_closed;
    n->vt[VT_ROUTE] = (u32)nav_route;     /* RC21 */
    for (i = 0; i < sizeof(nav_ep); ++i) ((char *)ep)[i] = 0;
    ep->vt = n->vt + 2;           /* address point */
    ep->router = gal;
    ep->min_interval_ms = NAV_MIN_INTERVAL_MS;
    ep->type = NAV_TYPE_ENUM;
    ep->refcount = &n->refcount;
    ep->callback = &n->callback_vt;
    for (id = NAV_FIRST_ID; id <= NAV_LAST_ID && !ok; ++id) {
        ep->id = id;
        ok = OEM_REGISTER(gal, ep) != 0;
    }
    if (!ok) ep->id = 0;
    LOG3(n, f_reg, (int)(ok ? ep->id : 0), ok, 0);
    if (ok) {
        n->gal = gal;
        n->ep = ep;
    }
}

/* RC11: phone trace registration (phone.c), after the nav service. */
static void phone_gal(const struct cfg *c, void *gal);
static void crash_init(void);   /* RC22 (crash.c) */
static void media_gal(const struct cfg *c, void *gal);   /* RC20 (media.c) */
static void gps_gal(const struct cfg *c);                /* GPS logger (gps.c) */
static void bt_gal(const struct cfg *c);                 /* RC29 BT logger (bt.c) */
static void six_gal(const struct cfg *c, void *gal);     /* RC31 aa6 (six.c) */
static void car_gal(const struct cfg *c);                /* RC41 (car.c) */
static void vim_gal(const struct cfg *c);                /* RC54 (vim.c) */
static void six_video(const struct cfg *c, void *gal);   /* RC35 */
static void six_ctl(const struct cfg *c, void *gal);     /* RC57 control channel wrapper per session */
static void radio_gal(const struct cfg *c, void *gal);   /* radio service (radio.c) */
static void sa_gal(const struct cfg *c, void *gal);      /* RC63 system audio sink (sysaudio.c) */
static void cm_gal(const struct cfg *c, void *gal);      /* RC33 car local media logger (carmedia.c) */
static void tr_gal(const struct cfg *c, void *gal);      /* RC36 protocol trace (trace.c) */

static void gal_forget(void);   /* RC34, defined after all modules (carmedia.c) */

/* Replaces bl GalReceiver::start at 0x11eb94 (r0 = GalReceiver*). */
__attribute__((used)) int nav_gal_start(void *gal)
{
    struct cfg *c = cfg_get();
    crash_init();                 /* RC22 */
    EV('G', (u32)gal, 0, 0, 0);
    vis_start();                  /* RC48 */
    /* RC34: a new GalReceiver can be built at the address of the old one
     * (device log 2026-12-01: third and fourth session with gal=1cf1c0 again,
     * services 9..12 missing from the service list). A fresh receiver has no
     * service above AA's own ids 1..8 in its table (MessageRouter at +0:
     * ProtocolEndpointBase* slot[id] at +0x100, see 0x7f54c), so "same address
     * but empty table" means: register everything again. */
    {
        const u32 *slot = (const u32 *)gal + 64;
        u32 id, used = 0;
        for (id = NAV_FIRST_ID; id <= NAV_LAST_ID; ++id) used |= slot[id];
        if (!used) gal_forget();
    }
    if (c->num[K_NAV]) {
        if (!nav) nav = nav_init(c);
        if (nav && nav->gal != gal) nav_register(nav, gal);
    }
    phone_gal(c, gal);
    media_gal(c, gal);            /* RC20 */
    gps_gal(c);                   /* GPS logger */
    car_gal(c);                   /* RC41 vehicle sensors, needs the gps hooks */
    vim_gal(c);                   /* RC54 video in motion, after gps/car */
    bt_gal(c);                    /* RC29 */
    six_gal(c, gal);              /* RC31 */
    six_ctl(c, gal);              /* RC57: Controller is rebuilt with every GalReceiver */
    six_video(c, gal);            /* RC35 */
    radio_gal(c, gal);            /* radio service, after all other services */
    sa_gal(c, gal);               /* RC63 system audio sink */
    cm_gal(c, gal);               /* RC33 */
    tr_gal(c, gal);               /* RC36, after all registrations */
    return OEM_GAL_START(gal);
}

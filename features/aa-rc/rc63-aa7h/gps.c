/* GPS logger (gps=1 in aa.cfg): logs every car position that AndroidAuto
 * hands to the phone, so we can see on the device whether the radio's GPS
 * (factory navigation antenna) reaches Android Auto at all.
 *
 * The OEM code already does the forwarding (AaSensorSource / SensorData,
 * EV_SH_GPS_DATA -> SensorSource::reportLocationData; nothing is sent
 * without a valid fix, "No proper GPS signal, hence not reporting to
 * phone"). We only watch: two GOT slots of AndroidAuto point to our
 * wrappers, which write one line and then call the library function with
 * the unchanged arguments.
 *
 *   GOT 0x1763e8 SensorSource::reportLocationData(u64 ts, int lat_e7,
 *                int lon_e7, bool, int acc_e3, bool, int alt_e2, bool,
 *                int speed_e3, bool, int bearing_e6)      lib 0x8a480
 *   GOT 0x17641c SensorSource::reportGpsSatelliteData(int in_use, bool,
 *                int in_view, const int *prn, const int *snr_e3,
 *                const bool *used, const int *az_e3, const int *el_e3)
 *                                                          lib 0x8a678
 * (R_ARM_JUMP_SLOT in AndroidAuto; libautoreceiver SHA-256 e14aa58d...,
 * lib v6/v7 keep the layout.) Unresolved slots point to PLT0 0x1047ec.
 * The hook is only set when the slot holds PLT0 or the library function
 * and the library prologue matches; otherwise "E" and nothing changes.
 *
 * Subscription (the "switch"): the phone decides itself whether it wants
 * the car position. It sends a SensorRequest per sensor type; the library
 * stores the requested period in SensorSource +0x28 + 8*(type-1) (int64,
 * -1/-1 = not subscribed, handleSensorRequest 0x8841c) and
 * reportLocationData only transmits while type 1 (location) is subscribed
 * (0x8a4a8). Every wrapper call (location, satellites, speed via GOT
 * 0x1761b4 / lib 0x8a0e8, which AA also calls periodically) compares these
 * 21 slots and logs each change:
 *   P type=1 period=1000      phone subscribed car location (period as sent)
 *   P type=1 period=-1        phone stopped: no car position goes out
 * and every L line carries tx=1 (sent to the phone) or tx=0 (dropped by the
 * library because the phone did not ask for it).
 *
 * Output <card>/mods/log/gps.log (or gps_log=), at most one L line per
 * second and a G line when the satellite count changes:
 *   L lat=52.5163600 lon=13.4049800 acc=5 alt=48 kmh10=503 brg=271 n=123
 *     lat/lon degrees, acc metres, alt metres, kmh10 speed in 0.1 km/h,
 *     brg degrees; a field the radio does not deliver shows as "-",
 *     n = calls so far (also the ones not logged).
 *   G use=7 view=12
 * No L lines while connected = the radio has no fix or does not forward.
 * Written from the calling OEM sensor thread (about 1 Hz), never from the
 * video path. Without gps_lead nothing is changed in what the phone
 * receives; RC38 gps_lead moves lat/lon ahead (gps_ahead below).
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define GPS_GOT_LOC   0x1763e8u
#define GPS_GOT_SAT   0x17641cu
#define GPS_GOT_SPD   0x1761b4u
#define LIB_GPS_SPD   0x8a0e8u
#define LIB_GPS_SPD_W0 0xe92d47f0u   /* push {r4-r10,lr} */
#define LIB_GPS_SPD_W1 0xe24dde2bu   /* sub sp, sp, #0x2b0 */
#define GPS_SUB_OFF   0x28u          /* SensorSource: int64 period per type 1..21 */
#define GPS_TYPES     21
#define GPS_PLT0      0x1047ecu
#define LIB_GPS_LOC   0x8a480u
#define LIB_GPS_SAT   0x8a678u
#define LIB_GPS_LOC_W1 0xe24ddfbbu   /* push {r4-r11,lr}; sub sp, sp, #0x2ec */
#define LIB_GPS_SAT_W1 0xe24ddfb5u   /* push {r4-r11,lr}; sub sp, sp, #0x2d4 */
#define LIB_GPS_W0     0xe92d4ff0u
#define LIB_GPS_CMP    0x8a45cu      /* SensorSource::reportCompassData(int bearing_e6) */
#define LIB_GPS_CMP_W0 0xe52de004u
#define LIB_GPS_CMP_W1 0xe24dd00cu

typedef int (*gps_loc_fn)(void *, unsigned long long, int, int, int, int, int, int, int, int, int, int);
typedef int (*gps_spd_fn)(void *, int, int, int, int, int);
typedef int (*gps_cmp_fn)(void *, int);
typedef int (*gps_sat_fn)(void *, int, int, int, const int *, const int *, const void *, const int *, const int *);

typedef struct {
    int fd;
    u32 sec0;
    gps_loc_fn loc;
    gps_sat_fn sat;
    gps_spd_fn spd;
    void *volatile sself;   /* RC41: SensorSource of the last OEM sensor call and when (car.c) */
    volatile u32 sself_ms;
    gps_cmp_fn cmp;         /* RC39 compass=1: course of the fix as SENSOR_COMPASS, 0 = off */
    int sub_known;
    u32 sub[GPS_TYPES][2];
    u32 n, last_sec;
    int use, view;
    int lead;               /* RC38 gps_lead in ms, 0 = off */
    /* RC38 gps_rate: last fix of the radio, written by the OEM sensor thread
     * between two seq increments (odd = being written), read by gps_tick */
    int rate;               /* reports per second wanted, < 2 = off */
    volatile u32 seq;
    void *self;
    unsigned long long ts;
    int f[10];              /* lat, lon, has_acc, acc, has_alt, alt, has_speed, speed, has_brg, brg as delivered */
    u32 fix_ms;             /* arrival, monotonic ms */
    int brate;              /* turn rate, 1e-6 deg per ms, from the last two fixes */
    int pbrg, pvalid;
    u32 pfix_ms;
    volatile int vspd;      /* latest vehicle speed (mm/s) from the speed report */
    volatile u32 spd_ms;
    u32 extra;              /* interpolated reports sent */
    /* RC44: our own thread must never call into a SensorSource that is being
     * destroyed (abort in Autolock::~Autolock, crash.log 2026-12-02 15:2x).
     * live: 1 while the session's video runs (set at session start and at each
     * decode, cleared by pipeline_uninit, which the OEM code runs before it
     * deletes the session objects). busy: gps_tick is inside the library. */
    volatile int live, busy;
    u32 tid;
    char line[240];
} gps_state;

static const char gps_default_log[] = "gps.log";
static const char gps_head[] =
    "# aa-gps v3 (RC38): s.ms L lat lon (deg, as sent) acc alt (m) kmh10 (0.1 km/h) brg (deg) n=calls tx=1 sent/0 not requested by phone ts=hi:lo (hex, timestamp of the radio) d=mm moved ahead by gps_lead x=extra reports sent between the fixes (gps_rate) | G sats in use/in view | P type period (phone sensor subscription, 1 = location, -1 = off)\n";
static const char f_gbegin[] = "B lib=%x loc=%x sat=%x lead=%d rate=%d thread=%d compass=%d\n";
static const char f_gerr[] = "E hook not set: lib=%x slot=%x word=%x\n";
static const char f_gloc[] = "%u.%03u L lat=%s lon=%s acc=%s alt=%s kmh10=%s brg=%s n=%u tx=%d ts=%x:%x d=%d x=%u\n";
static const char f_gsub[] = "%u.%03u P type=%d period=%d\n";
static const char f_gsat[] = "%u.%03u G use=%d view=%d\n";
static const char f_gnum[] = "%d";
static const char f_gdeg[] = "%s%u.%07u";
static const char gps_minus[] = "-";
static const char gps_none[] = "";

static gps_state *gps_get(void) { return (gps_state *)cfg_state.gps; }

static void gps_time(gps_state *g, u32 *s, u32 *ms)
{
    qnx_timespec ts;
    *s = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *s = ts.sec - g->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

/* value * 10^-7 as degrees without a division helper */
static void gps_deg(char *b, u32 cap, int v)
{
    u32 a = v < 0 ? (u32)-v : (u32)v, d = 0;
    while (a >= 10000000u && d < 400) { a -= 10000000u; ++d; __asm__("" : "+r"(a)); }   /* no udiv idiom */
    oem_snprintf(b, cap, f_gdeg, v < 0 ? gps_minus : gps_none, d, a);
}

/* has ? round(v * mul / 2^32) : "-" (sign kept) */
static void gps_num(char *b, u32 cap, int has, int v, u32 mul)
{
    u32 a;
    int r;
    if (!(has & 0xff)) { b[0] = '-'; b[1] = 0; return; }
    a = v < 0 ? (u32)-v : (u32)v;
    a = (u32)(((unsigned long long)a * mul + 0x80000000u) >> 32);
    r = v < 0 ? -(int)a : (int)a;
    oem_snprintf(b, cap, f_gnum, r);
}

static u32 gps_now_ms(void)
{
    qnx_timespec ts;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return 0;
    return ts.sec * 1000u + (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
}

static void gps_put(gps_state *g, int len)
{
    if (len > 0 && g->fd >= 0) oem_write(g->fd, g->line, len < (int)sizeof g->line ? (u32)len : sizeof g->line - 1);
}

/* Log every change of the phone's sensor subscriptions (see header). */
static void gps_subs(gps_state *g, void *self)
{
    const u32 *w = (const u32 *)((const char *)self + GPS_SUB_OFF);
    int t;
    if (!self) return;
    for (t = 0; t < GPS_TYPES; ++t) {
        u32 lo = w[2 * t], hi = w[2 * t + 1];
        if (g->sub_known && lo == g->sub[t][0] && hi == g->sub[t][1]) continue;
        g->sub[t][0] = lo;
        g->sub[t][1] = hi;
        if (g->sub_known || t == 0 || lo != 0xffffffffu || hi != 0xffffffffu) {   /* first look: location + active ones */
            u32 s, ms;
            gps_time(g, &s, &ms);
            gps_put(g, oem_snprintf(g->line, sizeof g->line, f_gsub, s, ms, t + 1,
                                    hi == 0xffffffffu || hi == 0 ? (int)lo : 0x7fffffff));
        }
    }
    g->sub_known = 1;
}

static int gps_sub_on(gps_state *g, int type)
{
    return g->sub[type - 1][0] != 0xffffffffu || g->sub[type - 1][1] != 0xffffffffu;
}

static void car_flush(void *self);
static int vim_speed(int speed);              /* RC54 (vim.c) */
static void vim_loc(int *speed, int *brg);   /* RC54 (vim.c) */

__attribute__((used)) int gps_spd(void *self, int speed, int a, int b, int c, int d)
{
    gps_state *g = gps_get();
    int r;
    if (!g) return 0;
    gps_subs(g, self);
    g->vspd = speed;
    g->spd_ms = gps_now_ms();
    g->sself = self;
    g->sself_ms = g->spd_ms;
    r = g->spd(self, vim_speed(speed), a, b, c, d);   /* RC54: g->vspd keeps the real speed */
    car_flush(self);        /* RC44: vehicle values go out here, in the OEM sensor thread, on its live object */
    return r;
}

/* RC44, from pipeline.c (other threads): session video stops / runs. After
 * gps_quiesce returned, gps_tick makes no library call until gps_live. */
static void gps_quiesce(void)
{
    gps_state *g = gps_get();
    int i;
    if (!g) return;
    __atomic_store_n(&g->live, 0, __ATOMIC_SEQ_CST);
    for (i = 0; i < 200 && __atomic_load_n(&g->busy, __ATOMIC_SEQ_CST); ++i) oem_delay(1);
    g->self = 0;
    g->sself = 0;
}

static void gps_live(void)
{
    gps_state *g = gps_get();
    if (g && !g->live) __atomic_store_n(&g->live, 1, __ATOMIC_SEQ_CST);
}

/* RC38 gps_lead: the radio hands over one fix per second and the fix is
 * already old when it arrives, so the car symbol on the phone's map trails
 * behind. With gps_lead=<ms> the position is moved ahead along the bearing by
 * speed * ms before it goes to the phone. Only with speed and bearing present
 * and above 1.5 m/s; everything else passes unchanged. No division helper in
 * this blob, hence the tables and multiply-shifts. */
static const unsigned short gps_sin_q15[91] = { 0, 572, 1144, 1715, 2286, 2856, 3425, 3993, 4560, 5126, 5690, 6252, 6813, 7371, 7927, 8481, 9032, 9580, 10126, 10668, 11207, 11743, 12275, 12803, 13328, 13848, 14365, 14876, 15384, 15886, 16384, 16877, 17364, 17847, 18324, 18795, 19261, 19720, 20174, 20622, 21063, 21498, 21926, 22348, 22763, 23170, 23571, 23965, 24351, 24730, 25102, 25466, 25822, 26170, 26510, 26842, 27166, 27482, 27789, 28088, 28378, 28660, 28932, 29197, 29452, 29698, 29935, 30163, 30382, 30592, 30792, 30983, 31164, 31336, 31499, 31651, 31795, 31928, 32052, 32166, 32270, 32365, 32449, 32524, 32588, 32643, 32688, 32723, 32748, 32763, 32768 };

static int gps_sinq(u32 deg)
{
    while (deg >= 360) { deg -= 360; __asm__("" : "+r"(deg)); }
    if (deg <= 90) return gps_sin_q15[deg];
    if (deg <= 180) return gps_sin_q15[180 - deg];
    if (deg <= 270) return -(int)gps_sin_q15[deg - 180];
    return -(int)gps_sin_q15[360 - deg];
}

static int gps_ms(int v, u32 mul)   /* v * mul / 2^32, sign kept */
{
    u32 a = v < 0 ? (u32)-v : (u32)v;
    a = (u32)(((unsigned long long)a * mul) >> 32);
    return v < 0 ? -(int)a : (int)a;
}

static u32 gps_udiv(u32 a, u32 b)
{
    u32 q = 0;
    int i;
    for (i = 31; i >= 0; --i)
        if ((a >> i) >= b) { a -= b << i; q |= 1u << i; __asm__("" : "+r"(a)); }
    return q;
}

/* returns the distance moved in mm (0 = unchanged) */
static int gps_ahead(int lead, int *lat, int *lon, int has_speed, int speed, int has_brg, int brg)
{
    u32 deg, d, la, cl, q;
    int dn, de, dlon;
    if (lead <= 0 || !(has_speed & 0xff) || !(has_brg & 0xff)) return 0;
    if (speed < 1500 || speed > 80000 || brg < 0 || brg > 360000000) return 0;
    deg = (u32)(((unsigned long long)(u32)brg * 4295u) >> 32);            /* 1e-6 deg -> deg */
    d = (u32)(((unsigned long long)((u32)speed * (u32)lead) * 4294968u) >> 32);   /* mm */
    dn = (int)(((long long)(int)d * gps_sinq(deg + 90)) >> 15);
    de = (int)(((long long)(int)d * gps_sinq(deg)) >> 15);
    la = *lat < 0 ? (u32)-*lat : (u32)*lat;
    cl = (u32)gps_sinq((u32)(((unsigned long long)la * 429u) >> 32) + 90);   /* cos(lat), Q15 */
    if (la > 850000000u || cl < 2000) return 0;
    *lat += gps_ms(dn, 385821711u);                                       /* mm -> 1e-7 deg */
    dlon = gps_ms(de, 385821711u);
    q = gps_udiv((dlon < 0 ? (u32)-dlon : (u32)dlon) << 15, cl);
    *lon += dlon < 0 ? -(int)q : (int)q;
    return (int)d;
}

/* RC38 gps_rate: the radio delivers one fix per second (n= in gps.log shows
 * the real rate). With gps_rate=2..10 a thread of ours sends reports in
 * between: the last fix moved on by (age + gps_lead) with the current vehicle
 * speed (speed report, else the speed of the fix) along the bearing, which is
 * turned on with the rate seen between the last two fixes. Only while the
 * fixes keep coming (age <= 1200 ms), the phone is subscribed and the car
 * moves faster than 1.5 m/s. LocationData.timestamp is deprecated in the
 * protocol, the phone stamps on arrival, so ts stays that of the fix.
 * Returns 1 when a report went out. */
static void gps_fix_keep(gps_state *g, void *self, unsigned long long ts, const int *f)
{
    u32 now = gps_now_ms(), dt;
    int i, d, r = 0;
    if (g->pvalid && (f[8] & 0xff) && (f[6] & 0xff) && f[7] > 3000) {
        dt = now - g->pfix_ms;
        d = f[9] - g->pbrg;
        if (d > 180000000) d -= 360000000;
        if (d < -180000000) d += 360000000;
        if (dt >= 200 && dt <= 1500) {
            r = (int)gps_udiv(d < 0 ? (u32)-d : (u32)d, dt);
            if (r > 45000) r = 45000;                     /* 45 deg/s */
            if (d < 0) r = -r;
        }
    }
    ++g->seq;
    g->self = self;
    g->ts = ts;
    for (i = 0; i < 10; ++i) g->f[i] = f[i];
    g->fix_ms = now;
    g->brate = r;
    ++g->seq;
    g->pvalid = (f[8] & 0xff) != 0;
    g->pbrg = f[9];
    g->pfix_ms = now;
}

static int gps_tick_do(gps_state *g, u32 period);
static void car_dr(gps_state *g);   /* RC63 (car.c) */

__attribute__((used)) int gps_tick(gps_state *g, u32 period)
{
    int r = 0;
    __atomic_store_n(&g->busy, 1, __ATOMIC_SEQ_CST);
    if (__atomic_load_n(&g->live, __ATOMIC_SEQ_CST)) { r = gps_tick_do(g, period); car_dr(g); }   /* RC63: dead reckoning in the same gate */
    __atomic_store_n(&g->busy, 0, __ATOMIC_SEQ_CST);
    return r;
}

static int gps_tick_do(gps_state *g, u32 period)
{
    int f[10], i, v, brate, brg, mid, t;
    unsigned long long ts;
    void *self;
    u32 s0, now, age, fix_ms;
    s0 = g->seq;
    if (s0 & 1) return 0;
    self = g->self; ts = g->ts; fix_ms = g->fix_ms; brate = g->brate;
    for (i = 0; i < 10; ++i) f[i] = g->f[i];
    if (g->seq != s0 || !self || !g->loc) return 0;
    now = gps_now_ms();
    age = now - fix_ms;
    if (age < period / 2 || age > 1200) return 0;
    if (!(f[6] & 0xff) || !(f[8] & 0xff) || f[9] < 0 || f[9] > 360000000) return 0;
    if (!g->sub_known || !gps_sub_on(g, 1)) return 0;   /* table kept by the OEM thread (gps_subs) */
    v = f[7];
    if (now - g->spd_ms < 600 && g->vspd > 0 && g->vspd < 80000) v = g->vspd;
    if (v < 1500) return 0;
    t = (int)age + g->lead;
    if (t > 2000) t = 2000;
    mid = f[9] + brate * (int)(age / 2);
    brg = f[9] + brate * (int)age;
    if (mid < 0) mid += 360000000;
    if (mid >= 360000000) mid -= 360000000;
    if (brg < 0) brg += 360000000;
    if (brg >= 360000000) brg -= 360000000;
    if (!gps_ahead(t, &f[0], &f[1], 1, v, 1, mid)) return 0;
    ++g->extra;
    if (g->cmp) g->cmp(self, brg);
    vim_loc(&v, &brg);            /* RC54 vim=3 */
    g->loc(self, ts, f[0], f[1], f[2], f[3], f[4], f[5], 1, v, 1, brg);
    return 1;
}

THREAD_ENTRY static void *gps_main(void *arg)
{
    gps_state *g = (gps_state *)arg;
    u32 period = g->rate >= 10 ? 100 : g->rate >= 5 ? 200 : g->rate >= 4 ? 250 : g->rate >= 3 ? 333 : 500;
    for (;;) {
        oem_delay(period);
        gps_tick(g, period);
    }
    return 0;
}

__attribute__((used)) int gps_loc(void *self, unsigned long long ts, int lat, int lon, int has_acc, int acc,
                                   int has_alt, int alt, int has_speed, int speed, int has_brg, int brg)
{
    gps_state *g = gps_get();
    u32 s, ms;
    int moved;
    if (!g) return 0;
    gps_subs(g, self);
    if (g->rate >= 2) {
        int f[10];
        f[0] = lat; f[1] = lon; f[2] = has_acc; f[3] = acc; f[4] = has_alt; f[5] = alt;
        f[6] = has_speed; f[7] = speed; f[8] = has_brg; f[9] = brg;
        gps_fix_keep(g, self, ts, f);
    }
    moved = gps_ahead(g->lead, &lat, &lon, has_speed, speed, has_brg, brg);
    ++g->n;
    gps_time(g, &s, &ms);
    if (g->n == 1 || s != g->last_sec) {
        char la[16], lo[16], ac[12], al[12], sp[12], br[12];
        g->last_sec = s;
        gps_deg(la, sizeof la, lat);
        gps_deg(lo, sizeof lo, lon);
        gps_num(ac, sizeof ac, has_acc, acc, 4294968u);     /* mm -> m */
        gps_num(al, sizeof al, has_alt, alt, 42949673u);    /* cm -> m */
        gps_num(sp, sizeof sp, has_speed, speed, 154618823u); /* mm/s -> 0.1 km/h */
        gps_num(br, sizeof br, has_brg, brg, 4295u);        /* 1e-6 deg -> deg */
        gps_put(g, oem_snprintf(g->line, sizeof g->line, f_gloc, s, ms, la, lo, ac, al, sp, br, g->n, gps_sub_on(g, 1), (u32)(ts >> 32), (u32)ts, moved, g->extra));
    }
    /* RC39: the library only transmits while the phone subscribed sensor 2 */
    if (g->cmp && (has_brg & 0xff) && (has_speed & 0xff) && speed >= 1500) g->cmp(self, brg);
    vim_loc(&speed, &brg);        /* RC54 vim=3: after log and compass */
    return g->loc(self, ts, lat, lon, has_acc, acc, has_alt, alt, has_speed, speed, has_brg, brg);
}

__attribute__((used)) int gps_sat(void *self, int in_use, int has_view, int in_view, const int *prn,
                                   const int *snr, const void *used, const int *az, const int *el)
{
    gps_state *g = gps_get();
    if (!g) return 0;
    gps_subs(g, self);
    if (in_use != g->use || in_view != g->view) {
        u32 s, ms;
        g->use = in_use;
        g->view = in_view;
        gps_time(g, &s, &ms);
        gps_put(g, oem_snprintf(g->line, sizeof g->line, f_gsat, s, ms, in_use, (has_view & 0xff) ? in_view : -1));
    }
    return g->sat(self, in_use, has_view, in_view, prn, snr, used, az, el);
}

/* 1 = slot may be redirected: unresolved (PLT0) or already the lib function */
static int gps_slot_ok(u32 slot, u32 fn, u32 w0, u32 w1)
{
    u32 cur = *(volatile u32 *)slot;
    if (cur != GPS_PLT0 && cur != fn) return 0;
    return *(volatile u32 *)fn == w0 && *(volatile u32 *)(fn + 4) == w1;
}

static void gps_gal(const struct cfg *c0)
{
    struct cfg *c = (struct cfg *)c0;
    gps_state *g;
    qnx_timespec ts;
    u32 lib, i;
    int n;
    if (!c->num[K_GPS] || c->gps) return;     /* once per AA process */
    lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    g = (gps_state *)OEM_NEW(sizeof(gps_state));
    if (!g) return;
    for (i = 0; i < sizeof(gps_state); ++i) ((char *)g)[i] = 0;
    g->use = g->view = -2;
    g->lead = c->num[K_GLEAD];
    g->rate = c->num[K_GRATE];
    g->live = 1;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) g->sec0 = ts.sec;
    g->fd = log_open(c->str[S_GPS_LOG], gps_default_log);
    c->gps = g;
    if (g->fd < 0) return;                     /* no log, no hook */
    oem_write(g->fd, gps_head, sizeof gps_head - 1);
    if (!(*(volatile u32 *)GOT_BT_VTABLE) ||
        !gps_slot_ok(GPS_GOT_LOC, lib + LIB_GPS_LOC, LIB_GPS_W0, LIB_GPS_LOC_W1) ||
        !gps_slot_ok(GPS_GOT_SAT, lib + LIB_GPS_SAT, LIB_GPS_W0, LIB_GPS_SAT_W1) ||
        !gps_slot_ok(GPS_GOT_SPD, lib + LIB_GPS_SPD, LIB_GPS_SPD_W0, LIB_GPS_SPD_W1)) {
        n = oem_snprintf(g->line, sizeof g->line, f_gerr, lib, *(volatile u32 *)GPS_GOT_LOC,
                         *(volatile u32 *)(lib + LIB_GPS_LOC));
        gps_put(g, n);
        return;
    }
    g->loc = (gps_loc_fn)(lib + LIB_GPS_LOC);
    g->sat = (gps_sat_fn)(lib + LIB_GPS_SAT);
    g->spd = (gps_spd_fn)(lib + LIB_GPS_SPD);
    if (c->num[K_COMPASS] && *(volatile u32 *)(lib + LIB_GPS_CMP) == LIB_GPS_CMP_W0 &&
        *(volatile u32 *)(lib + LIB_GPS_CMP + 4) == LIB_GPS_CMP_W1)
        g->cmp = (gps_cmp_fn)(lib + LIB_GPS_CMP);
    *(volatile u32 *)GPS_GOT_LOC = (u32)gps_loc;
    *(volatile u32 *)GPS_GOT_SAT = (u32)gps_sat;
    *(volatile u32 *)GPS_GOT_SPD = (u32)gps_spd;
    n = -1;
    if (g->rate >= 2) n = oem_pthread_create(&g->tid, 0, gps_main, g);
    gps_put(g, oem_snprintf(g->line, sizeof g->line, f_gbegin, lib, (u32)gps_loc, (u32)gps_sat, g->lead, g->rate, n == 0, g->cmp != 0));
}
#endif

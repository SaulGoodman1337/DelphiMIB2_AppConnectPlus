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
 * video path. Nothing is changed in what the phone receives.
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

typedef int (*gps_loc_fn)(void *, unsigned long long, int, int, int, int, int, int, int, int, int, int);
typedef int (*gps_spd_fn)(void *, int, int, int, int, int);
typedef int (*gps_sat_fn)(void *, int, int, int, const int *, const int *, const void *, const int *, const int *);

typedef struct {
    int fd;
    u32 sec0;
    gps_loc_fn loc;
    gps_sat_fn sat;
    gps_spd_fn spd;
    int sub_known;
    u32 sub[GPS_TYPES][2];
    u32 n, last_sec;
    int use, view;
    char line[192];
} gps_state;

static const char gps_default_log[] = "gps.log";
static const char gps_head[] =
    "# aa-gps v2: s.ms L lat lon (deg) acc alt (m) kmh10 (0.1 km/h) brg (deg) n=calls tx=1 sent/0 not requested by phone | G sats in use/in view | P type period (phone sensor subscription, 1 = location, -1 = off)\n";
static const char f_gbegin[] = "B lib=%x loc=%x sat=%x\n";
static const char f_gerr[] = "E hook not set: lib=%x slot=%x word=%x\n";
static const char f_gloc[] = "%u.%03u L lat=%s lon=%s acc=%s alt=%s kmh10=%s brg=%s n=%u tx=%d\n";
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

__attribute__((used)) int gps_spd(void *self, int speed, int a, int b, int c, int d)
{
    gps_state *g = gps_get();
    if (!g) return 0;
    gps_subs(g, self);
    return g->spd(self, speed, a, b, c, d);
}

__attribute__((used)) int gps_loc(void *self, unsigned long long ts, int lat, int lon, int has_acc, int acc,
                                   int has_alt, int alt, int has_speed, int speed, int has_brg, int brg)
{
    gps_state *g = gps_get();
    u32 s, ms;
    if (!g) return 0;
    gps_subs(g, self);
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
        gps_put(g, oem_snprintf(g->line, sizeof g->line, f_gloc, s, ms, la, lo, ac, al, sp, br, g->n, gps_sub_on(g, 1)));
    }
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
    *(volatile u32 *)GPS_GOT_LOC = (u32)gps_loc;
    *(volatile u32 *)GPS_GOT_SAT = (u32)gps_sat;
    *(volatile u32 *)GPS_GOT_SPD = (u32)gps_spd;
    gps_put(g, oem_snprintf(g->line, sizeof g->line, f_gbegin, lib, (u32)gps_loc, (u32)gps_sat));
}
#endif

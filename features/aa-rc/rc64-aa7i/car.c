/* RC41 car=1: vehicle sensors for the phone.
 *
 * libautoreceiver already has SensorSource::report*Data for every sensor of
 * the protocol; VW's AndroidAuto only feeds seven of them. The values come
 * from the HMI extension (aacar, switch feed=1, branch n7xiz0 cfc83b0), which
 * writes /ramdisk/sdmods/aa_car once per second, one "name=number" per line:
 *   pbrake=0|1      parking brake applied   -> PARKING_BRAKE (7)
 *   range_km=<n>    remaining range         -> FUEL (6), range in metres
 *   temp_c10=<n>    outside temp, 0.1 deg C -> ENVIRONMENT (11), temperature_e3
 *   light=0|1|2     off, low beam, high beam-> LIGHT (17), HeadLightState 1..3
 * (rpm, odo_km, steer_deg10, wheel_* are only written in special states of
 * the car interface and are not used yet; fuel_pct and door do not exist.)
 * six_sens (six.c) adds the four sensor types to the service list; the
 * library transmits a report only while the phone subscribed that type.
 *
 * A thread of ours reads the file once per second and marks a value as due
 * when it changed and every fifth second. RC44: the thread itself no longer
 * calls the library. RC41..RC43 called report* from this thread with the
 * SensorSource pointer of the last OEM speed report (up to 2 s old); at the
 * end of a session that object was already destroyed and the library aborted
 * in Autolock::~Autolock (crash.log 2026-12-02, sig 6, stack
 * reportEnvironmentData / reportParkingBrakeData). Now the due values are sent
 * by car_flush, called from the gps.c wrapper of the OEM speed report: same
 * thread and same object as the OEM call that just returned, so the object is
 * alive by construction. Hence car=1 needs gps=1.
 * Log <card>/mods/log/carsens.log:
 *   B fns=<bitmask> thread=<0|1>
 *   s.ms C pbrake=1 range_km=420 temp_c10=35 light=1    (on every change)
 *   s.ms E no file / E no sensor source                  (once per state)
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define LIB_CAR_PB    0x89ae0u   /* reportParkingBrakeData(bool) */
#define LIB_CAR_PB_W0 0xe92d40f0u
#define LIB_CAR_PB_W1 0xe24ddfadu
#define LIB_CAR_ENV   0x88238u   /* reportEnvironmentData(bool, int temp_e3, bool, int pressure_e3, bool, int rain) */
#define LIB_CAR_ENV_W0 0xe92d4ff0u
#define LIB_CAR_ENV_W1 0xe24ddfafu
#define LIB_CAR_FUEL  0x89c48u   /* reportFuelData(bool, int level, bool, int range, bool, bool low) */
#define LIB_CAR_FUEL_W0 0xe92d4ff0u
#define LIB_CAR_FUEL_W1 0xe24ddfb3u
#define LIB_CAR_LIGHT 0x8ae4cu   /* reportLightData(bool, int head, bool, int turn, bool, bool hazard) */
#define LIB_CAR_LIGHT_W0 0xe92d4ff0u
#define LIB_CAR_LIGHT_W1 0xe24ddfadu
#define LIB_CAR_DR    0x87c74u   /* RC63 reportDeadReckoningData(bool has_steer, int steer_e1, const int *wheel_e3, int n) */
#define LIB_CAR_DR_W0 0xe92d47f0u   /* push {r4-r10,lr} */
#define LIB_CAR_DR_W1 0xe24ddfaeu   /* sub sp, sp, #0x2b8 */
#define CAR_NONE 0x7fffffff
#define CAR_VALS 4

typedef struct {
    int fd;
    u32 sec0, lib, tid, ticks;
    int (*pb)(void *, int);
    int (*env)(void *, int, int, int, int, int, int);
    int (*fuel)(void *, int, int, int, int, int, int);
    int (*light)(void *, int, int, int, int, int, int);
    int val[CAR_VALS], sent[CAR_VALS];
    volatile int out[CAR_VALS];    /* RC44: values for car_flush, valid for the bits in due */
    volatile u32 due;
    u32 flushed;                   /* reports sent by car_flush */
    int err;
    /* RC63 dr=: dead reckoning, only touched by the gated GPS rate thread (gps_tick) */
    int (*dr)(void *, int, int, const int *, int);
    int dr_mode;                   /* 1 = steering sign as VW, 2 = mirrored */
    u32 dr_n, dr_skip, dr_ms;      /* reports, skipped (no speed / not subscribed), last D line */
    u32 dr_nospd;                  /* SD-77: of the skipped: speed report missing/older than 2 s */
    int dr_steer, dr_ok;           /* last steering value from /ramdisk/sdmods/rvc (0.1 deg), file seen */
    char dline[112];
    char dfile[64];
    char line[160];
    char file[512];
} car_state;

static const char car_file[] = "/ramdisk/sdmods/aa_car";
static const char car_default_log[] = "carsens.log";
static const char car_head[] =
    "# aa-car v1 (RC41): vehicle values from /ramdisk/sdmods/aa_car sent to the phone | B start | s.ms C values on change (- = not in the file) | E error\n";
static const char f_carbegin[] = "B fns=%x thread=%d\n";
static const char f_carval[] = "%u.%03u C pbrake=%s range_km=%s temp_c10=%s light=%s\n";
static const char f_carerr[] = "%u.%03u E %s\n";
static const char car_e_file[] = "no file /ramdisk/sdmods/aa_car (HMI extension feed=1?)";
static const char car_e_self[] = "no sensor source (gps=1 needed, phone connected?)";
static const char car_rvc[] = "/ramdisk/sdmods/rvc";
static const char f_cardr[] = "%u.%03u D n=%u skip=%u nospd=%u sub=%d steer_e1=%s wheel_e3=%d mode=%d\n";
static const char car_k[] = "pbrake\0range_km\0temp_c10\0light\0";
static const char f_carnum[] = "%d";

static void car_put(car_state *s, int len)
{
    if (len > 0 && s->fd >= 0) oem_write(s->fd, s->line, len < (int)sizeof s->line ? (u32)len : sizeof s->line - 1);
}

static void car_time(car_state *s, u32 *sec, u32 *ms)   /* no division helper in this blob */
{
    qnx_timespec ts;
    *sec = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *sec = ts.sec - s->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

static void car_err(car_state *s, int code, const char *what)
{
    u32 sec, ms;
    if (s->err == code) return;
    s->err = code;
    car_time(s, &sec, &ms);
    if (code) car_put(s, oem_snprintf(s->line, sizeof s->line, f_carerr, sec, ms, what));
}

/* file text -> s->val[] (CAR_NONE = not present) */
static void car_parse(car_state *s, int n)
{
    const char *p = s->file, *e = s->file + n;
    int i;
    for (i = 0; i < CAR_VALS; ++i) s->val[i] = CAR_NONE;
    while (p < e) {
        const char *k = car_k;
        for (i = 0; i < CAR_VALS; ++i) {
            const char *a = p, *b = k;
            while (*b && a < e && *a == *b) { ++a; ++b; }
            if (!*b && a < e && *a == '=') {
                int neg = 0, v = 0, dig = 0;
                ++a;
                if (a < e && *a == '-') { neg = 1; ++a; }
                while (a < e && *a >= '0' && *a <= '9' && dig < 9) { v = v * 10 + (*a - '0'); ++a; ++dig; }
                if (dig) s->val[i] = neg ? -v : v;
                break;
            }
            while (*k) ++k;
            ++k;
        }
        while (p < e && *p != '\n') ++p;
        ++p;
    }
}

static void car_str(char *b, u32 cap, int v)
{
    if (v == CAR_NONE) { b[0] = '-'; b[1] = 0; return; }
    oem_snprintf(b, cap, f_carnum, v);
}

/* RC44: OEM sensor thread, right after the OEM speed report on the same object. */
static int vim_pbrake(int on);   /* RC54 (vim.c) */
static void car_flush(void *self)
{
    car_state *s = (car_state *)cfg_get()->car;
    u32 due;
    int v;
    if (!s || !s->due) return;
    due = __atomic_exchange_n(&s->due, 0, __ATOMIC_SEQ_CST);
    if ((due & 1) && s->pb) { s->pb(self, vim_pbrake(s->out[0] != 0)); ++s->flushed; }
    if ((due & 2) && s->fuel) { v = s->out[1]; s->fuel(self, 0, 0, 1, v * 1000, 1, v < 60); ++s->flushed; }   /* range in metres, low fuel below 60 km */
    if ((due & 4) && s->env) { s->env(self, 1, s->out[2] * 100, 0, 0, 0, 0); ++s->flushed; }
    if ((due & 8) && s->light) { s->light(self, 1, s->out[3] + 1, 0, 0, 0, 0); ++s->flushed; }
}

/* RC63 dr=1|2: SensorSource::reportDeadReckoningData (sensor type 14, DeadReckoningData
 * {1 steering_angle_e1, 2 wheel_speed_e3[]}). Called by gps_tick inside its live/busy gate
 * (gps_quiesce waits for it), i.e. from the GPS rate thread at gps_rate per second, never
 * after the session's SensorSource was torn down. Sources:
 *   steering: /ramdisk/sdmods/rvc steer_deg10= (aacar rvc=1, VW DynamicVehicleInfoHighFrequent
 *             wheelAngle * 10 = steering wheel angle in 0.1 deg = steering_angle_e1 directly);
 *             dr=2 flips the sign (AA expects counter-clockwise positive, VW sign unverified)
 *   wheels:   the radio has no wheel speeds (DSI espWheelVelocity ViewOption state 0), so all
 *             four wheels get the vehicle speed of the OEM speed report (g->vspd, mm/s =
 *             m/s * 1e3 = wheel_speed_e3), only while that report is younger than 2 s.
 * The library sends only while the phone subscribed type 14 (SensorSource +0x90/+0x94);
 * gps.log shows that as "P type=14 period=..". carsens.log: D line every 5 s. */
static void car_dr(gps_state *g)
{
    car_state *s = (car_state *)cfg_get()->car;
    void *self = g->sself;
    u32 now = gps_now_ms(), sec, ms;
    int w[4], v, n, fd, i, has, steer, sub;
    char st[12];
    if (!s || !s->dr || !self || now - g->sself_ms > 2000u) return;
    sub = g->sub_known ? gps_sub_on(g, 14) : -1;
    v = g->vspd;
    /* SD-77: steering is read on every tick, also when nothing is sent, so the D line shows real values */
    fd = OEM_OPEN(car_rvc, 0);
    if (fd >= 0) {
        n = OEM_READ(fd, s->dfile, sizeof s->dfile - 1);
        OEM_CLOSE(fd);
        if (n > 12) {
            const char *p = s->dfile, *e = s->dfile + n, *k = "steer_deg10=";
            while (*k && p < e && *p == *k) { ++p; ++k; }
            if (!*k) {
                int neg = 0, x = 0, dig = 0;
                if (p < e && *p == '-') { neg = 1; ++p; }
                while (p < e && *p >= '0' && *p <= '9' && dig < 6) { x = x * 10 + (*p - '0'); ++p; ++dig; }
                if (dig && x <= 9000) { s->dr_steer = neg ? -x : x; s->dr_ok = 1; }
            }
        }
    }
    if (now - g->spd_ms > 2000u || v < 0 || v > 90000) { ++s->dr_skip; ++s->dr_nospd; goto log; }
    if (sub == 0) { ++s->dr_skip; goto log; }   /* phone did not subscribe type 14: the library would drop it */
    has = s->dr_ok;
    steer = s->dr_mode == 2 ? -s->dr_steer : s->dr_steer;
    for (i = 0; i < 4; ++i) w[i] = v;
    s->dr(self, has, has ? steer : 0, w, 4);
    ++s->dr_n;
log:
    if (now - s->dr_ms < 5000u) return;
    s->dr_ms = now;
    if (s->dr_ok) oem_snprintf(st, sizeof st, f_carnum, s->dr_mode == 2 ? -s->dr_steer : s->dr_steer);
    else { st[0] = '-'; st[1] = 0; }
    car_time(s, &sec, &ms);
    n = oem_snprintf(s->dline, sizeof s->dline, f_cardr, sec, ms, s->dr_n, s->dr_skip, s->dr_nospd, sub, st, v, s->dr_mode);
    if (n > 0 && s->fd >= 0) oem_write(s->fd, s->dline, n < (int)sizeof s->dline ? (u32)n : sizeof s->dline - 1);
}

/* Returns the number of values marked as due (sent by the next car_flush). */
__attribute__((used)) int car_tick(car_state *s)
{
    gps_state *g = gps_get();
    void *self;
    u32 now = gps_now_ms();
    int fd, n, i, changed = 0, all, sent = 0;
    if (++s->ticks >= 5) s->ticks = 0;
    fd = OEM_OPEN(car_file, 0);
    if (fd < 0) { car_err(s, 1, car_e_file); return 0; }
    n = OEM_READ(fd, s->file, sizeof s->file - 1);
    OEM_CLOSE(fd);
    if (n <= 0) { car_err(s, 1, car_e_file); return 0; }
    car_parse(s, n);
    for (i = 0; i < CAR_VALS; ++i) if (s->val[i] != s->sent[i]) changed = 1;
    self = g ? g->sself : 0;
    if (!self || now - g->sself_ms > 2000u) {
        car_err(s, 2, car_e_self);
        s->due = 0;
        for (i = 0; i < CAR_VALS; ++i) s->sent[i] = CAR_NONE;   /* report everything again in the next session */
        return 0;
    }
    car_err(s, 0, 0);
    all = s->ticks == 0;
    if (changed) {
        char a[12], b[12], c[12], d[12];
        car_str(a, sizeof a, s->val[0]);
        car_str(b, sizeof b, s->val[1]);
        car_str(c, sizeof c, s->val[2]);
        car_str(d, sizeof d, s->val[3]);
        u32 sec, ms;
        car_time(s, &sec, &ms);
        car_put(s, oem_snprintf(s->line, sizeof s->line, f_carval, sec, ms, a, b, c, d));
    }
    {
        static const int lo[CAR_VALS] = {-0x7fffffff, 0, -599, 0}, hi[CAR_VALS] = {0x7ffffffe, 1999, 799, 2};
        u32 due = 0;
        for (i = 0; i < CAR_VALS; ++i)
            if (s->val[i] != CAR_NONE && s->val[i] >= lo[i] && s->val[i] <= hi[i] && (all || s->val[i] != s->sent[i])) {
                s->out[i] = s->val[i];
                due |= 1u << i;
                ++sent;
            }
        if (due) __atomic_or_fetch(&s->due, due, __ATOMIC_SEQ_CST);
    }
    for (i = 0; i < CAR_VALS; ++i) s->sent[i] = s->val[i];
    return sent;
}

THREAD_ENTRY static void *car_main(void *arg)
{
    car_state *s = (car_state *)arg;
    for (;;) {
        oem_delay(1000);
        car_tick(s);
    }
    return 0;
}

static int car_fn_ok(u32 fn, u32 w0, u32 w1)
{
    return *(volatile u32 *)fn == w0 && *(volatile u32 *)(fn + 4) == w1;
}

static void car_gal(const struct cfg *c0)
{
    struct cfg *c = (struct cfg *)c0;
    car_state *s;
    qnx_timespec ts;
    u32 lib, i, fns = 0;
    int rc;
    if (!c->num[K_CAR] || c->car) return;      /* once per AA process */
    if (!*(volatile u32 *)GOT_BT_VTABLE) return;
    lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    s = (car_state *)OEM_NEW(sizeof(car_state));
    if (!s) return;
    for (i = 0; i < sizeof(car_state); ++i) ((char *)s)[i] = 0;
    for (i = 0; i < CAR_VALS; ++i) s->sent[i] = s->val[i] = CAR_NONE;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) s->sec0 = ts.sec;
    s->lib = lib;
    s->fd = log_open(0, car_default_log);
    c->car = s;
    if (s->fd < 0) return;                     /* no log, no thread */
    oem_write(s->fd, car_head, sizeof car_head - 1);
    if (car_fn_ok(lib + LIB_CAR_PB, LIB_CAR_PB_W0, LIB_CAR_PB_W1)) { s->pb = (int (*)(void *, int))(lib + LIB_CAR_PB); fns |= 1; }
    if (car_fn_ok(lib + LIB_CAR_FUEL, LIB_CAR_FUEL_W0, LIB_CAR_FUEL_W1)) { s->fuel = (int (*)(void *, int, int, int, int, int, int))(lib + LIB_CAR_FUEL); fns |= 2; }
    if (car_fn_ok(lib + LIB_CAR_ENV, LIB_CAR_ENV_W0, LIB_CAR_ENV_W1)) { s->env = (int (*)(void *, int, int, int, int, int, int))(lib + LIB_CAR_ENV); fns |= 4; }
    if (car_fn_ok(lib + LIB_CAR_LIGHT, LIB_CAR_LIGHT_W0, LIB_CAR_LIGHT_W1)) { s->light = (int (*)(void *, int, int, int, int, int, int))(lib + LIB_CAR_LIGHT); fns |= 8; }
    if (c->num[K_DR] && car_fn_ok(lib + LIB_CAR_DR, LIB_CAR_DR_W0, LIB_CAR_DR_W1)) {   /* RC63 */
        s->dr = (int (*)(void *, int, int, const int *, int))(lib + LIB_CAR_DR);
        s->dr_mode = c->num[K_DR];
        fns |= 16;
    }
    rc = fns ? oem_pthread_create(&s->tid, 0, car_main, s) : -1;
    car_put(s, oem_snprintf(s->line, sizeof s->line, f_carbegin, fns, rc == 0));
}
#else
static void car_dr(gps_state *g) { (void)g; }
static void car_flush(void *self) { (void)self; }
static void car_gal(const struct cfg *c) { (void)c; }
#endif

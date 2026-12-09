/* RC54 vim=: video in motion, done in the radio instead of the aa-proxy dongle.
 *
 * Android Auto blocks video apps and limits the UI while the car reports
 * motion. aa-proxy-rs (option video_in_motion, mitm.rs) does three things:
 * DrivingStatus forced to UNRESTRICTED, Gear forced to PARK, and at level
 * "full" also parking brake on, vehicle speed, gyro and the GPS speed and
 * bearing to 0; in addition it strips SPEED, ACCELEROMETER, GYROSCOPE and
 * DEAD_RECKONING from the service list and downgrades location
 * characterization to RAW_GPS_ONLY. That last part kills our RC38/RC39 GPS
 * work (gps_rate, gps_lead, compass). Here nothing is stripped: the sensors
 * stay announced, only the values that go to the phone are replaced.
 *
 * AndroidAuto (VW) feeds seven SensorSource::report* functions through its
 * GOT. Three of them get a wrapper of ours (same signature, argument
 * replaced, then the library function, its return value handed back):
 *   GOT 0x1761cc reportDrivingStatusData(int)            lib 0x87eec
 *   GOT 0x176410 reportGearData(int)                     lib 0x89978
 *   GOT 0x176480 reportGyroscopeData(bool,int,bool,int,bool,int) lib 0x8a844
 * Vehicle speed (GOT 0x1761b4) and car position (GOT 0x1763e8) already pass
 * gps.c (gps=1), which calls vim_speed / vim_loc right before the library;
 * the parking brake goes out from car.c (car=1) through vim_pbrake.
 * Only the arguments towards the phone change. VW's own state, the cluster,
 * the HMI and the values gps.c uses for interpolation keep the real data.
 *
 *   vim=0  off (exactly RC53)
 *   vim=1  DrivingStatus 0 (UNRESTRICTED), Gear PARK, parking brake applied
 *   vim=2  1 + vehicle speed 0 and gyro 0 (default). GPS position, GPS speed
 *          and bearing stay real, so navigation, gps_rate, gps_lead, compass
 *          are unaffected.
 *   vim=3  2 + GPS speed and bearing 0 in every car position (= aa-proxy
 *          "full"); the map arrow can then turn worse. Only if 2 is not enough.
 * Log <card>/mods/log/vim.log:
 *   B vim=2 hooks=<bits 1 ds, 2 gear, 4 gyro> lib=<base>
 *   s.ms D real=<status> sent=0         on every change of the real value
 *   s.ms G real=<gear> sent=101         on every change of the real value
 *   s.ms E hook not set: ...            slot or library not as expected
 * Each wrapper runs in the calling OEM sensor thread; no thread of ours, no
 * static or global variables (state from cfg_state.vim). All ARM code. */
#ifndef PIPE_HOST_TEST
#define VIM_GOT_DS    0x1761ccu
#define VIM_GOT_GEAR  0x176410u
#define VIM_GOT_GYRO  0x176480u
#define LIB_VIM_DS    0x87eecu
#define LIB_VIM_DS_W0 0xe92d40f0u
#define LIB_VIM_DS_W1 0xe24ddfafu
#define LIB_VIM_GEAR  0x89978u
#define LIB_VIM_GEAR_W0 0xe92d40f0u
#define LIB_VIM_GEAR_W1 0xe24ddfadu
#define LIB_VIM_GYRO  0x8a844u
#define LIB_VIM_GYRO_W0 0xe92d4ff0u
#define LIB_VIM_GYRO_W1 0xe24ddfadu
#define VIM_GEAR_PARK 101

typedef struct {
    int fd;
    u32 sec0;
    int level;
    int (*ds)(void *, int);
    int (*gear)(void *, int);
    int (*gyro)(void *, int, int, int, int, int, int);
    int last_ds, last_gear;
    u32 n_ds, n_gear, n_gyro;
    char line[128];
} vim_state;

static const char vim_default_log[] = "vim.log";
static const char vim_head[] =
    "# vim v1 (RC54): video in motion, values towards the phone replaced | B start | D driving status | G gear | E error\n";
static const char f_vbegin[] = "B vim=%d hooks=%x lib=%x\n";
static const char f_vds[] = "%u.%03u D real=%d sent=0 n=%u\n";
static const char f_vgear[] = "%u.%03u G real=%d sent=%d n=%u\n";
static const char f_verr[] = "E hook not set: %s slot=%x word=%x\n";
static const char vim_n_ds[] = "drivingstatus";
static const char vim_n_gear[] = "gear";
static const char vim_n_gyro[] = "gyro";

static vim_state *vim_get(void)
{
    return (vim_state *)cfg_get()->vim;
}

/* level for gps.c / car.c: 0 when off or not set up */
static int vim_level(void)
{
    vim_state *v = vim_get();
    return v ? v->level : 0;
}

static void vim_put(vim_state *v, int len)
{
    if (len > 0 && v->fd >= 0) oem_write(v->fd, v->line, len < (int)sizeof v->line ? (u32)len : sizeof v->line - 1);
}

static void vim_time(vim_state *v, u32 *sec, u32 *ms)
{
    qnx_timespec ts;
    *sec = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *sec = ts.sec - v->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

__attribute__((used)) int vim_ds(void *self, int status)
{
    vim_state *v = vim_get();
    if (!v || !v->ds) return 0;
    ++v->n_ds;
    if (status != v->last_ds) {
        u32 s, ms;
        v->last_ds = status;
        vim_time(v, &s, &ms);
        vim_put(v, oem_snprintf(v->line, sizeof v->line, f_vds, s, ms, status, v->n_ds));
    }
    return v->ds(self, v->level >= 1 ? 0 : status);
}

__attribute__((used)) int vim_gear(void *self, int gear)
{
    vim_state *v = vim_get();
    int out;
    if (!v || !v->gear) return 0;
    ++v->n_gear;
    out = v->level >= 1 ? VIM_GEAR_PARK : gear;
    if (gear != v->last_gear) {
        u32 s, ms;
        v->last_gear = gear;
        vim_time(v, &s, &ms);
        vim_put(v, oem_snprintf(v->line, sizeof v->line, f_vgear, s, ms, gear, out, v->n_gear));
    }
    return v->gear(self, out);
}

__attribute__((used)) int vim_gyro(void *self, int hx, int x, int hy, int y, int hz, int z)
{
    vim_state *v = vim_get();
    if (!v || !v->gyro) return 0;
    ++v->n_gyro;
    if (v->level >= 2) x = y = z = 0;
    return v->gyro(self, hx, x, hy, y, hz, z);
}

/* gps.c: vehicle speed (mm/s) towards the phone */
static int vim_speed(int speed)
{
    return vim_level() >= 2 ? 0 : speed;
}

/* gps.c: GPS speed and bearing of a car position towards the phone */
static void vim_loc(int *speed, int *brg)
{
    if (vim_level() >= 3) { *speed = 0; *brg = 0; }
}

/* car.c: parking brake towards the phone */
static int vim_pbrake(int on)
{
    return vim_level() >= 1 ? 1 : on;
}

static int vim_slot(vim_state *v, u32 slot, u32 fn, u32 w0, u32 w1, const char *name)
{
    u32 cur = *(volatile u32 *)slot;
    if ((cur == GPS_PLT0 || cur == fn) && *(volatile u32 *)fn == w0 && *(volatile u32 *)(fn + 4) == w1) return 1;
    vim_put(v, oem_snprintf(v->line, sizeof v->line, f_verr, name, cur, *(volatile u32 *)fn));
    return 0;
}

static void vim_gal(const struct cfg *c0)
{
    struct cfg *c = (struct cfg *)c0;
    vim_state *v;
    qnx_timespec ts;
    u32 lib, i, hooks = 0;
    if (!c->num[K_VIM] || c->vim) return;      /* once per AA process */
    if (!*(volatile u32 *)GOT_BT_VTABLE) return;
    lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    v = (vim_state *)OEM_NEW(sizeof(vim_state));
    if (!v) return;
    for (i = 0; i < sizeof(vim_state); ++i) ((char *)v)[i] = 0;
    v->level = c->num[K_VIM];
    v->last_ds = v->last_gear = -1;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) v->sec0 = ts.sec;
    v->fd = log_open(0, vim_default_log);
    if (v->fd >= 0) oem_write(v->fd, vim_head, sizeof vim_head - 1);
    if (vim_slot(v, VIM_GOT_DS, lib + LIB_VIM_DS, LIB_VIM_DS_W0, LIB_VIM_DS_W1, vim_n_ds)) {
        v->ds = (int (*)(void *, int))(lib + LIB_VIM_DS); hooks |= 1;
    }
    if (vim_slot(v, VIM_GOT_GEAR, lib + LIB_VIM_GEAR, LIB_VIM_GEAR_W0, LIB_VIM_GEAR_W1, vim_n_gear)) {
        v->gear = (int (*)(void *, int))(lib + LIB_VIM_GEAR); hooks |= 2;
    }
    if (vim_slot(v, VIM_GOT_GYRO, lib + LIB_VIM_GYRO, LIB_VIM_GYRO_W0, LIB_VIM_GYRO_W1, vim_n_gyro)) {
        v->gyro = (int (*)(void *, int, int, int, int, int, int))(lib + LIB_VIM_GYRO); hooks |= 4;
    }
    c->vim = v;                                /* publish before the slots point to us */
    __atomic_thread_fence(__ATOMIC_SEQ_CST);
    if (hooks & 1) *(volatile u32 *)VIM_GOT_DS = (u32)vim_ds;
    if (hooks & 2) *(volatile u32 *)VIM_GOT_GEAR = (u32)vim_gear;
    if (hooks & 4) *(volatile u32 *)VIM_GOT_GYRO = (u32)vim_gyro;
    vim_put(v, oem_snprintf(v->line, sizeof v->line, f_vbegin, v->level, hooks, lib));
}
#else
static int vim_speed(int speed) { return speed; }
static void vim_loc(int *speed, int *brg) { (void)speed; (void)brg; }
static int vim_pbrake(int on) { return on; }
static void vim_gal(const struct cfg *c) { (void)c; }
#endif

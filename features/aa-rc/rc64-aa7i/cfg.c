/* RC11 (= RC10 + phone trace switch): Android Auto settings from an SD card config file.
 * Copied from aa-rc/rc10-navtrace/cfg.c; only the phonetrace keys are new.
 *
 * Freestanding Thumb-2 code placed at fixed addresses in AndroidAuto (OEM
 * SHA-256 797264de...1e0) on top of RC7-Pipeline. It calls only functions
 * that already exist in the binary (PLT entries and local std::string
 * helpers), so no new imports. Every value that is missing or invalid in the
 * config keeps the built-in RC7 default (60 FPS, 110 DPI, 4 credits,
 * 800x480) or the identity the OEM code computes at runtime.
 *
 * Hooks (each replaces one existing bl in ARM code with blx to Thumb):
 *   cfg_credits  at 0x124d98  setMaxUnackedFrames(sink, 4)
 *   cfg_video    at 0x125010  VideoSink::addSupportedConfiguration(...)
 *   cfg_car      at 0x120cc4  car identity: make, model, year, vehicle id
 *   cfg_hu       at 0x120d08  head unit identity: make, model, sw build, sw version
 */

typedef unsigned int u32;

/* Existing OEM code, called through pointers so that blx switches to ARM. */
#ifndef CFG_HOST_TEST
#define OEM_OPEN        ((int (*)(const char *, int, ...))0x1048c0)
#define OEM_READ        ((int (*)(int, void *, u32))0x104b30)
#define OEM_CLOSE_RAW   ((int (*)(int))0x104d64)
static int lb_close(int fd);            /* RC45 logbuf.c: flushes a buffered log fd first */
#define OEM_CLOSE       lb_close
#define OEM_SET_CREDITS ((void (*)(void *, int))0x125b88)
#define OEM_ADD_CONFIG  ((int (*)(void *, int, int, int, int, int, int, int))0x104e78)
#define OEM_SET_CAR     ((void (*)(void *, void *, void *, void *, void *))0x120aa4)
#define OEM_SET_HU      ((void (*)(void *, void *, void *, void *, void *))0x120b14)
#define OEM_ASSIGN      ((void *(*)(void *, const char *))0x106bcc) /* std::string::assign(const char*) */
#endif

#define STRIDE 0x1c         /* sizeof(std::string) in this binary */
#define CAR_BASE 0x14       /* make, model, year, vehicle id */
#define HU_BASE 0x84        /* hu make, hu model, hu sw build, hu sw version */
#define BUF_SIZE 1432   /* RC64: -8 for plat + its state */ /* was 1440 */ /* RC63: -4 for dr, -8 for sysaudio + its state */ /* was 1452 */ /* RC61: -4 for vkeep */ /* was 1456 */ /* RC60: -8 for tlat, tlat state */ /* was 1464 */ /* RC56: -12 for guidduck, guidance stamp, guidance count */ /* was 1476 */ /* RC55: -4 for par */ /* was 1480 */ /* RC54: -8 for vim, vim state */ /* was 1488 */ /* RC50: -8 for pace, pace state */ /* was 1496 */ /* RC48: -12 for the aa_vis state */ /* was 1508 */ /* RC47: -8 for jitter, jitter state */ /* was 1516 */ /* RC45: -12 for logbuf, cpu, log buffer state */ /* was 1528 */ /* RC42: -4 for link */ /* was 1532 */ /* RC41: -8 for car, car state */ /* was 1540 */ /* RC39: -16 for compass, call_avail, sdu, ui_upd */ /* was 1556 */ /* RC38: -16 for phone_gps, gps_lead, gps_rate, nav_back */ /* was 1572 */ /* RC37: -16 for vr_media, ping_to, fuel, car_name */ /* was 1588 */ /* RC36: -8 for trace, trace state */ /* was 1596 */ /* RC35: -4 for huui */ /* was 1600 */ /* RC33: -8 for cmedia, cmedia state */ /* was 1608 */ /* radio: -4 for radio state */ /* was 1612 */ /* RC31: -64 for 13 aa6 keys, aa6_log, six state, guidance rate */ /* was 1676 */ /* RC29: -8 for bt, bt state */ /* GPS: -12 for gps, gps_log, gps state */ /* RC26: -4 for afocus */ /* RC25: -4 for rxprio */ /* was 1704 */   /* RC20: -8 for media/media_log */ /* was 1712 */   /* RC17: -12 for vsync/buffers/prio, -64 so prof can grow (0x74c -> 0x70c) */
#define MAX_STR 63

enum { K_DPI, K_CREDITS, K_FPS, K_RES, K_PROF, K_NAV, K_PHONE, K_COPY, K_VSYNC, K_BUFFERS, K_PRIO, K_MEDIA, K_RXPRIO, K_AFOCUS, K_GPS, K_BT,
       K_TOUCH, K_TOUCH_TO, K_UI, K_UI_L, K_UI_T, K_UI_R, K_UI_B, K_UI_THEME, K_UI_HIDE, K_GUID48, K_BYE, K_MYOU, K_RADIO, K_CMEDIA, K_HUUI, K_TRACE, K_VRMEDIA, K_PING, K_FUEL, K_PGPS, K_GLEAD, K_GRATE, K_NAVBACK, K_COMPASS, K_CALLAV, K_SDU, K_UIUPD, K_CAR, K_LINK, K_LOGBUF, K_CPU, K_JITTER, K_PACE, K_VIM, K_PAR, K_GDUCK, K_TLAT, K_VKEEP, K_DR, K_SYSA, K_PLAT, K_STR0 };
enum { N_STR = 15, S_PROF_LOG = 8, S_NAV_LOG = 9, S_PHONE_LOG = 10, S_MEDIA_LOG = 11, S_GPS_LOG = 12, S_SIX_LOG = 13, S_CAR_NAME = 14, N_KEYS = K_STR0 + N_STR };

/* RC11b: thread entry points are compiled as ARM code. QNX starts a new
 * thread at the raw entry address in ARM state (the Thumb bit is not
 * honoured); a Thumb entry then dies with SIGILL (exit code 132 seen on the
 * device with RC11). All other code stays Thumb-2 and is reached by blx. */
#define THREAD_ENTRY __attribute__((target("arm"), noinline))

#define CFG_HEAP_SIZE 16384   /* RC23: aa.cfg read limit, heap */
#ifndef CFG_HOST_TEST
#define CFG_NEW ((void *(*)(u32))0x10513c)   /* operator new */
#else
#define CFG_NEW(n) ((void *)0)
#endif

struct cfg {
    volatile int state;     /* 0 = not loaded, 1 = loading, 2 = ready */
    int num[K_STR0];        /* 0 = keep default */
    const char *str[N_STR]; /* 0 = keep runtime value */
    char buf[BUF_SIZE];
    void *plat;             /* RC64 transport round trip log (plat.c), set once */
    void *sa;               /* RC63 system audio sink state (sysaudio.c), set once */
    void *tlat;             /* RC60 touch round trip log (tlat.c), set once */
    volatile u32 gd_last;   /* RC56 focus.c: now_us()|1 of the last guidance data, 0 = none */
    volatile u32 gd_n;      /* RC56: prompts seen in this AA process */
    void *vim;              /* RC54 video in motion state (vim.c), set once */
    void *pace;             /* RC50 playout buffer (pace.c), set once */
    int vis_z;              /* RC48 vis.c: last z order from the HMI */
    volatile int vis_hmi;   /* RC49: video focus is projected (RC48: HMI visibility call) */
    volatile int vis_vid;   /* RC48: a picture was decoded since the last decoder teardown */
    void *jitter;           /* RC47 video arrival log (jitter.c), set once; before gps so the older offsets stay */
    void *gps;              /* GPS logger state (gps.c), set once */
    void *car;              /* RC41 vehicle sensor state (car.c), set once */
    void *bt;               /* RC29 Bluetooth/channel logger state (bt.c), set once */
    void *six;              /* RC31 aa6 state (six.c), set once */
    int guid_rate;          /* RC31 guidance sink rate as built (six.c) */
    void *radio;            /* radio service state (radio.c), set once */
    void *cmedia;           /* RC33 car local media logger state (carmedia.c), set once */
    void *trace;            /* RC36 protocol trace state (trace.c), set once */
    void *volatile logbuf;  /* RC45 log ring (logbuf.c), set once */
};

#ifndef CFG_HOST_TEST
_Static_assert(sizeof(struct cfg) == 0x70c, "aa.ld cfg_state size");
#endif
extern struct cfg cfg_state; /* defined in aa.ld: zero-filled RW tail */
struct cfg *cfg_get(void);

/* Packed string lists, placed in the free tail of the RC7 decode region
 * (see aa.ld). Each entry ends with NUL, the list with an empty entry.
 * The SD overlay copies the card file to /ramdisk/sdmods (/tmp = /dev/shmem has no mkdir), so the card may be
 * removed at runtime; /sdc1 is for installs without the overlay. */
/* RC15: no single fixed mount point; the card can sit in either slot. */
/* RC46: new card layout (docs/sd-karte-struktur.md): mods/config/aa.cfg first,
 * the old mods/aa/aa.cfg stays as fallback for cards with the old layout. */
static const char paths[] = "/ramdisk/sdmods/aa.cfg\0"
    "/sdc1/mods/config/aa.cfg\0/sdc2/mods/config/aa.cfg\0/sdc0/mods/config/aa.cfg\0"
    "/sdc1/mods/aa/aa.cfg\0/sdc2/mods/aa/aa.cfg\0/sdc0/mods/aa/aa.cfg\0";

/* Order must match enum and the identity field order. */
static const char keys[] =
    "dpi\0credits\0fps\0resolution\0profile\0navtrace\0phonetrace\0copy\0vsync\0buffers\0prio\0media\0rxprio\0afocus\0gps\0bt\0"
    "touch\0touch_to\0ui\0ui_l\0ui_t\0ui_r\0ui_b\0ui_theme\0ui_hide\0guid48\0bye\0myou\0radio\0cmedia\0huui\0trace\0vr_media\0ping_to\0fuel\0phone_gps\0gps_lead\0gps_rate\0nav_back\0compass\0call_avail\0sdu\0ui_upd\0car\0link\0logbuf\0cpu\0jitter\0pace\0vim\0par\0guidduck\0tlat\0vkeep\0dr\0sysaudio\0plat\0"
    "make\0model\0year\0vehicle_id\0"
    "hu_make\0hu_model\0hu_sw_build\0hu_sw_version\0profile_log\0navtrace_log\0phonetrace_log\0media_log\0gps_log\0aa6_log\0car_name\0";

static const char res800[] = "800x480";

static const char *next(const char *s)
{
    while (*s++) { }
    return s;
}

static int same(const char *a, const char *b)
{
    while (*a && *a == *b) { ++a; ++b; }
    return *a == *b;
}

static int blank(char ch)
{
    return ch == ' ' || ch == '\t';
}

static int number(const char *s, int lo, int hi)
{
    int v = 0;
    if (!*s) return 0;
    for (; *s; ++s) {
        if (*s < '0' || *s > '9' || v > 10000) return 0;
        v = v * 10 + (*s - '0');
    }
    return v >= lo && v <= hi ? v : 0;
}

static int value(int k, const char *v)
{
    switch (k) {
    case K_DPI: return number(v, 60, 480);
    case K_CREDITS: return number(v, 1, 8);
    case K_FPS: { int f = number(v, 30, 60); return f == 30 || f == 60 ? f : 0; }
    /* 720p/1080p exceed the MCP decoder limit of 1024x480 set in the boot image. */
    case K_RES: return same(v, res800) ? 1 : 0;
    case K_PROF: return number(v, 0, 1);
    case K_NAV: return number(v, 0, 2);
    case K_PHONE: return number(v, 0, 1);
    case K_COPY: return number(v, 0, 4);   /* RC19: 4 = zero copy */
    /* RC17: vsync=1 keeps the OEM swap interval, vsync=0 is stored as 2 (0 = unset) */
    case K_VSYNC: return v[0] == '0' && !v[1] ? 2 : v[0] == '1' && !v[1] ? 1 : 0;
    case K_BUFFERS: return number(v, 2, 3);
    case K_PRIO: return number(v, 10, 30);
    case K_MEDIA: return number(v, 0, 1);   /* RC20 */
    case K_RXPRIO: return number(v, 10, 40); /* RC25 */
    case K_GPS: return number(v, 0, 1);      /* GPS logger (gps.c) */
    case K_BT: return number(v, 0, 1);       /* RC29 BT/channel logger (bt.c) */
    /* RC31 aa6 (six.c) */
    case K_TOUCH: return number(v, 0, 2);
    case K_TOUCH_TO: return number(v, 300, 10000);
    case K_UI: case K_GUID48: case K_BYE: case K_CMEDIA: return number(v, 0, 1);
    case K_VRMEDIA: return number(v, 0, 1);  /* RC37: CAN_PLAY_NATIVE_MEDIA_DURING_VR */
    case K_PING: return number(v, 1000, 30000); /* RC37: ping timeout for the phone, ms */
    case K_GLEAD: return number(v, 0, 2000); /* RC38: car position sent ahead by this many ms (gps.c) */
    case K_CPU: return number(v, 0, 2);      /* RC45: AA threads on one core: 1 = second core, 2 = first core */
    case K_VIM: return number(v, 0, 3);      /* RC54: video in motion level (vim.c) */
    case K_TLAT: return number(v, 0, 1);     /* RC60: touch to first video frame log (tlat.c) */
    case K_PLAT: return number(v, 0, 1);     /* RC64: ping round trip radio <-> phone (plat.c) */
    case K_SYSA: return number(v, 0, 1);     /* RC63: own SYSTEM_AUDIO sink, mixed into AA media/guidance (sysaudio.c) */
    case K_DR: return number(v, 0, 2);       /* RC63: dead reckoning to the phone (car.c car_dr), 2 = steering sign mirrored */
    case K_VKEEP: return number(v, 0, 3600); /* RC61: s the phone keeps streaming while the radio menu is shown (six.c vk_*) */
    case K_GDUCK: return number(v, 0, 1);    /* RC56: duck instead of loss while a nav prompt plays (focus.c) */
    case K_PAR: return number(v, 5000, 20000); /* RC55: pixel aspect ratio x 10000 (OEM 10000) */
    case K_PACE: { int p = number(v, 0, 150); return p >= 20 ? p : 0; }   /* RC50: playout delay in ms (pace.c) */
    case K_JITTER:   /* RC47: per picture phone timestamp and arrival time (jitter.c) */
    case K_LOGBUF:   /* RC45: logs go through a RAM ring and a writer thread (logbuf.c) */
    case K_LINK:     /* RC42: phone app link over the control channel (link.c) */
    case K_CAR:      /* RC41: vehicle sensors from the HMI extension (car.c) */
    case K_COMPASS: case K_CALLAV: case K_SDU: case K_UIUPD: return number(v, 0, 1);   /* RC39 */
    case K_NAVBACK: return number(v, 0, 2);  /* RC38: KEYCODE_NAVIGATION when AA gets the screen back; 1 = only while guiding, 2 = always */
    case K_GRATE: return number(v, 0, 10);   /* RC38: car position reports per second (gps.c) */
    case K_PGPS: return number(v, 0, 2);     /* RC38: hide the car position sensors from the phone */
    case K_FUEL: return number(v, 1, 12);    /* RC37: FuelType for the sensor service */
    case K_TRACE: return number(v, 0, 1);    /* RC36 protocol trace (trace.c) */
    case K_HUUI: return number(v, 0, 2);     /* RC35: video channel 0x8011 logger (1) and reply (2) */
    case K_RADIO: return number(v, 0, 4);    /* RC34: 2 = answer the phone (v1), RC51: 3 = radio API v2, RC53: 4 = v2, arrows step the frequency */
    case K_UI_L: case K_UI_T: case K_UI_R: case K_UI_B: return number(v, 0, 240);
    case K_UI_THEME: return v[0] >= '0' && v[0] <= '2' && !v[1] ? v[0] - '0' + 1 : 0;   /* stored +1, 0 = not sent */
    case K_UI_HIDE: return number(v, 0, 7);
    case K_MYOU: { int m = number(v, 0, 3); return m == 1 ? 0 : m; }
    case K_AFOCUS: return number(v, 0, 3);   /* RC26: 1 transient loss, RC27: 2 answer requests, 3 both */
    default: return 0;
    }
}

static void parse(struct cfg *c, char *buf, int len)
{
    char *p = buf, *end = buf + len;
    while (p < end) {
        char *line = p, *eq = 0, *e, *val;
        const char *key;
        int k;
        while (p < end && *p != '\n') { if (*p == '=' && !eq) eq = p; ++p; }
        e = p;
        if (p < end) ++p;
        *e = 0;
        if (line == buf && (unsigned char)line[0] == 0xef &&
            (unsigned char)line[1] == 0xbb && (unsigned char)line[2] == 0xbf)
            line += 3; /* UTF-8 BOM from Windows editors */
        while (blank(*line)) ++line;
        if (*line == '#' || !eq || eq < line) continue;
        while (e > eq + 1 && (e[-1] == '\r' || blank(e[-1]))) *--e = 0;
        val = eq + 1;
        while (blank(*val)) ++val;
        *eq = 0;
        while (eq > line && blank(eq[-1])) *--eq = 0;
        for (k = 0, key = keys; k < N_KEYS; ++k, key = next(key)) {
            if (!same(line, key)) continue;
            if (k >= K_STR0) {
                if (*val && e - val <= MAX_STR) c->str[k - K_STR0] = val;
            } else {
                c->num[k] = value(k, val);
            }
            break;
        }
    }
}

struct cfg *cfg_get(void)
{
    struct cfg *c = &cfg_state;
    int expected = 0;
    if (__atomic_load_n(&c->state, __ATOMIC_ACQUIRE) == 2) return c;
    if (__atomic_compare_exchange_n(&c->state, &expected, 1, 0,
                                    __ATOMIC_ACQUIRE, __ATOMIC_ACQUIRE)) {
        const char *path;
        for (path = paths; *path; path = next(path)) {
            int fd = OEM_OPEN(path, 0 /* O_RDONLY */);
            int n, len = 0, cap = CFG_HEAP_SIZE;
            char *buf;
            if (fd < 0) continue;
            /* RC23: read into a heap buffer (never freed: the str[] values
             * point into it), so the file size no longer has to fit into the
             * RW tail. Fallback: the old fixed buffer. */
            buf = (char *)CFG_NEW(CFG_HEAP_SIZE);
            if (!buf) { buf = c->buf; cap = BUF_SIZE; }
            while (len < cap - 1 && (n = OEM_READ(fd, buf + len, (u32)(cap - 1 - len))) > 0)
                len += n;
            OEM_CLOSE(fd);
            buf[len] = 0;
            parse(c, buf, len);
            break;
        }
        __atomic_store_n(&c->state, 2, __ATOMIC_RELEASE);
    } else {
        while (__atomic_load_n(&c->state, __ATOMIC_ACQUIRE) != 2) { }
    }
    return c;
}

void cfg_credits(void *sink, int def)
{
    struct cfg *c = cfg_get();
    OEM_SET_CREDITS(sink, c->num[K_CREDITS] ? c->num[K_CREDITS] : def);
}

int cfg_video(void *sink, int res, int fps, int wmargin, int hmargin,
              int density, int depth, int aspect)
{
    struct cfg *c = cfg_get();
    if (c->num[K_RES]) res = c->num[K_RES];
    if (c->num[K_FPS]) fps = c->num[K_FPS];
    if (c->num[K_DPI]) density = c->num[K_DPI];
    /* RC55: pixelAspectRatioE4 to the phone (OEM passes 10000 = square pixels,
     * 0x124fa4). Lets the phone lay out with different horizontal and vertical
     * dp scales, e.g. dpi=130 par=11800: height 591 dp (Gboard phone layout,
     * full-width keys) with roughly the width of dpi 110. */
    if (c->num[K_PAR]) aspect = c->num[K_PAR];
    return OEM_ADD_CONFIG(sink, res, fps, wmargin, hmargin, density, depth, aspect);
}

static void identity(char *obj, u32 base, const char *const *s)
{
    int i;
    for (i = 0; i < 4; ++i)
        if (s[i]) OEM_ASSIGN(obj + base + i * STRIDE, s[i]);
}

void cfg_car(void *obj, void *make, void *model, void *year, void *id)
{
    OEM_SET_CAR(obj, make, model, year, id);
    identity(obj, CAR_BASE, cfg_get()->str);
}

void cfg_hu(void *obj, void *make, void *model, void *build, void *version)
{
    OEM_SET_HU(obj, make, model, build, version);
    identity(obj, HU_BASE, cfg_get()->str + 4);
}

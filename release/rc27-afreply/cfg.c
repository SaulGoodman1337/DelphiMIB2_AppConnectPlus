/* RC11 (= RC10 + phone trace switch): Android Auto settings from an SD card config file.
 * Copied from release/rc10-navtrace/cfg.c; only the phonetrace keys are new.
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
#define OEM_CLOSE       ((int (*)(int))0x104d64)
#define OEM_SET_CREDITS ((void (*)(void *, int))0x125b88)
#define OEM_ADD_CONFIG  ((int (*)(void *, int, int, int, int, int, int, int))0x104e78)
#define OEM_SET_CAR     ((void (*)(void *, void *, void *, void *, void *))0x120aa4)
#define OEM_SET_HU      ((void (*)(void *, void *, void *, void *, void *))0x120b14)
#define OEM_ASSIGN      ((void *(*)(void *, const char *))0x106bcc) /* std::string::assign(const char*) */
#endif

#define STRIDE 0x1c         /* sizeof(std::string) in this binary */
#define CAR_BASE 0x14       /* make, model, year, vehicle id */
#define HU_BASE 0x84        /* hu make, hu model, hu sw build, hu sw version */
#define BUF_SIZE 1696   /* RC26: -4 for afocus */ /* RC25: -4 for rxprio */ /* was 1704 */   /* RC20: -8 for media/media_log */ /* was 1712 */   /* RC17: -12 for vsync/buffers/prio, -64 so prof can grow (0x74c -> 0x70c) */
#define MAX_STR 63

enum { K_DPI, K_CREDITS, K_FPS, K_RES, K_PROF, K_NAV, K_PHONE, K_COPY, K_VSYNC, K_BUFFERS, K_PRIO, K_MEDIA, K_RXPRIO, K_AFOCUS, K_STR0 };
enum { N_STR = 12, S_PROF_LOG = 8, S_NAV_LOG = 9, S_PHONE_LOG = 10, S_MEDIA_LOG = 11, N_KEYS = K_STR0 + N_STR };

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
static const char paths[] = "/ramdisk/sdmods/aa.cfg\0/sdc1/mods/aa/aa.cfg\0/sdc2/mods/aa/aa.cfg\0/sdc0/mods/aa/aa.cfg\0";

/* Order must match enum and the identity field order. */
static const char keys[] =
    "dpi\0credits\0fps\0resolution\0profile\0navtrace\0phonetrace\0copy\0vsync\0buffers\0prio\0media\0rxprio\0afocus\0"
    "make\0model\0year\0vehicle_id\0"
    "hu_make\0hu_model\0hu_sw_build\0hu_sw_version\0profile_log\0navtrace_log\0phonetrace_log\0media_log\0";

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

/* RC36: protocol trace (trace=1 in aa.cfg) -> <card>/mods/log/aatrace.log
 *
 * One test drive should answer every open question of the 6.x work (radio
 * variant, car local media, the HU-UI request 0x8011, audio setup): this
 * module writes down every protocol message of every channel, both
 * directions, with its payload.
 *
 *   incoming: the routeMessage slot (vtable word 7) of every endpoint in the
 *     GalReceiver service table (gal+0x100, ids 1..32) is replaced in a
 *     per-object vtable copy; the control channel comes from six_route.
 *   outgoing: six_qout (lib GOT hook on MessageRouter::queueOutgoing) and
 *     six_cmq (ChannelOpenResponse).
 *
 * To keep the file small each (direction, channel, type) is written in full
 * (up to 768 bytes) three times, then 27 times with the first 32 bytes, then
 * only counted ("N" line at 100, 1000, 10000 ... and at the next session).
 *
 *   B gal=<x> eps=<n>                    session start, endpoints wrapped
 *   E id=<n> obj=<x> vptr=<x> route=<x>  one line per wrapped endpoint
 *   < ch=<n> type=<hex> len=<n> #<count>  phone -> radio      (then "  hex <off> ..")
 *   > ch=<n> type=<hex> len=<n> #<count>  radio -> phone
 *   N <dir> ch=<n> type=<hex> count=<n>  counter
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define TR_IDS 33
#define TR_WORDS 64       /* vtable copy: 62 slots, the longest known endpoint vtable has 16 */
#define TR_ROUTE 7
#define TR_CNT 128
#define TR_FULL 3
#define TR_SHORT 30
#define TR_FULL_MAX 768

typedef struct { unsigned char used, dir, ch, pad; u32 type, n; } tr_cnt;

typedef struct {
    int fd;
    u32 sec0;
    void *gal;
    void *obj[TR_IDS];
    six_route_fn orig[TR_IDS];
    u32 vt[TR_IDS][TR_WORDS];
    tr_cnt cnt[TR_CNT];
} tr_state;

static const char tr_default_log[] = "aatrace.log";
static const char tr_head[] =
    "# aa-trace v1 (RC36): s.ms B session | E endpoint | < phone->radio | > radio->phone (ch, type, len, #count, hex) | N counter\n";
static const char f_tbegin[] = "%u.%03u B gal=%x eps=%u\n";
static const char f_tep[] = "%u.%03u E id=%u obj=%x vptr=%x route=%x\n";
static const char f_tmsg[] = "%u.%03u %s ch=%u type=%x len=%u #%u\n";
static const char f_tmsgs[] = "%u.%03u %s ch=%u type=%x len=%u #%u hex=%s\n";
static const char f_thex[] = "  hex %u %s\n";
static const char f_tcnt[] = "%u.%03u N %s ch=%u type=%x count=%u\n";

static const char tr_in[] = "<", tr_out[] = ">";
#define TR_DIR(d) ((d) == '<' ? tr_in : tr_out)

static tr_state *tr_get(void) { return (tr_state *)cfg_state.trace; }

static void tr_time(tr_state *t, u32 *s, u32 *ms)
{
    qnx_timespec ts;
    *s = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *s = ts.sec - t->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

static void tr_putl(tr_state *t, const char *ln, int len, u32 cap)
{
    if (len > 0 && t->fd >= 0) oem_write(t->fd, ln, len < (int)cap ? (u32)len : cap - 1);
}
#define TR_LOG(t, ...) do { char ln_[256]; tr_putl(t, ln_, oem_snprintf(ln_, sizeof ln_, __VA_ARGS__), sizeof ln_); } while (0)

static tr_cnt *tr_count(tr_state *t, int dir, u32 ch, u32 type)
{
    u32 i, h = (type * 31u + ch * 7u + (u32)dir) % TR_CNT;
    for (i = 0; i < TR_CNT; ++i) {
        tr_cnt *c = &t->cnt[(h + i) % TR_CNT];
        if (!c->used) {
            c->used = 1; c->dir = (unsigned char)dir; c->ch = (unsigned char)ch; c->type = type; c->n = 0;
            return c;
        }
        if (c->dir == dir && c->ch == ch && c->type == type) return c;
    }
    return 0;                                   /* table full: not logged */
}

/* p = payload after the two type bytes */
static void tr_note(int dir, u32 ch, u32 type, const unsigned char *p, u32 n)
{
    tr_state *t = tr_get();
    tr_cnt *c;
    u32 s, ms, k, i;
    char hx[2 * 96 + 1];
    if (!t) return;
    ch &= 0xff; type &= 0xffff;
    c = tr_count(t, dir, ch, type);
    if (!c) return;
    k = ++c->n;
    if (k > TR_SHORT) {
        if (k == 100 || k == 1000 || k == 10000 || k == 100000) {
            tr_time(t, &s, &ms);
            TR_LOG(t, f_tcnt, s, ms, TR_DIR(dir), ch, type, k);
        }
        return;
    }
    if (!p) n = 0;
    tr_time(t, &s, &ms);
    if (k > TR_FULL) {
        six_hex(hx, p, n, 32);
        TR_LOG(t, f_tmsgs, s, ms, TR_DIR(dir), ch, type, n, k, hx);
        return;
    }
    TR_LOG(t, f_tmsg, s, ms, TR_DIR(dir), ch, type, n, k);
    for (i = 0; i < n && i < TR_FULL_MAX; i += 96) {
        six_hex(hx, p + i, n - i, 96);
        TR_LOG(t, f_thex, i, hx);
    }
}

static void tr_note_buf(int dir, u32 ch, const void *buf, u32 len)
{
    const unsigned char *b = (const unsigned char *)buf;
    if (b && len >= 2) tr_note(dir, ch, ((u32)b[0] << 8) | b[1], b + 2, len - 2);
}

static void tr_note_io(int dir, u32 ch, u32 type, const void *spp)
{
    const u32 *io = spp ? ((const u32 *const *)spp)[1] : 0;
    if (io && io[0] && io[3] >= io[2] + 2) tr_note(dir, ch, type, (const unsigned char *)io[0] + io[2] + 2, io[3] - io[2] - 2);
    else tr_note(dir, ch, type, 0, 0);
}

__attribute__((used)) int tr_route(void *self, u32 ch, u32 type, const void *spp)
{
    tr_state *t = tr_get();
    u32 i;
    for (i = 1; i < TR_IDS; ++i)
        if (t->obj[i] == self) break;
    if (i == TR_IDS) return -1;                 /* cannot happen: only recorded objects carry this slot */
    tr_note_io('<', ch, type, spp);
    return t->orig[i](self, ch, type, spp);
}

/* end of every GalReceiver::start hook: all services are registered */
static void tr_gal(const struct cfg *c0, void *gal)
{
    struct cfg *c = (struct cfg *)c0;
    tr_state *t = tr_get();
    u32 i, j, n = 0, s, ms;
    if (!c->num[K_TRACE] || !gal) return;
    if (!t) {
        qnx_timespec ts;
        t = (tr_state *)OEM_NEW(sizeof(tr_state));
        if (!t) return;
        for (i = 0; i < sizeof(tr_state); ++i) ((char *)t)[i] = 0;
        if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) t->sec0 = ts.sec;
        t->fd = log_open(0, tr_default_log);
        if (t->fd < 0) return;                  /* no log, no hooks */
        oem_write(t->fd, tr_head, sizeof tr_head - 1);
        c->trace = t;
    }
    tr_time(t, &s, &ms);
    for (i = 0; i < TR_CNT; ++i) {              /* counters of the session before */
        tr_cnt *k = &t->cnt[i];
        if (k->used && k->n > TR_SHORT) TR_LOG(t, f_tcnt, s, ms, TR_DIR(k->dir), (u32)k->ch, k->type, k->n);
        k->used = 0;
    }
    for (i = 1; i < TR_IDS; ++i) {
        u32 *obj = (u32 *)((const u32 *)gal)[64 + i];
        const u32 *ov;
        if (!obj) { t->obj[i] = 0; continue; }
        ++n;
        if (obj[0] == (u32)&t->vt[i][2] && t->obj[i] == obj) continue;   /* still wrapped */
        ov = (const u32 *)(obj[0] - 8);
        TR_LOG(t, f_tep, s, ms, i, (u32)obj, obj[0], obj[0] ? ov[TR_ROUTE] : 0);
        if (!obj[0] || !ov[TR_ROUTE] || ov[TR_ROUTE] == (u32)tr_route) { t->obj[i] = 0; continue; }
        t->obj[i] = 0;                          /* tr_route must not find a half built entry */
        for (j = 0; j < TR_WORDS; ++j) t->vt[i][j] = ov[j];
        t->orig[i] = (six_route_fn)ov[TR_ROUTE];
        t->vt[i][TR_ROUTE] = (u32)tr_route;
        t->obj[i] = obj;
        obj[0] = (u32)&t->vt[i][2];
    }
    TR_LOG(t, f_tbegin, s, ms, (u32)gal, n);
    t->gal = gal;
}
#else
static void tr_note_buf(int dir, u32 ch, const void *buf, u32 len) { (void)dir; (void)ch; (void)buf; (void)len; }
static void tr_note_io(int dir, u32 ch, u32 type, const void *spp) { (void)dir; (void)ch; (void)type; (void)spp; }
#endif

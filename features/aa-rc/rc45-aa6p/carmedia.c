/* RC33: car local media service logger (cmedia=1 in aa.cfg).
 *
 * "USB/SD-Medien in AA": AA 6.x knows Service field 16 car_local_media_service,
 * but no message of that channel is public (aa6-protos/FIELDS.md). This module
 * finds out what the phone does with it: it registers a plain endpoint with
 * GalReceiver::registerService (so the library accepts a channel open for its
 * id), six.c appends "Service {1 id, 16 {}}" to the rewritten service
 * discovery response, and everything the phone sends on the channel is logged
 * raw to <card>/mods/log/cmedia.log. Nothing is answered.
 *
 * The endpoint is a ProtocolEndpointBase with a vtable copy:
 *   slot 4 onChannelClosed -> log, base
 *   slot 6 onChannelOpened -> log, base
 *   slot 7 routeMessage    -> log raw, return 0 (base would send "unexpected")
 *   slot 9 addDiscoveryInfo (pure virtual in the base) -> empty stub
 * The SDR safety net of six.c covers it: a phone that rejects the list twice
 * gets the list without this service ("S sdr fallback").
 *
 *   B lib=.. gal=..   start      R id=<n> ok=<0|1>   registered
 *   O ch=<n> / C ch=<n>          M type=<hex> len=<n> hex=<at most 96 bytes>
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define LIB_PEB_VTABLE 0x117210u    /* vtable for ProtocolEndpointBase */
#define CM_HEX_MAX 96

typedef struct {
    const u32 *vt;
    unsigned char open, channel, pad0[2];
    void *router;
    u32 id;
    unsigned char raw, pad1[3];
    u32 spare[11];                   /* zero; the base class ends at 0x14 */
} cm_ep;

typedef struct {
    int fd;
    u32 sec0, lib, id;
    void *gal;
    u32 vt[VT_WORDS];
} cm_state;

static const char cm_default_log[] = "cmedia.log";
static const char cm_head[] =
    "# aa-cmedia v1 (car_local_media_service, field 16): s.ms B start | R service id | O/C channel open/close | M phone message (type, len, payload hex)\n";
static const char f_cbegin[] = "%u.%03u B lib=%x gal=%x\n";
static const char f_creg[] = "%u.%03u R id=%u ok=%d\n";
static const char f_cerr[] = "%u.%03u E not registered: unexpected library (%x %x)\n";
static const char f_copen[] = "%u.%03u O ch=%u\n";
static const char f_cclose[] = "%u.%03u C ch=%u\n";
static const char f_cmsg[] = "%u.%03u M type=%x len=%u hex=%s\n";

static cm_state *cm_get(void) { return (cm_state *)cfg_state.cmedia; }

static u32 cm_service_id(void)
{
    cm_state *m = cm_get();
    return m && m->gal ? m->id : 0;
}

static void cm_time(cm_state *m, u32 *s, u32 *ms)
{
    qnx_timespec ts;
    *s = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *s = ts.sec - m->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

static void cm_putl(cm_state *m, const char *ln, int len, u32 cap)
{
    if (len > 0 && m->fd >= 0) oem_write(m->fd, ln, len < (int)cap ? (u32)len : cap - 1);
}
#define CM_LOG(m, ...) do { char ln_[2 * CM_HEX_MAX + 64]; \
    cm_putl(m, ln_, oem_snprintf(ln_, sizeof ln_, __VA_ARGS__), sizeof ln_); } while (0)
#define CM_T(m) u32 s_, ms_; cm_time(m, &s_, &ms_)

__attribute__((used)) void cm_disc(void *ep, void *resp) { (void)ep; (void)resp; }

__attribute__((used)) void cm_opened(cm_ep *ep, u32 ch0)
{
    cm_state *m = cm_get();
    ((void (*)(cm_ep *, u32))(m->lib + LIB_EP_OPENED))(ep, ch0);
    {
        CM_T(m);
        CM_LOG(m, f_copen, s_, ms_, ch0 & 0xff);
    }
    EV('m', 1, ch0 & 0xff, 0, 0);
}

__attribute__((used)) void cm_closed(cm_ep *ep, u32 ch0)
{
    cm_state *m = cm_get();
    ((void (*)(cm_ep *, u32))(m->lib + LIB_EP_CLOSED))(ep, ch0);
    {
        CM_T(m);
        CM_LOG(m, f_cclose, s_, ms_, ch0 & 0xff);
    }
    EV('m', 0, ch0 & 0xff, 0, 0);
}

/* Buffer layout as in nav_route / radio_route. */
__attribute__((used)) int cm_route(cm_ep *ep, unsigned char ch, unsigned short type, const u32 *sp)
{
    cm_state *m = cm_get();
    char hex[2 * CM_HEX_MAX + 1];
    const u32 *b = sp ? (const u32 *)sp[1] : 0;
    const unsigned char *p = 0;
    u32 len = 0, i, k;
    (void)ep; (void)ch;
    if (b && b[0] && b[3] >= b[2] + 2) {
        p = (const unsigned char *)(b[0] + b[2] + 2);
        len = b[3] - b[2] - 2;
    }
    k = len < CM_HEX_MAX ? len : CM_HEX_MAX;
    for (i = 0; i < k; ++i) {
        hex[2 * i] = hexdig[p[i] >> 4];
        hex[2 * i + 1] = hexdig[p[i] & 15];
    }
    hex[2 * k] = 0;
    {
        CM_T(m);
        CM_LOG(m, f_cmsg, s_, ms_, (u32)type, len, hex);
    }
    EV('m', type, len, 0, 0);
    return 0;
}

static void cm_gal(const struct cfg *c0, void *gal)
{
    struct cfg *c = (struct cfg *)c0;
    cm_state *m = cm_get();
    const u32 *ov;
    cm_ep *ep;
    u32 lib, i, id;
    int ok = 0;
    if (!c->num[K_CMEDIA] || !c->six) return;   /* needs the SDR rewrite of six.c */
    if (!m) {
        qnx_timespec ts;
        m = (cm_state *)OEM_NEW(sizeof(cm_state));
        if (!m) return;
        for (i = 0; i < sizeof(cm_state); ++i) ((char *)m)[i] = 0;
        if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) m->sec0 = ts.sec;
        m->fd = log_open(0, cm_default_log);
        if (m->fd < 0) return;                  /* no log, no announcement */
        oem_write(m->fd, cm_head, sizeof cm_head - 1);
        c->cmedia = m;
    }
    if (m->gal == gal) return;                  /* once per GalReceiver */
    m->gal = 0;                                 /* no service entry until registered again */
    if (!*(volatile u32 *)GOT_BT_VTABLE) return;
    lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    ov = (const u32 *)(lib + LIB_PEB_VTABLE);
    {
        CM_T(m);
        CM_LOG(m, f_cbegin, s_, ms_, lib, (u32)gal);
        /* RC34: on the device these slots hold AA's PLT stubs (0x104914/0x104bc0), like in nav.c */
        if (!ep_slot_ok(ov[VT_OPENED], lib + LIB_EP_OPENED, AA_EP_OPENED) || !ep_slot_ok(ov[VT_CLOSED], lib + LIB_EP_CLOSED, AA_EP_CLOSED)) {
            CM_LOG(m, f_cerr, s_, ms_, ov[VT_OPENED], ov[VT_CLOSED]);
            return;
        }
    }
    ep = (cm_ep *)OEM_NEW(sizeof(cm_ep));
    if (!ep) return;
    m->lib = lib;
    for (i = 0; i < VT_WORDS; ++i) m->vt[i] = ov[i];
    m->vt[VT_OPENED] = (u32)cm_opened;
    m->vt[VT_CLOSED] = (u32)cm_closed;
    m->vt[VT_ROUTE] = (u32)cm_route;
    m->vt[VT_DISC] = (u32)cm_disc;
    for (i = 0; i < sizeof(cm_ep); ++i) ((char *)ep)[i] = 0;
    ep->vt = m->vt + 2;                         /* address point */
    ep->router = gal;
    for (id = NAV_FIRST_ID; id <= NAV_LAST_ID && !ok; ++id) {
        ep->id = id;
        ok = OEM_REGISTER(gal, ep) != 0;
    }
    {
        CM_T(m);
        CM_LOG(m, f_creg, s_, ms_, ok ? ep->id : 0, ok);
    }
    if (ok) { m->id = ep->id; m->gal = gal; }
}

/* RC34: the GalReceiver was rebuilt: every module registers again. */
static void gal_forget(void)
{
    radio_state *r = radio_get();
    cm_state *m = cm_get();
    if (nav) nav->gal = 0;
    if (phone) phone->gal = 0;
    if (media) media->log->gal = 0;
    if (r) r->gal = 0;
    if (m) m->gal = 0;
}
#else
static u32 cm_service_id(void) { return 0; }
static void gal_forget(void) { }
#endif

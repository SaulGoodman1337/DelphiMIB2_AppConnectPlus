/* AA radio service, stage 1 (radio=1 in aa.cfg): announce the car's FM tuner
 * to the phone and log everything the phone sends on that channel.
 *
 * AndroidAuto never instantiates RadioEndpoint, but the class is complete in
 * libautoreceiver (GAL 1.3, radio API v1, ids 0x8001..0x8019). Same method
 * as nav.c: build one object, register it with GalReceiver::registerService
 * before GalReceiver::start, so the library adds radio_service (Service
 * field 7) to the service discovery response by itself.
 *
 * Stage 1 does NOT let the library parse or answer anything: phones with
 * AA >= 16.2 use radio API v2 (0x801A..0x8023), which the 1.3 library does
 * not know, and the v1 callbacks need the VW tuner. The vtable copy replaces
 *   slot 4 onChannelClosed -> log, ProtocolEndpointBase::onChannelClosed
 *   slot 6 onChannelOpened -> log, ProtocolEndpointBase::onChannelOpened
 *          (RadioEndpoint::onChannelOpened 0x84688 would ask the callbacks
 *          for the tuner state and send RadioStateNotification)
 *   slot 7 routeMessage    -> log raw, return 0 (never reaches the library)
 * so the callback object is never called; it still gets a table of stubs.
 *
 * Layout evidence (library VAs):
 *   RadioEndpoint: ProtocolEndpointBase (+0 vt, +4 open, +5 channel,
 *   +8 router, +0xc id, +0x10 raw), +0x14 RadioConfigurationStruct {word,
 *   vector<RadioPropertiesStruct> begin/end/cap at +0x18/+0x1c/+0x20},
 *   +0x24 refcount*, +0x28 IRadioCallbacks* (registerCallbacks 0x82a48,
 *   handlers 0x828c8.. load [this+0x28]).
 *   RadioPropertiesStruct, 80 bytes (addDiscoveryInfo 0x83164, r7): +0
 *   radio_id, +4 type, +0xc/+0x10 vector<Range{min,max}>, +0x1c/+0x20
 *   vector<int> channel_spacings, +0x28 channel_spacing, then ints where a
 *   negative value means "field not set": +0x2c background_tuner, +0x30
 *   region, +0x34 rds, +0x38 af_switch, +0x3c ta, +0x40 traffic_service,
 *   +0x44 audio_loopback, +0x48 mute_capability, +0x4c station_presets_access.
 *
 * Output <card>/mods/log/radio.log:
 *   B lib=.. gal=..        start
 *   R id=<n> ok=<0|1>      service registered under this id
 *   O ch=<n> / C ch=<n>    phone opened / closed the radio channel
 *   M type=<hex> len=<n> hex=<payload, at most 96 bytes>   phone message
 *   E ...                  not registered (unexpected library)
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define LIB_RADIO_VTABLE  0x117240u
#define LIB_RADIO_OPENED  0x84688u
#define LIB_RADIO_ROUTE   0x82ac0u
#define LIB_RADIO_DISC    0x83164u
#define RADIO_HEX_MAX 96
#define RADIO_CB_SLOTS 16

typedef struct {
    int radio_id, type, pad0;
    const int *range_b, *range_e, *range_c;
    int pad1;
    const int *sp_b, *sp_e, *sp_c;
    int spacing, bg_tuner, region, rds, af_switch, ta, traffic, loopback, mute, presets;
} radio_props;                    /* 80 bytes */

typedef struct {
    const u32 *vt;
    unsigned char open, channel, pad0[2];
    void *router;
    u32 id;
    unsigned char raw, pad1[3];
    u32 cfg0;
    const radio_props *p_b, *p_e, *p_c;
    volatile int *refcount;
    void *callback;
} radio_ep;                       /* 0x2c bytes */

typedef struct {
    int fd;
    u32 sec0, lib;
    void *gal;
    volatile int refcount;
    const void *callback_vt;
    u32 vt[VT_WORDS];
    u32 cb_vt[RADIO_CB_SLOTS];
    radio_props props[1];
    int range[2];
    int spacings[1];
} radio_state;

static const char radio_default_log[] = "radio.log";
static const char radio_head[] =
    "# aa-radio v1: s.ms B start | R service id | O/C channel open/close | M phone message (type, len, payload hex)\n";
static const char f_rbegin[] = "%u.%03u B lib=%x gal=%x\n";
static const char f_rreg[] = "%u.%03u R id=%u ok=%d\n";
static const char f_rerr[] = "%u.%03u E radio not registered: step=%d val=%x\n";
static const char f_ropen[] = "%u.%03u O ch=%u\n";
static const char f_rclose[] = "%u.%03u C ch=%u\n";
static const char f_rmsg[] = "%u.%03u M type=%x len=%u hex=%s\n";

static radio_state *radio_get(void) { return (radio_state *)cfg_state.radio; }

static void radio_time(radio_state *r, u32 *s, u32 *ms)
{
    qnx_timespec ts;
    *s = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *s = ts.sec - r->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

static void radio_putl(radio_state *r, const char *ln, int len, u32 cap)
{
    if (len > 0 && r->fd >= 0) oem_write(r->fd, ln, len < (int)cap ? (u32)len : cap - 1);
}
#define RADIO_LOG(r, ...) do { char ln_[2 * RADIO_HEX_MAX + 64]; \
    radio_putl(r, ln_, oem_snprintf(ln_, sizeof ln_, __VA_ARGS__), sizeof ln_); } while (0)
#define RADIO_T(r) u32 s_, ms_; radio_time(r, &s_, &ms_)

/* IRadioCallbacks stub: never reached in stage 1 (see header). */
__attribute__((used)) int radio_cb_stub(void) { return 0; }

__attribute__((used)) void radio_opened(radio_ep *ep, u32 ch0)
{
    radio_state *r = radio_get();
    u32 ch = ch0 & 0xff;                       /* upper bits are not guaranteed */
    ((void (*)(radio_ep *, u32))(r->lib + LIB_EP_OPENED))(ep, ch0);
    {
        RADIO_T(r);
        RADIO_LOG(r, f_ropen, s_, ms_, ch);
    }
    EV('q', 1, ch, 0, 0);
}

__attribute__((used)) void radio_closed(radio_ep *ep, u32 ch0)
{
    radio_state *r = radio_get();
    u32 ch = ch0 & 0xff;                       /* upper bits are not guaranteed */
    ((void (*)(radio_ep *, u32))(r->lib + LIB_EP_CLOSED))(ep, ch0);
    {
        RADIO_T(r);
        RADIO_LOG(r, f_rclose, s_, ms_, ch);
    }
    EV('q', 0, ch, 0, 0);
}

/* Buffer layout as in nav_route: sp = shared_ptr<IoBuffer>* {ctrl, IoBuffer*},
 * IoBuffer {data, ?, start, end}, payload after the 2 type bytes. */
__attribute__((used)) int radio_route(radio_ep *ep, unsigned char ch, unsigned short type, const u32 *sp)
{
    radio_state *r = radio_get();
    char hex[2 * RADIO_HEX_MAX + 1];
    const u32 *b = sp ? (const u32 *)sp[1] : 0;
    const unsigned char *p = 0;
    u32 len = 0, i, k;
    (void)ep; (void)ch;
    if (b && b[3] >= b[2] + 2) {
        p = (const unsigned char *)(b[0] + b[2] + 2);
        len = b[3] - b[2] - 2;
    }
    k = len < RADIO_HEX_MAX ? len : RADIO_HEX_MAX;
    for (i = 0; i < k; ++i) {
        hex[2 * i] = hexdig[p[i] >> 4];
        hex[2 * i + 1] = hexdig[p[i] & 15];
    }
    hex[2 * k] = 0;
    {
        RADIO_T(r);
        RADIO_LOG(r, f_rmsg, s_, ms_, (u32)type, len, hex);
    }
    EV('q', type, len, 0, 0);
    return 0;
}

static void radio_gal(const struct cfg *c0, void *gal)
{
    struct cfg *c = (struct cfg *)c0;
    radio_state *r = radio_get();
    const u32 *ov;
    radio_ep *ep;
    u32 lib, i, id;
    int ok = 0, step = 0;
    if (!c->num[K_RADIO]) return;
    if (!r) {
        qnx_timespec ts;
        r = (radio_state *)OEM_NEW(sizeof(radio_state));
        if (!r) return;
        for (i = 0; i < sizeof(radio_state); ++i) ((char *)r)[i] = 0;
        if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) r->sec0 = ts.sec;
        r->fd = log_open(0, radio_default_log);
        if (r->fd < 0) return;                 /* no log, no announcement */
        oem_write(r->fd, radio_head, sizeof radio_head - 1);
        r->refcount = 0x10000000;              /* never reaches 0 */
        for (i = 0; i < RADIO_CB_SLOTS; ++i) r->cb_vt[i] = (u32)radio_cb_stub;
        r->callback_vt = r->cb_vt;
        /* FM, ITU region 1 (Europe), 87.5..108.0 MHz in kHz, 100 kHz steps, RDS */
        r->range[0] = 87500; r->range[1] = 108000;
        r->spacings[0] = 100;
        r->props[0].radio_id = 1;
        r->props[0].type = 1;                  /* FM_RADIO */
        r->props[0].range_b = r->range; r->props[0].range_e = r->props[0].range_c = r->range + 2;
        r->props[0].sp_b = r->spacings; r->props[0].sp_e = r->props[0].sp_c = r->spacings + 1;
        r->props[0].spacing = 100;
        r->props[0].bg_tuner = -1;
        r->props[0].region = 1;                /* RADIO_REGION_ITU_1 */
        r->props[0].rds = 1;                   /* RDS */
        r->props[0].af_switch = -1; r->props[0].ta = -1; r->props[0].traffic = -1;
        r->props[0].loopback = -1; r->props[0].mute = -1; r->props[0].presets = -1;
        c->radio = r;
    }
    if (r->gal == gal) return;                 /* once per GalReceiver */
    lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    ov = (const u32 *)(lib + LIB_RADIO_VTABLE);
    {
        RADIO_T(r);
        RADIO_LOG(r, f_rbegin, s_, ms_, lib, (u32)gal);
        if (!*(volatile u32 *)GOT_BT_VTABLE) step = 1;
        else if (ov[VT_OPENED] != lib + LIB_RADIO_OPENED) step = 2;
        else if (ov[VT_ROUTE] != lib + LIB_RADIO_ROUTE) step = 3;
        else if (ov[VT_DISC] != lib + LIB_RADIO_DISC) step = 4;
        else if (!ep_slot_ok(ov[VT_CLOSED], lib + LIB_EP_CLOSED, AA_EP_CLOSED)) step = 5;
        else if (*(volatile u32 *)(lib + LIB_RADIO_DISC) != 0xe92d4ff0u) step = 6;
        if (step) {
            RADIO_LOG(r, f_rerr, s_, ms_, step, step > 1 ? ov[step == 2 ? VT_OPENED : step == 3 ? VT_ROUTE : step == 4 ? VT_DISC : VT_CLOSED] : 0);
            return;
        }
    }
    ep = (radio_ep *)OEM_NEW(sizeof(radio_ep));
    if (!ep) return;
    r->lib = lib;
    for (i = 0; i < VT_WORDS; ++i) r->vt[i] = ov[i];
    r->vt[VT_OPENED] = (u32)radio_opened;
    r->vt[VT_CLOSED] = (u32)radio_closed;
    r->vt[VT_ROUTE] = (u32)radio_route;
    for (i = 0; i < sizeof(radio_ep); ++i) ((char *)ep)[i] = 0;
    ep->vt = r->vt + 2;                        /* address point */
    ep->router = gal;
    ep->p_b = r->props; ep->p_e = ep->p_c = r->props + 1;
    ep->refcount = &r->refcount;
    ep->callback = &r->callback_vt;
    for (id = NAV_FIRST_ID; id <= NAV_LAST_ID && !ok; ++id) {
        ep->id = id;
        ok = OEM_REGISTER(gal, ep) != 0;
    }
    {
        RADIO_T(r);
        RADIO_LOG(r, f_rreg, s_, ms_, ok ? ep->id : 0, ok);
    }
    if (ok) r->gal = gal;
}
#endif

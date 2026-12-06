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

#define LIB_MR_QOUT 0x7f5d8u        /* MessageRouter::queueOutgoing(u8 ch, void *buf, u32 len), copies the buffer */
#define LIB_MR_QOUT_W 0xe52de004u
#define RADIO_MAX_ST 24
#define RADIO_NAME 20
#define RADIO_LO 87500u
#define RADIO_HI 108000u
typedef struct { u32 khz; char name[RADIO_NAME]; } radio_st;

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
    /* RC34 stage 2 */
    radio_ep *ep;
    u32 cur, reqn;
    int enabled, muted, nst;
    radio_st st[RADIO_MAX_ST];
    u8 tx[2048];
} radio_state;

static const char radio_default_log[] = "radio.log";
static const char radio_head[] =
    "# aa-radio v2 (RC34): s.ms B start | R service id | O/C channel open/close | M phone message (type, len, payload hex) | S station list | Q request | A answer sent\n";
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

/* ---------------- RC34 stage 2 (radio=2): answer the phone ----------------
 * Device log 2026-12-01 (Pixel 8 Pro, phone reports 6.1): the phone opens the
 * radio channel and then sends nothing. The library's own onChannelOpened
 * would send RadioStateNotification (0x8019) at that point, so the phone
 * waits for it. Stage 2 writes the radio API v1 messages itself (protobuf by
 * hand, field numbers aa6-protos) and sends them with
 * MessageRouter::queueOutgoing, exactly like RadioEndpoint::send*Response
 * (router [ep+8], channel [ep+5], only while open [ep+4]).
 * Station list: /ramdisk/sdmods/aa_radio.list (future HMI bridge), else
 * <card>/mods/config/radio.txt (RC46, new card layout), else the old
 * <card>/mods/aa/radio.txt, lines "<kHz or MHz> <name>". Every tune/step/seek
 * also goes to /ramdisk/sdmods/aa_radio.req ("<n> tune <kHz>") for the VW
 * tuner bridge. Log: "A type=.. len=.. khz=.." per answer, "Q ..." per request. */
static const char radio_list_ram[] = "/ramdisk/sdmods/aa_radio.list";
static const char radio_card_file[] = "/ramdisk/sdmods/card";
static const char radio_list_card[] = "/mods/config/radio.txt";
static const char radio_list_old[] = "/mods/aa/radio.txt";
static const char radio_req_file[] = "/ramdisk/sdmods/aa_radio.req";
static const char f_rans[] = "%u.%03u A type=%x len=%u khz=%u\n";
static const char f_rq[] = "%u.%03u Q %s id=%u a=%u b=%u -> khz=%u\n";
static const char f_rlist[] = "%u.%03u S stations=%d from=%s cur=%u\n";
static const char f_rreq[] = "%u %s %u\n";
static const char s_rtune[] = "tune", s_rstep[] = "step", s_rseek[] = "seek", s_rscan[] = "scan", s_rsel[] = "select",
    s_rlistq[] = "programlist", s_rcancel[] = "cancel", s_rspace[] = "spacing", s_rmute[] = "mute", s_rtraffic[] = "traffic",
    s_rsrc[] = "source", s_rnone[] = "-";

static void radio_parse(radio_state *r, const char *b, int n)
{
    int i = 0;
    r->nst = 0;
    while (i < n && r->nst < RADIO_MAX_ST) {
        u32 v = 0, frac = 0, digits = 0, fd = 0;
        int k = 0;
        while (i < n && (b[i] == ' ' || b[i] == '\t' || b[i] == '\r')) ++i;
        while (i < n && b[i] >= '0' && b[i] <= '9' && digits < 7) { v = v * 10 + (u32)(b[i] - '0'); ++i; ++digits; }
        if (i < n && (b[i] == '.' || b[i] == ',')) {
            ++i;
            while (i < n && b[i] >= '0' && b[i] <= '9') { if (fd < 3) { frac = frac * 10 + (u32)(b[i] - '0'); ++fd; } ++i; }
        }
        if (digits && v < 1000) {                       /* MHz with decimals */
            while (fd < 3) { frac *= 10; ++fd; }
            v = v * 1000 + frac;
        }
        if (digits && v >= RADIO_LO && v <= RADIO_HI) {
            radio_st *s = &r->st[r->nst++];
            s->khz = v;
            while (i < n && (b[i] == ' ' || b[i] == '\t')) ++i;
            while (i < n && b[i] != '\n' && b[i] != '\r') { if (k < RADIO_NAME - 1) s->name[k++] = b[i]; ++i; }
            while (k > 0 && s->name[k - 1] == ' ') --k;
            s->name[k] = 0;
        }
        while (i < n && b[i] != '\n') ++i;
        if (i < n) ++i;
    }
}

static void radio_load(radio_state *r)
{
    char path[64], *b = (char *)r->tx;                 /* tx is free here: nothing is being sent */
    const char *from = radio_list_ram;
    int fd = OEM_OPEN(radio_list_ram, 0), n = 0, k;
    if (fd < 0) {
        int cf = OEM_OPEN(radio_card_file, 0);
        from = radio_list_card;
        if (cf >= 0) {
            n = OEM_READ(cf, path, 16);
            OEM_CLOSE(cf);
            if (n < 0) n = 0;
            while (n > 0 && (path[n - 1] == '\n' || path[n - 1] == '\r' || path[n - 1] == ' ')) --n;
            for (k = 0; radio_list_card[k]; ++k) path[n + k] = radio_list_card[k];
            path[n + k] = 0;
            fd = OEM_OPEN(path, 0);
            if (fd < 0) {                              /* RC46: card with the old layout */
                from = radio_list_old;
                for (k = 0; radio_list_old[k]; ++k) path[n + k] = radio_list_old[k];
                path[n + k] = 0;
                fd = OEM_OPEN(path, 0);
            }
        }
    }
    n = 0;
    if (fd >= 0) {
        while (n < (int)sizeof r->tx - 1 && (k = OEM_READ(fd, b + n, (u32)((int)sizeof r->tx - 1 - n))) > 0) n += k;
        OEM_CLOSE(fd);
        radio_parse(r, b, n);
    } else {
        from = s_rnone;
        r->nst = 0;
    }
    if (r->cur < RADIO_LO || r->cur > RADIO_HI) r->cur = r->nst ? r->st[0].khz : RADIO_LO;
    {
        RADIO_T(r);
        RADIO_LOG(r, f_rlist, s_, ms_, r->nst, from, r->cur);
    }
}

static const char *radio_name(radio_state *r, u32 khz)
{
    int i;
    for (i = 0; i < r->nst; ++i) if (r->st[i].khz == khz) return r->st[i].name;
    return 0;
}

/* RadioStationInfo {1 type FM, 2 channel kHz, 4 meta {3 rds {4 program_service_name}}} */
static u8 *radio_station(u8 *d, u32 khz, const char *name)
{
    u8 rds[RADIO_NAME + 4], md[RADIO_NAME + 8], *q;
    u32 n = 0;
    d = pb_var_field(d, 1, 1);
    d = pb_var_field(d, 2, khz);
    if (name) while (name[n]) ++n;
    if (n) {
        q = pb_len_field(rds, 4, (const u8 *)name, n);
        q = pb_len_field(md, 3, rds, (u32)(q - rds));
        d = pb_len_field(d, 4, md, (u32)(q - md));
    }
    return d;
}

static u8 *radio_station_field(u8 *d, u32 num, u32 khz, const char *name)
{
    u8 st[RADIO_NAME + 24], *e = radio_station(st, khz, name);
    return pb_len_field(d, num, st, (u32)(e - st));
}

static u8 *radio_stations(radio_state *r, u8 *d, u32 num)
{
    int i;
    for (i = 0; i < r->nst; ++i) d = radio_station_field(d, num, r->st[i].khz, r->st[i].name);
    return d;
}

/* body starts at r->tx + 2 and ends at e */
static void radio_send(radio_state *r, radio_ep *ep, u32 type, u8 *e)
{
    u32 len = (u32)(e - r->tx);
    r->tx[0] = (u8)(type >> 8);
    r->tx[1] = (u8)type;
    if (ep->open) ((int (*)(void *, u32, void *, u32))(r->lib + LIB_MR_QOUT))(ep->router, ep->channel, r->tx, len);
    {
        RADIO_T(r);
        RADIO_LOG(r, f_rans, s_, ms_, type, ep->open ? len - 2 : 0, r->cur);
    }
}

static void radio_req(radio_state *r, const char *what, u32 v)
{
    char b[48];
    int fd = OEM_OPEN(radio_req_file, 0x1 | 0x100 | 0x200, 0644), n;
    if (fd < 0) return;
    n = oem_snprintf(b, sizeof b, f_rreq, ++r->reqn, what, v);
    if (n > 0) oem_write(fd, b, (u32)n);
    OEM_CLOSE(fd);
}

static void radio_state_msg(radio_state *r, radio_ep *ep)
{
    u8 *d = r->tx + 2;
    d = pb_var_field(d, 1, (u32)r->enabled);
    d = pb_var_field(d, 2, (u32)r->muted);
    d = pb_var_field(d, 3, 1);
    d = radio_station_field(d, 4, r->cur, radio_name(r, r->cur));
    d = radio_stations(r, d, 5);
    radio_send(r, ep, 0x8019, d);
}

static void radio_info_msg(radio_state *r, radio_ep *ep, u32 id)
{
    u8 *d = pb_var_field(r->tx + 2, 1, id);
    d = radio_station_field(d, 2, r->cur, radio_name(r, r->cur));
    radio_send(r, ep, 0x8012, d);
}

/* {1 status 0, 2 radio_id [, f3 v3]} */
static void radio_resp(radio_state *r, radio_ep *ep, u32 type, u32 id, u32 f3, u32 v3)
{
    u8 *d = pb_var_field(r->tx + 2, 1, 0);
    d = pb_var_field(d, 2, id);
    if (f3) d = pb_var_field(d, f3, v3);
    radio_send(r, ep, type, d);
}

static void radio_seek(radio_state *r, int up)
{
    u32 best = 0, wrap = 0;
    int i;
    for (i = 0; i < r->nst; ++i) {
        u32 k = r->st[i].khz;
        if (up) {
            if (k > r->cur && (!best || k < best)) best = k;
            if (!wrap || k < wrap) wrap = k;
        } else {
            if (k < r->cur && k > best) best = k;
            if (k > wrap) wrap = k;
        }
    }
    if (best) r->cur = best;
    else if (wrap) r->cur = wrap;
    else r->cur = up ? (r->cur + 100 > RADIO_HI ? RADIO_LO : r->cur + 100) : (r->cur < RADIO_LO + 100 ? RADIO_HI : r->cur - 100);
}

/* 1 = answered */
static void radio_answer(radio_state *r, radio_ep *ep, u32 type, const u8 *p, u32 len)
{
    const u8 *e = p + len;
    pb_field f;
    u32 k, v[5], id;
    const char *what = 0;
    v[0] = v[1] = v[2] = v[3] = v[4] = 0;
    while (p && p < e && (k = pb_next(p, e, &f))) {
        if (f.wt == 0 && f.num < 5) v[f.num] = f.val;
        p += k;
    }
    id = v[1] ? v[1] : 1;
    switch (type) {
    case 0x8002: what = s_rsel; break;
    case 0x8003: what = s_rstep;
        r->cur = v[2] ? (r->cur + 100 > RADIO_HI ? RADIO_LO : r->cur + 100) : (r->cur < RADIO_LO + 100 ? RADIO_HI : r->cur - 100);
        break;
    case 0x8005: what = s_rseek; radio_seek(r, (int)v[2]); break;
    case 0x8007: what = s_rscan; break;
    case 0x8009: what = s_rtune; if (v[2] >= RADIO_LO && v[2] <= RADIO_HI) r->cur = v[2]; break;
    case 0x800b: what = s_rlistq; break;
    case 0x800e: what = s_rcancel; break;
    case 0x8010: what = s_rspace; break;
    case 0x8013: what = s_rmute; r->muted = v[2] != 0; break;
    case 0x8015: what = s_rtraffic; break;
    case 0x8017: what = s_rsrc; r->enabled = 1; break;
    default: return;
    }
    {
        RADIO_T(r);
        RADIO_LOG(r, f_rq, s_, ms_, what, v[1], v[2], v[3], r->cur);
    }
    switch (type) {
    case 0x8002: {
        u8 *d = pb_var_field(r->tx + 2, 1, 0);
        d = pb_var_field(d, 2, id);
        d = radio_station_field(d, 3, r->cur, radio_name(r, r->cur));
        radio_send(r, ep, 0x8001, d);
        break;
    }
    case 0x8003: case 0x8005: case 0x8009:
        radio_req(r, s_rtune, r->cur);
        radio_resp(r, ep, type + 1, id, 0, 0);
        radio_info_msg(r, ep, id);
        break;
    case 0x8007: radio_resp(r, ep, 0x8008, id, 3, 0); break;
    case 0x800b: {
        u8 *d = pb_var_field(r->tx + 2, 1, 0);
        d = pb_var_field(d, 2, id);
        d = pb_var_field(d, 3, 1);
        d = radio_stations(r, d, 4);
        radio_send(r, ep, 0x800c, d);
        break;
    }
    case 0x800e: radio_resp(r, ep, 0x800f, id, 0, 0); break;
    case 0x8010: radio_resp(r, ep, 0x8011, id, 3, 100); break;
    case 0x8013: radio_req(r, s_rmute, (u32)r->muted); radio_resp(r, ep, 0x8014, id, 3, (u32)r->muted); break;
    case 0x8015: radio_resp(r, ep, 0x8016, id, 0, 0); break;
    case 0x8017: {
        u8 *d = pb_var_field(r->tx + 2, 1, 0);
        d = pb_var_field(d, 2, 1);
        radio_req(r, s_rsrc, 1);
        radio_send(r, ep, 0x8018, d);
        break;
    }
    }
}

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
    if (cfg_get()->num[K_RADIO] == 2 && *(volatile u32 *)(r->lib + LIB_MR_QOUT) == LIB_MR_QOUT_W) {   /* RC34 */
        radio_load(r);
        radio_state_msg(r, ep);
    }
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
    (void)ch;
    if (b && b[0] && b[3] >= b[2] + 2) {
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
    if (cfg_get()->num[K_RADIO] == 2 && ep && *(volatile u32 *)(r->lib + LIB_MR_QOUT) == LIB_MR_QOUT_W)
        radio_answer(r, ep, type, p, len);              /* RC34 */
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
        r->enabled = 1;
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

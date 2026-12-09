/* RC31-AA6: Android-Auto-6.x-Funktionen als eigene Module (Daniel 2026-12-01).
 * The VW library speaks GAL 1.3; the phone only enables a 6.x feature when the
 * head unit announces it. Every feature here is a separate switch in aa.cfg
 * and logs to <card>/mods/log/aa6.log (aa6_log=). Field numbers:
 * /mnt/project-files/aa6-protos/FIELDS.md (protocol thread, PR #43).
 *
 *  touch=1   Touch abbrechen. GOT InputSource::reportTouch (0x1761b0) and
 *            VideoSink::setVideoFocus (0x17635c) are watched. When AA loses
 *            the screen (focus != PROJECTED) while a finger is down, the last
 *            pointers go out once more with PointerAction 3 (CANCEL), so the
 *            phone never keeps a hanging touch. touch=2 sends UP (1) instead.
 *            touch_to=<ms>: also cancel when a finger is down and no touch
 *            event came for that long (watchdog thread, 100 ms tick).
 *  ui=1      Bildraender / sichere Flaeche. Every VideoConfiguration in the
 *            service discovery response gets field 11 AdditionalVideoConfig:
 *            4 ui_theme (ui_theme=0 auto/1 hell/2 dunkel), 5 hidden_ui_elements
 *            (ui_hide bit 1 clock, 2 battery, 4 signal), 7 margin_configs
 *            {1 insets {1 left, 2 top, 3 right, 4 bottom}} from ui_l/ui_t/
 *            ui_r/ui_b in pixels. ui_hide bit 1 also sets SDR field 12
 *            hide_projected_clock for older phones.
 *  myou=2|3  Material You: MediaSinkService field 9 color_scheme_support
 *            (2 MATERIAL_YOU_V2, 3 MATERIAL_YOU_V3) on the video sink.
 *  guid48=1  Navi-Ansagen in 48 kHz: the guidance sink (stream type 1) is
 *            built with 48000/16/1 instead of 16000/16/1 (ctor call 0x11e8c4,
 *            same rate goes to the VW PCM output via sink +0x2c).
 *  bye=1     Akkustand + sauberes Trennen: control type 23 (BatteryStatus,
 *            phone -> HU) is decoded to "B level=.." and written to
 *            /ramdisk/sdmods/aa_battery; other control types the 1.3 lib does
 *            not know are logged raw ("U"). On EV_SYSTEM_SHUTDOWN (0x165,
 *            Server::onMessage logged it as "not processed") the HU sends
 *            ByeByeRequest reason 7 POWER_DOWN.
 *
 * SDR safety net: the SDR rewrite marks /ramdisk/sdmods/aa6_sdr. The first
 * ChannelOpenResponse the HU sends afterwards clears it. Two rewritten SDRs
 * without any opened channel = the phone did not accept them: from then on the
 * original SDR goes out until the next radio start ("E sdr fallback").
 * All ARM code, no new imports. */
#ifndef PIPE_HOST_TEST
#define SIX_GOT_TOUCH   0x1761b0u
#define SIX_GOT_VFOCUS  0x17635cu
#define SIX_PLT0        0x1047ecu
#define LIB_SIX_TOUCH   0x78ae0u     /* InputSource::reportTouch */
#define LIB_SIX_TOUCH_W 0xe92d41f0u
#define LIB_SIX_VFOCUS  0x8db50u     /* VideoSink::setVideoFocus */
#define LIB_SIX_VFOCUS_W 0xe92d40f0u
#define LIB_SIX_KEY     0x7900cu     /* InputSource::reportKey(u64 ts, u32 keycode, bool down, u32 meta) */
#define LIB_SIX_KEY_W0  0xe52de004u
#define LIB_SIX_KEY_W1  0xe24dd014u
#define SIX_KEY_NAV     65538u       /* KEYCODE_NAVIGATION, in VW's keycodes_supported */
#define LIB_SIX_QOUT    0x7f5d8u     /* MessageRouter::queueOutgoing(u8, void*, u32) */
#define LIB_SIX_QOUT_W  0xe52de004u
#define LIB_SIX_QOUTU   0x7f758u     /* RC59: MessageRouter::queueOutgoingUnencrypted(u8, void*, u32), same prologue word as LIB_SIX_QOUT */
#define LIB_SIX_QOUT_GOT 0x11b3ccu   /* lib JUMP_SLOT used by sendServiceDiscoveryResponse etc. */
#define LIB_SIX_CMQ     0x73d90u     /* ChannelManager::queueOutgoing(int, bool, void*, u32) */
#define LIB_SIX_CMQ_W   0xe52de004u
#define LIB_SIX_CMQ_GOT 0x11b64cu    /* lib JUMP_SLOT used by MessageRouter::sendChannelOpenResp (0x7f97c) */
#define LIB_SIX_BYE     0x75460u     /* Controller::sendByeByeRequest(ByeByeReason) */
#define LIB_SIX_BYE_W   0xe92d4070u
#define LIB_SIX_CTL_VPTR 0x116fc0u   /* vtable for Controller + 8 */
#define LIB_SIX_CTL_ROUTE 0x762a8u   /* Controller::routeMessage */
#define SIX_GAL_CTL     0xd20u       /* GalReceiver + 0xd20 = Controller (AA 0x1349c8) */
#define SIX_CTL_WORDS   10           /* offset, typeinfo, 8 slots */
#define SIX_CTL_ROUTE_SLOT 7         /* word index in the copy (vptr slot 5) */
#define OEM_GUID_CTOR   0x12196cu    /* guidance sink ctor, called at 0x11e8c4 */
#define OEM_FRONTEND    0x104b78u    /* DTS_Client_Get_Frontend (PLT) */
#endif

#define SIX_PTRS 10
#define CAR_SENSORS ((1u << 7) | (1u << 6) | (1u << 11) | (1u << 17))   /* RC41, see car.c */
#define SIX_SDR37(c) ((c)->num[K_VRMEDIA] || (c)->num[K_PING] || (c)->num[K_FUEL] || (c)->num[K_PGPS] || (c)->num[K_COMPASS] || (c)->num[K_CAR] || (c)->str[S_CAR_NAME])
#define SIX_VS_WORDS 32       /* VideoSink vtable has 18 words; copy with room */
#define SIX_VS_ROUTE 7
#define SIX_MR_QOUT 0x7f5d8u   /* MessageRouter::queueOutgoing(u8 ch, void *buf, u32 len) */
#define SIX_MR_QOUT_W 0xe52de004u
#define LIB_SIX_VS_VPTR 0x117358u   /* vtable for VideoSink + 8 */
#define SIX_BUF 4096

typedef unsigned char u8;
typedef int (*six_touch_fn)(void *, unsigned long long, int, const u32 *, const u32 *, const u32 *, int, int);
typedef int (*six_vfocus_fn)(void *, int, int);
typedef int (*six_key_fn)(void *, unsigned long long, u32, int, u32);
typedef int (*six_qout_fn)(void *, u32, const void *, u32);
typedef int (*six_bye_fn)(void *, int);
typedef int (*six_cmq_fn)(void *, int, int, const void *, u32);
typedef int (*six_route_fn)(void *, u32, u32, const void *);
typedef void *(*six_ctor_fn)(void *, void *, int, int, int, int, int, int);

/* RC42 link.c */
#define LINK_TYPE 0x4d32u   /* "M2": control channel message of the phone app link, injected by the aa-proxy-rs hook */
#define LINK_MAX 200
#define LINK_BIN  0x4d34u   /* RC43: binary request of the app (file access), same path */
#define LINK_REPLY 0x4d33u  /* RC43: answer of the radio, read by the hook on the way to the phone */
#define LINK_OUT 4096       /* RC43: largest answer payload */

typedef struct {
    int fd;
    u32 sec0;
    u32 lib;
    /* touch */
    six_touch_fn touch;
    six_vfocus_fn vfocus;
    six_key_fn key;         /* RC38 nav_back, 0 = off */
    int key_mode;           /* 1 = only while the phone is guiding, 2 = always */
    void *input;
    volatile int down;
    int n, focus;
    u32 ids[SIX_PTRS], xs[SIX_PTRS], ys[SIX_PTRS];
    u32 last_ms;
    int touch_to;
    u32 tid;
    /* sdr / control */
    six_qout_fn qout;
    six_cmq_fn cmq;
    six_bye_fn bye;
    six_route_fn route;
    void *ctl;
    u32 ctl_vt[SIX_CTL_WORDS];
    u32 ctl_n;                /* RC57: re-wraps of the Controller (sessions 2+) */
    volatile int sdr_pending, sdr_marked, sdr_ok, sdr_off;
    int batt;
    /* RC35: video sink (service 1) route wrapper */
    six_route_fn vroute;
    u32 vs_vt[SIX_VS_WORDS];
    u32 huui_ms;
    int huui_wait, huui_off, huui_n;
    /* RC42 link.c: messages of the phone app (control channel type LINK_TYPE) */
    int link_open, link_fd;
    u32 link_n, link_rep, link_len;
    char link_last[LINK_MAX];
    /* RC43: binary requests (link.c) */
    void *router;             /* MessageRouter seen by six_qout, used for answers */
    int link_wfd;             /* file open for writing, valid while link_wopen */
    u32 link_wpos, link_wopen, link_bn;
    u8 link_out[LINK_OUT + 8];
    u8 buf[SIX_BUF];          /* rewritten SDR (control channel, one at a time) */
    u8 tmp[4][2048];
    /* RC39: messages sent once per session after the phone accepted the list */
    volatile int post;        /* bit 0 CallAvailabilityStatus, bit 1 ServiceDiscoveryUpdate, bit 2 UpdateUiConfigRequest */
    u32 vch;                  /* video channel as seen by six_vroute, 0 = not yet */
    u32 sens_n;
    u8 sens[1100];            /* the sensor Service as sent in the list */          /* nested scratch: service, media sink, AVC, video config */
    /* RC59 link.c: answers in clear text (aa-proxy-rs plain_link, passthrough without MITM) */
    u32 link_plain;           /* 1 after "plain=1" in this session: answers via queueOutgoingUnencrypted */
    u32 link_pn;              /* clear text answers sent (log) */
    /* RC61 vkeep: the radio menu hides the AA window, the phone keeps streaming (aa-video-menuwechsel.md) */
    int vk_sec;               /* 0 = OEM (NATIVE goes to the phone at once) */
    volatile int vk_st;       /* VK_SHOWN, VK_HIDDEN (phone still PROJECTED), VK_SENDING, VK_NATIVE (timeout sent NATIVE) */
    volatile u32 vk_ms;       /* six_now_ms when hidden */
    void *vk_self;            /* VideoSink of the hide call (same session) */
    int vk_unsol;
} six_state;

static const char six_default_log[] = "aa6.log";
static const char six_mark[] = "/ramdisk/sdmods/aa6_sdr";
static const char six_batt_file[] = "/ramdisk/sdmods/aa_battery";
static const char six_head[] =
    "# aa6 v4 (RC37): s.ms T touch D/U/C | F video focus | S sdr | B phone battery | U unknown control msg | X shutdown/byebye | P message sent once per session (call_avail, sdu, ui_upd) | K navigation key after the radio gave the screen back (nav_back) | V video sink hook | H phone HU-UI config request 0x8011 (hex) | E error\n";
static const char f_6cfg[] = "# cfg touch=%d touch_to=%d ui=%d l=%d t=%d r=%d b=%d theme=%d hide=%d myou=%d guid48=%d bye=%d guid_rate=%d\n";
static const char f_6cfg2[] = "# cfg37 vr_media=%d ping_to=%d fuel=%d car_name=%s\n";
static const char f_6cfg3[] = "# cfg38 phone_gps=%d nav_back=%d\n# cfg39 compass=%d call_avail=%d sdu=%d ui_upd=%d car=%d\n";
static const char f_6sens[] = "%u.%03u S sensors dropped=%d kept=%d\n";
static const char s_none[] = "-";
static const char f_6begin[] = "%u.%03u I lib=%x hooks=%x\n";
static const char f_6err[] = "%u.%03u E %s %x\n";
static const char f_6touch[] = "%u.%03u T %c n=%d x=%u y=%u\n";
static const char f_6cancel[] = "%u.%03u T C why=%s act=%d n=%d x=%u y=%u\n";
static const char f_6focus[] = "%u.%03u F mode=%d unsol=%d down=%d\n";
static const char f_6post[] = "%u.%03u P sent %s ch=%u len=%u\n";
static const char s_p_call[] = "CallAvailabilityStatus(24) available=1";
static const char s_p_sdu[] = "ServiceDiscoveryUpdate(26) sensor service";
static const char s_p_ui[] = "UpdateUiConfigRequest(0x8009)";
static const char f_6uirep[] = "%u.%03u P phone answered UpdateUiConfigReply(0x800a) len=%u hex=%s\n";
static const char f_6vk[] = "%u.%03u K vkeep %s st=%d ms=%u\n";   /* RC61: hide, show, timeout (NATIVE sent), native (shown after the timeout) */
static const char f_6vp[] = "%u.%03u P %s sess=%d st=%d\n";        /* RC61: playback start, ready (decoder+window up), stop, down */
static const char s_vk_hide[] = "hide", s_vk_show[] = "show", s_vk_to[] = "timeout", s_vk_nat[] = "native";
static const char s_vp_start[] = "start", s_vp_ready[] = "ready", s_vp_stop[] = "stop", s_vp_down[] = "down";
static const char f_6cfg61[] = "# cfg61 vkeep=%d\n";
static const char f_6navskip[] = "%u.%03u K no nav key after focus %d -> 1: no active guidance\n";
static const char f_6navkey[] = "%u.%03u K nav key sent after focus %d -> 1 rc=%d\n";
static const char f_6sdr[] = "%u.%03u S sdr in=%u out=%u video=%d vc=%d myou=%d clock=%d try=%d\n";
static const char f_6rb[] = "%u.%03u S sdr radio_v2_bands=%d\n";   /* RC51 */
static const char f_6strip[] = "%u.%03u S sdr fallback in=%u out=%u removed_services=%d\n";
static const char f_6hex[] = "%u.%03u S hex %u %s\n";
static const char f_6ok[] = "%u.%03u S channel open ch=%u -> sdr accepted\n";
static const char f_6batt[] = "%u.%03u B level=%d time_s=%d critical=%d\n";
static const char f_6unk[] = "%u.%03u U type=%u len=%u hex=%s\n";
static const char f_6bye[] = "%u.%03u X EV_SYSTEM_SHUTDOWN byebye=%d ctl=%x session=%d\n";
static const char f_6ctl[] = "%u.%03u R ctl rewrap n=%u gal=%x ctl=%x\n";   /* RC57 */
static const char f_6ctlx[] = "%u.%03u E ctl vptr=%x (expected %x), control wrapper off this session\n";
static const char f_6vs[] = "%u.%03u V video sink obj=%x vptr=%x route=%x huui=%d\n";
static const char f_6hu[] = "%u.%03u H ch=%u type=%x len=%u reply=%d\n";
static const char f_6huhex[] = "%u.%03u H hex %u %s\n";
static const char f_6huok[] = "%u.%03u H reply survived %u ms -> kept\n";
static const char six_hu_mark[] = "/ramdisk/sdmods/aa6_huui";
static const char f_6battf[] = "%d %d %d\n";
static const char six_hexd[] = "0123456789abcdef";
static const char s_e_sdr[] = "sdr fallback (2 rewritten SDRs without channel open), original SDR from now on";
static const char s_e_big[] = "sdr too large or malformed, sent unchanged";
static const char s_e_hook[] = "hook not set, step";
static const char s_why_focus[] = "focus";
static const char s_why_timeout[] = "timeout";

static six_state *six_get(void) { return (six_state *)cfg_state.six; }
/* RC36 protocol trace (trace.c) */
static void tr_note_buf(int dir, u32 ch, const void *buf, u32 len);
static void tr_note_io(int dir, u32 ch, u32 type, const void *spp);
/* RC42 phone app link (link.c) */
static void link_msg(six_state *s, const u8 *p, u32 n);
static void link_bin(six_state *s, void *self, const u8 *p, u32 n);

static void six_time(six_state *s, u32 *sec, u32 *ms)
{
    qnx_timespec ts;
    *sec = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *sec = ts.sec - s->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

static u32 six_now_ms(six_state *s)
{
    u32 sec, ms;
    six_time(s, &sec, &ms);
    return sec * 1000u + ms;
}

/* same clock and unit as the AA timestamp function 0x12b3d0 (monotonic ns) */
static unsigned long long six_now_ns(void)
{
    qnx_timespec ts;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (unsigned long long)(u32)ts.sec * 1000000000u + (u32)ts.nsec;
}

static void six_putl(six_state *s, const char *ln, int len, u32 cap)
{
    if (s && len > 0 && s->fd >= 0) oem_write(s->fd, ln, len < (int)cap ? (u32)len : cap - 1);
}
#define SIX_LOG(s, ...) do { char ln_[256]; six_putl(s, ln_, oem_snprintf(ln_, sizeof ln_, __VA_ARGS__), sizeof ln_); } while (0)
#define SIX_T(s) u32 s_, ms_; six_time(s, &s_, &ms_)

static void six_hex(char *d, const u8 *p, u32 n, u32 max)
{
    u32 i;
    if (n > max) n = max;
    for (i = 0; i < n; ++i) { d[2 * i] = six_hexd[p[i] >> 4]; d[2 * i + 1] = six_hexd[p[i] & 15]; }
    d[2 * n] = 0;
}

/* ---------------- protobuf helpers (wire format only) ---------------- */

/* bytes used, 0 = malformed */
static u32 pb_get(const u8 *p, const u8 *e, u32 *v)
{
    u32 r = 0, i;
    for (i = 0; i < 5 && p + i < e; ++i) {
        r |= (u32)(p[i] & 0x7f) << (7 * i);
        if (!(p[i] & 0x80)) { *v = r; return i + 1; }
    }
    return 0;
}

static u8 *pb_put(u8 *d, u32 v)
{
    while (v >= 0x80) { *d++ = (u8)(v | 0x80); v >>= 7; }
    *d++ = (u8)v;
    return d;
}

/* One field at p: tag, header length, value (varint) or payload (len). 0 = malformed. */
typedef struct { u32 num, wt, hdr, val, len; const u8 *data; } pb_field;

static u32 pb_next(const u8 *p, const u8 *e, pb_field *f)
{
    u32 tag, n = pb_get(p, e, &tag), m;
    if (!n) return 0;
    f->num = tag >> 3;
    f->wt = tag & 7;
    f->data = p + n;
    f->val = f->len = 0;
    switch (f->wt) {
    case 0: m = pb_get(p + n, e, &f->val); if (!m) return 0; f->hdr = n; return n + m;
    case 1: if (p + n + 8 > e) return 0; f->hdr = n; return n + 8;
    case 5: if (p + n + 4 > e) return 0; f->hdr = n; return n + 4;
    case 2:
        m = pb_get(p + n, e, &f->len);
        if (!m || f->len > (u32)(e - (p + n + m))) return 0;
        f->hdr = n + m;
        f->data = p + n + m;
        return n + m + f->len;
    default: return 0;
    }
}

static u8 *pb_copy(u8 *d, const u8 *s, u32 n)
{
    while (n--) *d++ = *s++;
    return d;
}

static u8 *pb_len_field(u8 *d, u32 num, const u8 *s, u32 n)
{
    d = pb_put(d, (num << 3) | 2);
    d = pb_put(d, n);
    return pb_copy(d, s, n);
}

static u8 *pb_var_field(u8 *d, u32 num, u32 v)
{
    d = pb_put(d, num << 3);
    return pb_put(d, v);
}

/* AdditionalVideoConfig for one VideoConfiguration; returns end or d when empty. */
static u8 *six_avc(u8 *d, const struct cfg *c)
{
    u8 ins[32], mc[40], *q;
    int k;
    if (c->num[K_UI_THEME]) d = pb_var_field(d, 4, (u32)(c->num[K_UI_THEME] - 1));
    for (k = 0; k < 3; ++k)
        if (c->num[K_UI_HIDE] & (1 << k)) d = pb_var_field(d, 5, (u32)(k + 1));
    if (c->num[K_UI_L] | c->num[K_UI_T] | c->num[K_UI_R] | c->num[K_UI_B]) {
        q = pb_var_field(ins, 1, (u32)c->num[K_UI_L]);
        q = pb_var_field(q, 2, (u32)c->num[K_UI_T]);
        q = pb_var_field(q, 3, (u32)c->num[K_UI_R]);
        q = pb_var_field(q, 4, (u32)c->num[K_UI_B]);
        q = pb_len_field(mc, 1, ins, (u32)(q - ins));
        d = pb_len_field(d, 7, mc, (u32)(q - mc));
    }
    return d;
}

typedef struct { int video, vc, myou, clock, sdrop, skept, radio2; } six_stat;

/* VideoConfiguration: copy, drop an existing field 11, append ours. 0 = error */
static u8 *six_vc(u8 *d, const u8 *p, u32 n, const struct cfg *c, six_state *s)
{
    const u8 *e = p + n;
    u8 *avc = s->tmp[2], *ae;
    pb_field f;
    u32 k;
    if (n > 1024) return 0;                      /* d = tmp[3] (2048) */
    while (p < e) {
        if (!(k = pb_next(p, e, &f))) return 0;
        if (f.num != 11) d = pb_copy(d, p, k);
        p += k;
    }
    ae = six_avc(avc, c);
    if (ae != avc) d = pb_len_field(d, 11, avc, (u32)(ae - avc));
    return d;
}

static u8 *six_ms(u8 *d, const u8 *p, u32 n, const struct cfg *c, six_state *s, six_stat *st)
{
    const u8 *e = p + n;
    u8 *v = s->tmp[3], *ve, *lim = s->tmp[1] + sizeof s->tmp[1] - 16;
    pb_field f;
    u32 k;
    int video = 0;
    while (p < e) {
        if (!(k = pb_next(p, e, &f))) return 0;
        if (d + k + 8 > lim) return 0;
        if (f.num == 4 && f.wt == 2 && c->num[K_UI] && f.len < 400) {
            if (!(ve = six_vc(v, f.data, f.len, c, s))) return 0;
            if (d + (ve - v) + 8 > lim) return 0;
            d = pb_len_field(d, 4, v, (u32)(ve - v));
            ++st->vc;
            video = 1;
        } else {
            if (f.num == 4) video = 1;
            if (f.num == 9 && c->num[K_MYOU] && video) { p += k; continue; }
            d = pb_copy(d, p, k);
        }
        p += k;
    }
    if (video && c->num[K_MYOU]) {
        d = pb_var_field(d, 9, (u32)c->num[K_MYOU]);
        st->myou = 1;
    }
    if (video) st->video = 1;
    return d;
}

/* RC38 phone_gps: copy a SensorSourceService and leave out the sensors the
 * phone would use instead of its own GPS. mode 1: LOCATION (1), GPS_SATELLITE
 * (21) and location_characterization (field 2). mode 2: also GYROSCOPE (20),
 * ACCELEROMETER (19), DEAD_RECKONING (14), COMPASS (2). mode 0: plain copy. */
static u8 *six_sens(u8 *d, const u8 *p, u32 n, int mode, u32 add, six_stat *st)
{
    u32 has = 0, t2;
    const u8 *e = p + n;
    pb_field f, g;
    u32 k, t;
    while (p < e) {
        if (!(k = pb_next(p, e, &f))) return 0;
        if (mode && f.num == 2) { p += k; continue; }
        if (mode && f.num == 1 && f.wt == 2) {
            t = 0;
            if (f.len && pb_next(f.data, f.data + f.len, &g) && g.num == 1 && g.wt == 0) t = g.val;
            if (t < 32) has |= 1u << t;
            if (t == 1 || t == 21 || (mode > 1 && (t == 20 || t == 19 || t == 14 || t == 2))) { ++st->sdrop; p += k; continue; }
            ++st->skept;
        }
        d = pb_copy(d, p, k);
        p += k;
    }
    /* RC39 compass: offer SENSOR_COMPASS (2); gps.c reports the GPS course */
    if (mode >= 2) add &= ~(1u << 2);
    /* RC41 car=1: PARKING_BRAKE (7), FUEL (6), ENVIRONMENT (11), LIGHT (17); car.c reports them */
    for (t2 = 1; t2 < 32; ++t2)
        if ((add & ~has) & (1u << t2)) { *d++ = 0x0a; *d++ = 0x02; *d++ = 0x08; *d++ = (u8)t2; }
    return d;
}

static int six_has(const u8 *p, u32 n, u32 num);
static u8 *six_svc(u8 *d, const u8 *p, u32 n, const struct cfg *c, six_state *s, six_stat *st)
{
    const u8 *e = p + n;
    u8 *m = s->tmp[1], *me, *lim = s->tmp[0] + sizeof s->tmp[0] - 16;
    pb_field f;
    u32 k;
    while (p < e) {
        if (!(k = pb_next(p, e, &f))) return 0;
        if (d + k + 8 > lim) return 0;
        if (f.num == 2 && f.wt == 2 && (c->num[K_PGPS] || c->num[K_COMPASS] || c->num[K_CAR] || (c->num[K_FUEL] && !six_has(f.data, f.len, 3))) && f.len < 1024) {
            /* RC37: SensorSourceService + supported_fuel_types (field 3)
             * RC38: phone_gps drops the position sensors, see six_sens */
            int fuel = c->num[K_FUEL] && !six_has(f.data, f.len, 3);
            if (!(me = six_sens(m, f.data, f.len, c->num[K_PGPS], (c->num[K_COMPASS] ? 1u << 2 : 0) | (c->num[K_CAR] ? CAR_SENSORS : 0) | (c->num[K_CAR] && c->num[K_DR] ? 1u << 14 : 0), st))) return 0;
            if (fuel) me = pb_var_field(me, 3, (u32)c->num[K_FUEL]);
            if (d + (me - m) + 8 > lim) return 0;
            d = pb_len_field(d, 2, m, (u32)(me - m));
        } else if (f.num == 7 && f.wt == 2 && c->num[K_RADIO] >= 3 && !six_has(f.data, f.len, 2) && f.len < 200) {
            /* RC51 radio v2: RadioService.bands (2) = RadioBands {1 group*}; AA >= 17.3 reads only this field.
             * RC52: two groups (browse nodes) FM and AM, each {1 band_types (2 FM / 1 AM),
             * 2 hide_empty_group true, 3 band_scan_action "scan_fm"/"scan_am"}; AM stays hidden
             * while the station list has no AM station. */
            static const u8 bands[] = { 0x12, 0x1e,
                0x0a, 0x0d, 0x08, 0x02, 0x10, 0x01, 0x1a, 0x07, 's', 'c', 'a', 'n', '_', 'f', 'm',
                0x0a, 0x0d, 0x08, 0x01, 0x10, 0x01, 0x1a, 0x07, 's', 'c', 'a', 'n', '_', 'a', 'm' };
            u32 i;
            if (d + f.len + sizeof bands + 8 > lim) return 0;
            for (i = 0; i < f.len; ++i) m[i] = f.data[i];
            for (i = 0; i < sizeof bands; ++i) m[f.len + i] = bands[i];
            d = pb_len_field(d, 7, m, f.len + (u32)sizeof bands);
            ++st->radio2;
        } else if (f.num == 3 && f.wt == 2) {
            if (!(me = six_ms(m, f.data, f.len, c, s, st))) return 0;
            if (d + (me - m) + 8 > lim) return 0;
            d = pb_len_field(d, 3, m, (u32)(me - m));
        } else {
            d = pb_copy(d, p, k);
        }
        p += k;
    }
    return d;
}

/* SDR payload (without the 2 type bytes) -> s->buf + 2. Returns new payload
 * length or 0 (then the original goes out). */
static int six_has(const u8 *p, u32 n, u32 num)
{
    const u8 *e = p + n;
    pb_field f;
    u32 k;
    while (p < e) {
        if (!(k = pb_next(p, e, &f))) return 0;
        if (f.num == num) return 1;
        p += k;
    }
    return 0;
}

static u32 cm_service_id(void);   /* carmedia.c: 0 = not registered */

/* strip = 1 (RC33, after the safety net fired): nothing is added, and the
 * services we registered ourselves (radio_service, field 7) are removed. */
static u32 six_sdr(six_state *s, const struct cfg *c, const u8 *p, u32 n, six_stat *st, int strip)
{
    const u8 *e = p + n;
    u8 *d = s->buf + 2, *lim = s->buf + SIX_BUF - 64, *t = s->tmp[0], *te;
    pb_field f;
    u32 k;
    int clock = !strip && (c->num[K_UI] && (c->num[K_UI_HIDE] & 1));
    u32 cmid = strip ? 0 : cm_service_id();
    /* RC37: session_configuration bit 8, display_name, ping configuration */
    int vr = !strip && c->num[K_VRMEDIA], ping = strip ? 0 : c->num[K_PING], seen13 = 0;
    const char *name = strip ? 0 : c->str[S_CAR_NAME];
    if (n > SIX_BUF - 600) return 0;   /* lim keeps 64 bytes for field 12 */
    while (p < e) {
        if (!(k = pb_next(p, e, &f))) return 0;
        if (d + k + 8 > lim) return 0;
        if (f.num == 1 && f.wt == 2 && strip) {
            if (!six_has(f.data, f.len, 7)) d = pb_copy(d, p, k);
            else ++st->vc;                      /* counts removed services in the log */
        } else if (f.num == 1 && f.wt == 2) {
            if (!(te = six_svc(t, f.data, f.len, c, s, st))) return 0;
            if (d + (te - t) + 8 > lim) return 0;
            if (six_has(t, (u32)(te - t), 2) && (u32)(te - t) <= sizeof s->sens) {   /* RC39: kept for sdu */
                u32 i;
                s->sens_n = (u32)(te - t);
                for (i = 0; i < s->sens_n; ++i) s->sens[i] = t[i];
            }
            d = pb_len_field(d, 1, t, (u32)(te - t));
        } else if (f.num == 12 && clock) {
            /* replaced below */
        } else if (f.num == 13 && f.wt == 0 && vr) {
            d = pb_var_field(d, 13, f.val | 8u);
            seen13 = 1;
        } else if ((f.num == 14 && name) || (f.num == 16 && ping)) {
            /* replaced below */
        } else {
            d = pb_copy(d, p, k);
        }
        p += k;
    }
    if (cmid && cmid < 128) {                   /* Service {1 id, 16 car_local_media_service {}} */
        u8 sv[5];
        sv[0] = 0x08; sv[1] = (u8)cmid; sv[2] = 0x82; sv[3] = 0x01; sv[4] = 0x00;
        d = pb_len_field(d, 1, sv, 5);
    }
    if (clock) { d = pb_var_field(d, 12, 1); st->clock = 1; }
    if (vr && !seen13) d = pb_var_field(d, 13, 8);
    if (name) {
        u32 l = 0;
        while (name[l] && l < 32) ++l;
        d = pb_len_field(d, 14, (const u8 *)name, l);
    }
    if (ping) {                                 /* ConnectionConfiguration {1 PingConfiguration {1 timeout_ms}} */
        u8 pc[8], cc[12], *q = pb_var_field(pc, 1, (u32)ping);
        q = pb_len_field(cc, 1, pc, (u32)(q - pc));
        d = pb_len_field(d, 16, cc, (u32)(q - cc));
    }
    return (u32)(d - (s->buf + 2));
}

static int six_file_read(const char *path)
{
    char b[4];
    int fd = OEM_OPEN(path, 0), n;
    if (fd < 0) return 0;
    n = OEM_READ(fd, b, 1);
    OEM_CLOSE(fd);
    return n == 1 && b[0] >= '0' && b[0] <= '9' ? b[0] - '0' : 0;
}

static int six_mark_read(void);
static void six_mark_write(int v);
static void six_file_write(const char *path, int v)
{
    char b = (char)('0' + (v > 9 ? 9 : v));
    int fd = OEM_OPEN(path, 0x1 | 0x100 | 0x200, 0644);   /* O_WRONLY|O_CREAT|O_TRUNC */
    if (fd < 0) return;
    oem_write(fd, &b, 1);
    OEM_CLOSE(fd);
}

static int six_mark_read(void) { return six_file_read(six_mark); }
static void six_mark_write(int v) { six_file_write(six_mark, v); }

/* First ChannelOpenResponse after an SDR = the phone accepted the service list. */
static void six_accept(six_state *s, u32 ch)
{
    if (!__atomic_exchange_n(&s->sdr_pending, 0, __ATOMIC_ACQ_REL)) return;
    s->sdr_ok = 1;
    if (s->sdr_marked) six_mark_write(0);
    s->sdr_marked = 0;
    {
        const struct cfg *c = cfg_get();
        SIX_T(s);
        SIX_LOG(s, f_6ok, s_, ms_, ch);
        s->vch = 0;
        s->post = (c->num[K_CALLAV] ? 1 : 0) | (c->num[K_SDU] && s->sens_n ? 2 : 0) | (c->num[K_UIUPD] ? 4 : 0);
    }
}

/* RC39: the once-per-session messages. Called from six_qout, i.e. in the
 * context of a thread that is about to queue a message anyway, before that
 * message; they go out through the real MessageRouter::queueOutgoing.
 *   bit 0  control 24 CallAvailabilityStatus {1 call_available = true}
 *   bit 1  control 26 ServiceDiscoveryUpdate {1 Service = our sensor service}
 *   bit 2  video 0x8009 UpdateUiConfigRequest {1 AdditionalVideoConfig},
 *          waits until six_vroute has seen the video channel */
static void six_post(six_state *s, void *router)
{
    const struct cfg *c = cfg_get();
    int p = __atomic_exchange_n(&s->post, 0, __ATOMIC_ACQ_REL);   /* one thread sends */
    u8 *m = s->tmp[2], *q, *avc = s->tmp[3], *ae;
    if (p & 1) {
        m[0] = 0; m[1] = 24; m[2] = 0x08; m[3] = 0x01;
        tr_note_buf('>', 0, m, 4);
        s->qout(router, 0, m, 4);
        { SIX_T(s); SIX_LOG(s, f_6post, s_, ms_, s_p_call, 0u, 4u); }
    }
    if (p & 2) {
        m[0] = 0; m[1] = 26;
        q = pb_len_field(m + 2, 1, s->sens, s->sens_n);
        tr_note_buf('>', 0, m, (u32)(q - m));
        s->qout(router, 0, m, (u32)(q - m));
        { SIX_T(s); SIX_LOG(s, f_6post, s_, ms_, s_p_sdu, 0u, (u32)(q - m)); }
    }
    if ((p & 4) && s->vch) {
        ae = six_avc(avc, c);
        m[0] = 0x80; m[1] = 0x09;
        q = pb_len_field(m + 2, 1, avc, (u32)(ae - avc));
        tr_note_buf('>', s->vch, m, (u32)(q - m));
        s->qout(router, s->vch, m, (u32)(q - m));
        { SIX_T(s); SIX_LOG(s, f_6post, s_, ms_, s_p_ui, s->vch, (u32)(q - m)); }
    } else if (p & 4) {
        __atomic_fetch_or(&s->post, 4, __ATOMIC_ACQ_REL);          /* video channel not seen yet */
    }
}

/* RC33: lib ChannelManager::queueOutgoing replacement (lib GOT slot).
 * MessageRouter::sendChannelOpenResp does not go through
 * MessageRouter::queueOutgoing, so RC31/RC32 never saw the response: the
 * safety mark was never cleared (fallback from the third session of a radio
 * start on) and bye=1 never sent ByeBye. */
__attribute__((used)) int six_cmq(void *cm, int ch, int flag, const void *buf, u32 len)
{
    six_state *s = six_get();
    const u8 *b = (const u8 *)buf;
    if (!s) return 0;
    if (b && len >= 2 && b[0] == 0 && b[1] == 8) tr_note_buf('>', (u32)ch, buf, len);   /* ChannelOpenResponse does not pass six_qout */
    if (b && len >= 2 && b[0] == 0 && b[1] == 8 && s->sdr_pending) six_accept(s, (u32)ch & 0xff);
    return s->cmq(cm, ch, flag, buf, len);
}

/* lib MessageRouter::queueOutgoing replacement (lib GOT slot) */
__attribute__((used)) int six_qout(void *router, u32 ch, const void *buf, u32 len)
{
    six_state *s = six_get();
    const u8 *b = (const u8 *)buf;
    struct cfg *c;
    if (!s) return 0;
    s->router = router;   /* RC43: link.c answers go through the same router */
    ch &= 0xff;
    tr_note_buf('>', ch, buf, len);
    if (b && len >= 2 && b[0] == 0 && b[1] == 8) six_accept(s, ch);   /* ChannelOpenResponse */
    if (s->post && s->qout && !(b && ch == 0 && len >= 2 && b[0] == 0 && (b[1] == 6 || b[1] == 8))) six_post(s, router);
    if (b && ch == 0 && len >= 2 && b[0] == 0 && b[1] == 6) {          /* ServiceDiscoveryResponse */
        six_stat st;
        u32 out, i, tries;
        c = cfg_get();
        s->sdr_ok = 0;
        s->sdr_pending = 1;     /* any SDR: the next ChannelOpenResponse = session up */
        if (!(c->num[K_UI] || c->num[K_MYOU] || c->num[K_RADIO] || c->num[K_CMEDIA] || SIX_SDR37(c))) return s->qout(router, ch, buf, len);
        tries = s->sdr_off ? 2 : (u32)six_mark_read();
        if (tries >= 2) {
            if (!s->sdr_off) {
                SIX_T(s);
                s->sdr_off = 1;
                six_mark_write(0);
                SIX_LOG(s, f_6err, s_, ms_, s_e_sdr, tries);
            }
            /* RC33: the fallback also takes our radio service out again */
            st.video = st.vc = st.myou = st.clock = st.sdrop = st.skept = st.radio2 = 0;
            if (!c->num[K_RADIO] || !(out = six_sdr(s, c, b + 2, len - 2, &st, 1)) || !st.vc)
                return s->qout(router, ch, buf, len);
            s->buf[0] = 0;
            s->buf[1] = 6;
            {
                SIX_T(s);
                SIX_LOG(s, f_6strip, s_, ms_, len - 2, out, st.vc);
            }
            return s->qout(router, ch, s->buf, out + 2);
        }
        st.video = st.vc = st.myou = st.clock = st.sdrop = st.skept = st.radio2 = 0;
        out = six_sdr(s, c, b + 2, len - 2, &st, 0);
        if (!out) {
            SIX_T(s);
            SIX_LOG(s, f_6err, s_, ms_, s_e_big, len);
            return s->qout(router, ch, buf, len);
        }
        s->buf[0] = 0;
        s->buf[1] = 6;
        six_mark_write((int)tries + 1);
        s->sdr_marked = 1;
        {
            SIX_T(s);
            SIX_LOG(s, f_6sdr, s_, ms_, len - 2, out, st.video, st.vc, st.myou, st.clock, (int)tries + 1);
            if (c->num[K_PGPS]) SIX_LOG(s, f_6sens, s_, ms_, st.sdrop, st.skept);
            if (c->num[K_RADIO] >= 3) SIX_LOG(s, f_6rb, s_, ms_, st.radio2);
            for (i = 0; i < out + 2; i += 96) {          /* the complete new SDR, 96 bytes a line */
                char hx[2 * 96 + 1];
                six_hex(hx, s->buf + i, out + 2 - i, 96);
                SIX_LOG(s, f_6hex, s_, ms_, i, hx);
            }
        }
        return s->qout(router, ch, s->buf, out + 2);
    }
    return s->qout(router, ch, buf, len);
}

/* ---------------- touch ---------------- */

static void six_cancel(six_state *s, const char *why)
{
    struct cfg *c = cfg_get();
    int act = c->num[K_TOUCH] == 2 ? 1 : 3, n = s->n;
    unsigned long long ts = six_now_ns();
    if (!s->down || !s->input || n <= 0) return;
    s->down = 0;
    s->touch(s->input, ts, n, s->ids, s->xs, s->ys, act, 0);
    {
        SIX_T(s);
        SIX_LOG(s, f_6cancel, s_, ms_, why, act, n, s->xs[0], s->ys[0]);
    }
}

static void pl_ping(int kind);          /* RC64 plat.c */
static int pl_pong(const void *spp);

__attribute__((used)) int six_touch(void *self, unsigned long long ts, int n, const u32 *ids,
                                     const u32 *xs, const u32 *ys, int action, int idx)
{
    six_state *s = six_get();
    int i, a = action & 0xff;
    if (!s) return 0;
    s->input = self;
    if (n > 0 && ids && xs && ys) {
        int m = n < SIX_PTRS ? n : SIX_PTRS;
        for (i = 0; i < m; ++i) { s->ids[i] = ids[i]; s->xs[i] = xs[i]; s->ys[i] = ys[i]; }
        s->n = m;
    }
    s->last_ms = six_now_ms(s);
    tl_touch(a, s->n, s->xs[0], s->ys[0]);   /* RC60 tlat.log */
    if (a == 0 || a == 5) {
        if (!s->down) { SIX_T(s); SIX_LOG(s, f_6touch, s_, ms_, 'D', s->n, s->xs[0], s->ys[0]); }
        s->down = 1;
    } else if (a == 1) {
        if (s->down) { SIX_T(s); SIX_LOG(s, f_6touch, s_, ms_, 'U', s->n, s->xs[0], s->ys[0]); }
        s->down = 0;
    }
    i = s->touch(self, ts, n, ids, xs, ys, action, idx);
    if (a == 0) pl_ping(1);              /* RC64: transport round trip, sent behind the touch */
    return i;
}

/* RC61 vkeep. OEM 0x11d590(visible): SCREEN_PROPERTY_VISIBLE (0x33) on the AA
 * window 0x176678 + screen_flush_context; the value is stored in 0x1765c8 and
 * applied again by the window create 0x11ca60 (window 0: store only). */
#define OEM_AA_VISIBLE ((int (*)(int))0x11d590)
#define AA_VIS_STORE   0x1765c8u
enum { VK_SHOWN, VK_HIDDEN, VK_SENDING, VK_NATIVE };

static void vk_log(six_state *s, const char *what, u32 ms)
{
    SIX_T(s);
    SIX_LOG(s, f_6vk, s_, ms_, what, s->vk_st, ms);
}

/* HMI focus -> 1 = send to the phone as usual, 0 = handled here (not sent) */
static int vk_focus(six_state *s, void *self, int mode, int unsol)
{
    int st;
    if (mode == 2) {
        st = __atomic_load_n(&s->vk_st, __ATOMIC_ACQUIRE);
        if (st != VK_SHOWN) return 0;            /* hidden already; after a timeout the phone is native */
        s->vk_self = self;
        s->vk_unsol = unsol;
        s->vk_ms = six_now_ms(s);
        OEM_AA_VISIBLE(0);
        __atomic_store_n(&s->vk_st, VK_HIDDEN, __ATOMIC_RELEASE);
        vk_log(s, s_vk_hide, 0);
        return 0;
    }
    if (mode != 1) return 1;
    for (;;) {
        st = VK_HIDDEN;
        if (__atomic_compare_exchange_n(&s->vk_st, &st, VK_SHOWN, 0, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE)) {
            OEM_AA_VISIBLE(1);                   /* phone never left PROJECTED: picture is live */
            vk_log(s, s_vk_show, six_now_ms(s) - s->vk_ms);
            return 0;
        }
        if (st != VK_SENDING) break;
        oem_delay(1);                            /* vk_tick is sending NATIVE right now */
    }
    if (st == VK_NATIVE) {
        OEM_AA_VISIBLE(1);                       /* window is gone or going: store only */
        __atomic_store_n(&s->vk_st, VK_SHOWN, __ATOMIC_RELEASE);
        vk_log(s, s_vk_nat, six_now_ms(s) - s->vk_ms);
    }
    return 1;
}

/* Receive thread, every video packet (pipeline_decode): after vk_sec s hidden
 * the real NATIVE goes to the phone (OEM behaviour from then on). Sent from
 * the data callback like the OEM ackFrames, so the VideoSink is alive. */
__attribute__((used, noinline)) void vk_tick(void)
{
    six_state *s = six_get();
    int st = VK_HIDDEN;
    if (!s || __atomic_load_n(&s->vk_st, __ATOMIC_ACQUIRE) != VK_HIDDEN) return;
    if (six_now_ms(s) - s->vk_ms < (u32)s->vk_sec * 1000u) return;
    if (!__atomic_compare_exchange_n(&s->vk_st, &st, VK_SENDING, 0, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE)) return;
    s->vfocus(s->vk_self, 2, s->vk_unsol);
    __atomic_store_n(&s->vk_st, VK_NATIVE, __ATOMIC_RELEASE);
    vk_log(s, s_vk_to, six_now_ms(s) - s->vk_ms);
}

/* GalReceiver start (vis_start): every session starts like OEM, visible */
__attribute__((used, noinline)) void vk_session(void)
{
    six_state *s = six_get();
    if (s) __atomic_store_n(&s->vk_st, VK_SHOWN, __ATOMIC_RELEASE);
    if (*(volatile int *)AA_VIS_STORE == 0) OEM_AA_VISIBLE(1);
}

/* RC61: playback callbacks of the AA video sink (vtable 0x175d10 +0x18/+0x1c), log only */
#define OEM_PSTART ((int (*)(void *, int))0x1254e4)
#define OEM_PSTOP  ((int (*)(void *, int))0x1255d0)
static void vk_plog(const char *what, int sess)
{
    six_state *s = six_get();
    if (!s) return;
    SIX_T(s);
    SIX_LOG(s, f_6vp, s_, ms_, what, sess, s->vk_st);
}
__attribute__((used)) int vk_pstart(void *o, int sess)
{
    int r;
    vk_plog(s_vp_start, sess);
    r = OEM_PSTART(o, sess);
    vk_plog(s_vp_ready, sess);
    return r;
}
__attribute__((used)) int vk_pstop(void *o, int sess)
{
    int r;
    vk_plog(s_vp_stop, sess);
    r = OEM_PSTOP(o, sess);
    vk_plog(s_vp_down, sess);
    return r;
}

__attribute__((used)) int six_vfocus(void *self, int mode, int unsol)
{
    six_state *s = six_get();
    vis_focus(mode);                     /* RC49 */
    if (!s) return 0;
    int prev = s->focus, r = 0;
    if (mode != s->focus) {
        SIX_T(s);
        SIX_LOG(s, f_6focus, s_, ms_, mode, unsol & 0xff, s->down);
        s->focus = mode;
    }
    if (mode != 1 && s->down) six_cancel(s, s_why_focus);
    if (!s->vk_sec || vk_focus(s, self, mode, unsol))   /* RC61 */
        r = s->vfocus(self, mode, unsol);
    /* RC38 nav_back: the radio hands the screen back to the phone (native ->
     * projected): press the navigation key once, so the phone brings the
     * map to the front again. Needs the InputSource seen by a touch before. */
    if (s->key && mode == 1 && prev >= 2 && !(s->key_mode == 2 || nav_active())) {
        SIX_T(s);
        SIX_LOG(s, f_6navskip, s_, ms_, prev);
    } else if (s->key && s->input && mode == 1 && prev >= 2) {
        qnx_timespec ts;
        unsigned long long t = 0;
        int k;
        if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) t = (unsigned long long)ts.sec * 1000000000ull + (u32)ts.nsec;
        k = s->key(s->input, t, SIX_KEY_NAV, 1, 0);
        s->key(s->input, t + 50000000ull, SIX_KEY_NAV, 0, 0);
        {
            SIX_T(s);
            SIX_LOG(s, f_6navkey, s_, ms_, prev, k);
        }
    }
    return r;
}

THREAD_ENTRY static void *six_main(void *arg)
{
    six_state *s = (six_state *)arg;
    for (;;) {
        oem_delay(100);
        if (s->down && s->touch_to > 0 && six_now_ms(s) - s->last_ms >= (u32)s->touch_to)
            six_cancel(s, s_why_timeout);
    }
    return 0;
}

/* ---------------- control channel: battery + unknown messages ---------------- */

__attribute__((used)) int six_route(void *self, u32 ch, u32 type, const void *spp)
{
    six_state *s = six_get();
    type &= 0xffff;
    cpu_pin();                           /* RC45 */
    tr_note_io('<', ch, type, spp);
    if (s && type == 12 && pl_pong(spp)) return 0;   /* RC64: answer to our own ping */
    if (s && type == 11) {                           /* RC64: the phone's ping: answer first, then ping back */
        int rc = s->route(self, ch, type, spp);
        pl_ping(2);
        return rc;
    }
    if (s && type > 18 && spp) {
        const u32 *io = ((const u32 *const *)spp)[1];
        const u8 *p = 0;
        u32 n = 0;
        if (io && io[0] && io[3] >= io[2] + 2) {
            p = (const u8 *)io[0] + io[2] + 2;
            n = io[3] - io[2] - 2;
        }
        if (type == LINK_TYPE) {   /* RC42: never shown to the lib, with or without link=1 */
            link_msg(s, p, p ? n : 0);
            return 0;
        }
        if (type == LINK_BIN) {    /* RC43: file access of the app */
            link_bin(s, self, p, p ? n : 0);
            return 0;
        }
        {
            char hx[2 * 64 + 1];
            SIX_T(s);
            six_hex(hx, p ? p : (const u8 *)six_hexd, p ? n : 0, 64);
            SIX_LOG(s, f_6unk, s_, ms_, type, n, hx);
        }
        if (type == 23 && p) {
            const u8 *e = p + n;
            pb_field f;
            u32 k;
            int lvl = -1, tim = -1, crit = 0;
            while (p < e && (k = pb_next(p, e, &f))) {
                if (f.wt == 0 && f.num == 1) lvl = (int)f.val;
                if (f.wt == 0 && f.num == 2) tim = (int)f.val;
                if (f.wt == 0 && f.num == 3) crit = (int)f.val;
                p += k;
            }
            {
                SIX_T(s);
                SIX_LOG(s, f_6batt, s_, ms_, lvl, tim, crit);
            }
            if (lvl != s->batt) {
                char b[40];
                int fd = OEM_OPEN(six_batt_file, 0x1 | 0x100 | 0x200, 0644), m;
                s->batt = lvl;
                if (fd >= 0) {
                    m = oem_snprintf(b, sizeof b, f_6battf, lvl, tim, crit);
                    if (m > 0) oem_write(fd, b, (u32)m);
                    OEM_CLOSE(fd);
                }
            }
            return 0;   /* handled: no "unexpected message" in the lib */
        }
    }
    return s ? s->route(self, ch, type, spp) : -253;
}

/* Replaces bl DTS_Client_Get_Frontend at 0x1124e4 (Server::onMessage, case
 * EV_SYSTEM_SHUTDOWN 0x165, the OEM only logs "not processed"). */
__attribute__((used)) void *six_shutdown(void)
{
    six_state *s = six_get();
    if (s) {
        struct cfg *c = cfg_get();
        int sent = 0;
        if (c->num[K_BYE] && s->bye && s->ctl && s->sdr_ok) {
            s->bye(s->ctl, 7);     /* POWER_DOWN */
            sent = 1;
        }
        {
            SIX_T(s);
            SIX_LOG(s, f_6bye, s_, ms_, sent, (u32)s->ctl, s->sdr_ok);
        }
    }
    return ((void *(*)(void))OEM_FRONTEND)();
}

/* Replaces bl 0x12196c at 0x11e8c4: guidance sink ctor (type 1, 16000/16/1). */
__attribute__((used)) void *six_guid(void *o, void *a, int id, int one, int type, int rate, int bits, int ch)
{
    struct cfg *c = cfg_get();
    if (c->num[K_GUID48] && type == 1 && rate == 16000) rate = 48000;
    c->guid_rate = rate;
    return ((six_ctor_fn)OEM_GUID_CTOR)(o, a, id, one, type, rate, bits, ch);
}

/* ---------------- setup (from nav_gal_start, r0 = GalReceiver*) ---------------- */

static int six_slot_ok(u32 slot, u32 fn, u32 w0, u32 plt0)
{
    u32 cur = *(volatile u32 *)slot;
    if (cur != plt0 && cur != fn) return 0;
    return *(volatile u32 *)fn == w0;
}

/* ---------------- RC35: video channel, UpdateHuUiConfigRequest (0x8011) ----------------
 * Device log (RC33/RC34, AA 6.1 phone): every session the phone sends type
 * 32785 (0x8011), 731 bytes, on channel 1 (video sink). The 1.3 lib does not
 * know it: "Failed to dispatch message of type 32785" + "Sending unexpected
 * message on channel 1". huui=1 logs the whole payload (aa6.log "H"), huui=2
 * also answers with an empty 0x8012 (UpdateHuUiConfigResponse; its fields are
 * not public) instead of the "unexpected message".
 * Safety net like the SDR one: the reply sets /ramdisk/sdmods/aa6_huui; it is
 * removed when the video channel still carries messages 5 s later. A reply
 * whose mark is still there at the next request (session died) is not sent
 * again until reboot ("H ... reply=-1"). */
__attribute__((used)) int six_vroute(void *self, u32 ch, u32 type, const void *spp)
{
    six_state *s = six_get();
    const struct cfg *c = cfg_get();
    if (s->huui_wait && six_now_ms(s) - s->huui_ms > 5000u) {
        s->huui_wait = 0;
        six_file_write(six_hu_mark, 0);
        { SIX_T(s); SIX_LOG(s, f_6huok, s_, ms_, six_now_ms(s) - s->huui_ms); }
    }
    s->vch = ch & 0xff;
    if ((type & 0xffff) == 0x800a && spp) {          /* RC39: reply to our 0x8009, unknown to the 1.3 library */
        const u32 *io = ((const u32 *const *)spp)[1];
        char hx[2 * 96 + 1];
        u32 n = 0;
        hx[0] = 0;
        if (io && io[0] && io[3] >= io[2] + 2) {
            n = io[3] - io[2] - 2;
            six_hex(hx, (const u8 *)io[0] + io[2] + 2, n, 96);
        }
        { SIX_T(s); SIX_LOG(s, f_6uirep, s_, ms_, n, hx); }
        return 0;
    }
    if ((type & 0xffff) == 0x8011 && spp) {
        const u32 *io = ((const u32 *const *)spp)[1];
        const u8 *p = 0;
        u32 n = 0, i;
        int reply = 0;
        if (io && io[0] && io[3] >= io[2] + 2) {
            p = (const u8 *)io[0] + io[2] + 2;
            n = io[3] - io[2] - 2;
        }
        if (c->num[K_HUUI] == 2 && *(volatile u32 *)(s->lib + SIX_MR_QOUT) == SIX_MR_QOUT_W) {
            if (!s->huui_off && s->huui_n == 0 && six_file_read(six_hu_mark) == 1) s->huui_off = 1;   /* earlier AA process */
            if (s->huui_wait) s->huui_off = 1;
            reply = s->huui_off ? -1 : 1;
        }
        {
            SIX_T(s);
            SIX_LOG(s, f_6hu, s_, ms_, ch & 0xff, type & 0xffff, n, reply);
            for (i = 0; p && i < n && i < 2048; i += 96) {
                char hx[2 * 96 + 1];
                six_hex(hx, p + i, n - i, 96);
                SIX_LOG(s, f_6huhex, s_, ms_, i, hx);
            }
        }
        if (reply == 1) {
            u8 r[2];
            six_file_write(six_hu_mark, 1);
            r[0] = 0x80; r[1] = 0x12;
            ++s->huui_n;
            s->huui_ms = six_now_ms(s);
            s->huui_wait = 1;
            ((int (*)(void *, u32, void *, u32))(s->lib + SIX_MR_QOUT))(((void **)self)[2], ch & 0xff, r, 2);
            return 0;
        }
    }
    return s->vroute(self, ch, type, spp);
}

/* every GalReceiver::start: the sink object can be new */
static void six_video(const struct cfg *c, void *gal)
{
    six_state *s = (six_state *)c->six;
    u32 *obj, i;
    const u32 *ov;
    if (!s || !(c->num[K_HUUI] || c->num[K_UIUPD]) || !gal) return;
    obj = (u32 *)((const u32 *)gal)[64 + 1];
    if (!obj || obj[0] == (u32)&s->vs_vt[2]) return;
    ov = (const u32 *)(obj[0] - 8);
    {
        SIX_T(s);
        SIX_LOG(s, f_6vs, s_, ms_, (u32)obj, obj[0], obj[0] ? ov[SIX_VS_ROUTE] : 0, c->num[K_HUUI]);
    }
    if (obj[0] != s->lib + LIB_SIX_VS_VPTR || !ov[SIX_VS_ROUTE]) return;
    for (i = 0; i < SIX_VS_WORDS; ++i) s->vs_vt[i] = ov[i];
    s->vroute = (six_route_fn)ov[SIX_VS_ROUTE];
    s->vs_vt[SIX_VS_ROUTE] = (u32)six_vroute;
    obj[0] = (u32)&s->vs_vt[2];
}


static void link_session(six_state *s, const struct cfg *c);   /* RC57 link.c */

/* RC57: every GalReceiver::start. The Controller lives inside the GalReceiver
 * (gal + 0xd20) and gets the lib vptr back whenever a new GalReceiver is built
 * (device log 05.12.: session 1 at gal 0x1ce048, sessions 2+ at 0x1ce150).
 * Up to RC56 six_gal wrapped it only once per AA process, so from the second
 * session on six_route never ran: no link messages (0x4d32/0x4d34 ended as
 * "Sending unexpected message on channel 0"), no battery, no U lines, and
 * s->ctl was stale for the ByeBye at shutdown. The prepared vtable copy is
 * reused; nothing in the lib is written. */
static void six_ctl(const struct cfg *c, void *gal)
{
    six_state *s = (six_state *)c->six;
    u32 *ctl;
    if (!s || !gal || !s->route) return;      /* wrapper never prepared (hooks bit 4 missing) */
    ctl = (u32 *)((char *)gal + SIX_GAL_CTL);
    if (ctl[0] == (u32)&s->ctl_vt[2]) {       /* still ours (first session) */
        s->ctl = ctl;
        link_session(s, c);
        return;
    }
    if (ctl[0] != s->lib + LIB_SIX_CTL_VPTR) {
        s->ctl = 0;                           /* no ByeBye through an unknown object */
        {
            SIX_T(s);
            SIX_LOG(s, f_6ctlx, s_, ms_, ctl[0], s->lib + LIB_SIX_CTL_VPTR);
        }
        return;
    }
    ctl[0] = (u32)&s->ctl_vt[2];
    s->ctl = ctl;
    ++s->ctl_n;
    {
        SIX_T(s);
        SIX_LOG(s, f_6ctl, s_, ms_, s->ctl_n, (u32)gal, (u32)ctl);
    }
    link_session(s, c);
}

static void six_gal(const struct cfg *c0, void *gal)
{
    struct cfg *c = (struct cfg *)c0;
    six_state *s;
    qnx_timespec ts;
    u32 lib, i, hooks = 0, lplt0;
    int want_touch = c->num[K_TOUCH] != 0 || c->num[K_NAVBACK] != 0 || c->num[K_TLAT] != 0 || c->num[K_VKEEP] != 0, want_sdr = c->num[K_UI] || c->num[K_MYOU] || c->num[K_RADIO] || c->num[K_CMEDIA] || c->num[K_TRACE] || SIX_SDR37(c) || c->num[K_CALLAV] || c->num[K_SDU] || c->num[K_UIUPD], want_bye = c->num[K_BYE] != 0 || c->num[K_TRACE] || c->num[K_LINK];   /* RC42: link needs the control channel wrapper */
    if (c->six || !(want_touch || want_sdr || want_bye || c->num[K_GUID48] || c->num[K_HUUI])) return;   /* once per AA process */
    lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    s = (six_state *)OEM_NEW(sizeof(six_state));
    if (!s) return;
    for (i = 0; i < sizeof(six_state); ++i) ((char *)s)[i] = 0;
    s->batt = -2;
    s->focus = -1;
    s->lib = lib;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) s->sec0 = ts.sec;
    s->fd = log_open(c->str[S_SIX_LOG], six_default_log);
    oem_write(s->fd, six_head, sizeof six_head - 1);
    SIX_LOG(s, f_6cfg, c->num[K_TOUCH], c->num[K_TOUCH_TO], c->num[K_UI], c->num[K_UI_L], c->num[K_UI_T],
            c->num[K_UI_R], c->num[K_UI_B], c->num[K_UI_THEME] - 1, c->num[K_UI_HIDE], c->num[K_MYOU],
            c->num[K_GUID48], c->num[K_BYE], c->guid_rate);
    SIX_LOG(s, f_6cfg3, c->num[K_PGPS], c->num[K_NAVBACK], c->num[K_COMPASS], c->num[K_CALLAV], c->num[K_SDU], c->num[K_UIUPD], c->num[K_CAR]);
    SIX_LOG(s, f_6cfg2, c->num[K_VRMEDIA], c->num[K_PING], c->num[K_FUEL], c->str[S_CAR_NAME] ? c->str[S_CAR_NAME] : s_none);
    if (c->num[K_VKEEP]) SIX_LOG(s, f_6cfg61, c->num[K_VKEEP]);   /* RC61, only when on (older tests count the cfg lines) */
    if (!*(volatile u32 *)GOT_BT_VTABLE) {
        SIX_T(s);
        SIX_LOG(s, f_6err, s_, ms_, s_e_hook, 0u);
        return;
    }
    c->six = s;   /* wrappers read it; each hook below only after its checks */

    if (want_touch) {
        if (six_slot_ok(SIX_GOT_TOUCH, lib + LIB_SIX_TOUCH, LIB_SIX_TOUCH_W, SIX_PLT0) &&
            six_slot_ok(SIX_GOT_VFOCUS, lib + LIB_SIX_VFOCUS, LIB_SIX_VFOCUS_W, SIX_PLT0)) {
            s->touch = (six_touch_fn)(lib + LIB_SIX_TOUCH);
            s->vfocus = (six_vfocus_fn)(lib + LIB_SIX_VFOCUS);
            s->touch_to = c->num[K_TOUCH_TO];
            if (c->num[K_NAVBACK] && *(volatile u32 *)(lib + LIB_SIX_KEY) == LIB_SIX_KEY_W0 &&
                *(volatile u32 *)(lib + LIB_SIX_KEY + 4) == LIB_SIX_KEY_W1)
                s->key = (six_key_fn)(lib + LIB_SIX_KEY);
            s->key_mode = c->num[K_NAVBACK];
            s->vk_sec = c->num[K_VKEEP];   /* RC61 */
            *(volatile u32 *)SIX_GOT_TOUCH = (u32)six_touch;
            *(volatile u32 *)SIX_GOT_VFOCUS = (u32)six_vfocus;
            hooks |= 1;
            if (s->touch_to > 0 && oem_pthread_create(&s->tid, 0, six_main, s) == 0) hooks |= 0x10;
        } else {
            SIX_T(s);
            SIX_LOG(s, f_6err, s_, ms_, s_e_hook, 1u);
        }
    }
    if (want_sdr || want_bye) {
        /* the lib's own PLT0 (lazy binding) is the first .plt entry: accept
         * any value inside the lib text or our function */
        u32 cur = *(volatile u32 *)(lib + LIB_SIX_QOUT_GOT);
        lplt0 = cur;
        if (*(volatile u32 *)(lib + LIB_SIX_QOUT) == LIB_SIX_QOUT_W && cur >= lib && cur < lib + 0x116000u) {
            s->qout = (six_qout_fn)(lib + LIB_SIX_QOUT);
            *(volatile u32 *)(lib + LIB_SIX_QOUT_GOT) = (u32)six_qout;
            hooks |= 2;
            {   /* RC33: ChannelOpenResponse path */
                u32 cq = *(volatile u32 *)(lib + LIB_SIX_CMQ_GOT);
                if (*(volatile u32 *)(lib + LIB_SIX_CMQ) == LIB_SIX_CMQ_W && cq >= lib && cq < lib + 0x116000u) {
                    s->cmq = (six_cmq_fn)(lib + LIB_SIX_CMQ);
                    *(volatile u32 *)(lib + LIB_SIX_CMQ_GOT) = (u32)six_cmq;
                    hooks |= 8;
                } else {
                    SIX_T(s);
                    SIX_LOG(s, f_6err, s_, ms_, s_e_hook, 4u);
                }
            }
        } else {
            SIX_T(s);
            SIX_LOG(s, f_6err, s_, ms_, s_e_hook, 2u);
        }
        (void)lplt0;
    }
    if (want_bye && gal) {
        u32 *ctl = (u32 *)((char *)gal + SIX_GAL_CTL);
        if (ctl[0] == lib + LIB_SIX_CTL_VPTR && *(volatile u32 *)(lib + LIB_SIX_BYE) == LIB_SIX_BYE_W) {
            const u32 *ov = (const u32 *)(lib + LIB_SIX_CTL_VPTR - 8);
            for (i = 0; i < SIX_CTL_WORDS; ++i) s->ctl_vt[i] = ov[i];
            if (s->ctl_vt[SIX_CTL_ROUTE_SLOT] == lib + LIB_SIX_CTL_ROUTE) {
                s->route = (six_route_fn)(lib + LIB_SIX_CTL_ROUTE);
                s->bye = (six_bye_fn)(lib + LIB_SIX_BYE);
                s->ctl = ctl;
                s->ctl_vt[SIX_CTL_ROUTE_SLOT] = (u32)six_route;
                ctl[0] = (u32)&s->ctl_vt[2];   /* object vptr -> our copy; lib vtable untouched */
                hooks |= 4;
            }
        }
        if (!(hooks & 4)) {
            SIX_T(s);
            SIX_LOG(s, f_6err, s_, ms_, s_e_hook, 3u);
        }
    }
    {
        SIX_T(s);
        SIX_LOG(s, f_6begin, s_, ms_, lib, hooks);
    }
}

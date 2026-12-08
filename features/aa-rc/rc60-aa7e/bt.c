/* RC29 Bluetooth / channel logger (bt=1 in aa.cfg). Daniel 2026-12-01: when
 * AA runs, the radio refuses to pair another phone ("aa-proxy (AAWireless 1)
 * is already connected via Android Auto"). This logs what goes over the AA
 * Bluetooth service and which channels the phone opens, so we see what the
 * phone tells the radio and what the radio answers. Nothing is changed:
 * every wrapper logs one line and then calls the original with the same
 * arguments.
 *
 * Runtime hooks, set once per AA process from nav_gal_start (GalReceiver
 * start, before the phone sends anything), only when every slot holds the
 * expected value (PLT0 0x1047ec or the library function / the OEM function)
 * and the library prologue matches; otherwise "E" and nothing changes.
 *   AA GOT (calls AA -> libautoreceiver BluetoothEndpoint):
 *     0x176190 registerCarBluetoothAddress(ep, const string *)   lib 0x70184
 *     0x176400 registerPairingMethod(ep, const int *)            lib 0x70704
 *     0x1763a4 onReadyForPairing(ep, bool already_paired)        lib 0x6fd54
 *     0x176398 sendAuthData(ep, const string *)                  lib 0x6fedc
 *     0x176474 requestDelayedPairing(ep)                         lib 0x6fd68
 *   AA GOT ProtocolEndpointBase (all library endpoints reach these through
 *   the AA PLT, canonical PLT interposition):
 *     0x176198 onChannelOpened(ep, u8 ch)                        lib 0x82834
 *     0x17627c onChannelClosed(ep, u8 ch)                        lib 0x82850
 *     (nav/phone/media trace endpoints call the library directly and log
 *      their own O/C lines)
 *   AA RW vtables (library -> AA callbacks):
 *     0x175e18 AaBluetoothCallbacks slot +8: phone pairing request
 *              (cb, const string *phone_addr, int method)       OEM 0x12e7b8
 *              (BluetoothEndpoint::handlePairingRequest 0x6fc4c)
 *     0x175f08 controller callbacks slot +8: serviceDiscoveryRequestCallback
 *              (cb, small, medium, large icon, label, device_name; all
 *              std::string *)                                    OEM 0x134028
 *              (Controller::handleServiceDiscoveryRequest 0x7624c)
 *
 * Output <card>/mods/log/bt.log:
 *   D label=.. device=.. icons=s/m/l      phone's service discovery request
 *   A car=<HU BT address>                 address AA announces to the phone
 *   M method=<n>                          pairing method AA announces
 *   P phone=<phone BT address> method=<n> phone asks the radio to pair
 *   R already_paired=<0|1>                radio's answer (VW phone server)
 *   K auth len=<n> data=<..>              auth data (passkey) to the phone
 *   L delayed pairing requested
 *   C open svc=<id> ch=<n> / C close svc=<id> ch=<n>   every channel
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define BT_GOT_ADDR   0x176190u
#define BT_GOT_METH   0x176400u
#define BT_GOT_READY  0x1763a4u
#define BT_GOT_AUTH   0x176398u
#define BT_GOT_DELAY  0x176474u
#define BT_GOT_OPEN   0x176198u
#define BT_GOT_CLOSE  0x17627cu
#define BT_VT_PAIR    0x175e18u
#define BT_VT_DISC    0x175f08u
#define BT_OEM_PAIR   0x12e7b8u
#define BT_OEM_DISC   0x134028u
#define LIB_BT_ADDR   0x70184u
#define LIB_BT_METH   0x70704u
#define LIB_BT_READY  0x6fd54u
#define LIB_BT_AUTH   0x6fedcu
#define LIB_BT_DELAY  0x6fd68u
#define BT_PLT0       0x1047ecu
#define BT_TXT        64

typedef int (*bt_fn1)(void *, u32);
typedef int (*bt_fn0)(void *);
typedef int (*bt_pair_fn)(void *, const void *, int);
typedef int (*bt_disc_fn)(void *, const void *, const void *, const void *, const void *, const void *);

typedef struct {
    int fd;
    u32 sec0;
    bt_fn1 addr, meth, ready, auth, open, close;
    bt_fn0 delay;
    bt_pair_fn pair;
    bt_disc_fn disc;
} bt_state;

static const char bt_default_log[] = "bt.log";
static const char bt_head[] =
    "# aa-bt v1: s.ms D discovery (label/device) | A car BT addr | M pairing method | P phone pairing request | R already_paired | K auth data | L delayed pairing | C channel open/close (svc id, ch)\n";
static const char f_bbegin[] = "B lib=%x hooks=%d\n";
static const char f_berr[] = "E hook not set: step=%d slot=%x\n";
static const char f_bdisc[] = "%u.%03u D label=%s device=%s icons=%u/%u/%u\n";
static const char f_baddr[] = "%u.%03u A car=%s\n";
static const char f_bmeth[] = "%u.%03u M method=%d\n";
static const char f_bpair[] = "%u.%03u P phone=%s method=%d\n";
static const char f_bready[] = "%u.%03u R already_paired=%d\n";
static const char f_bauth[] = "%u.%03u K auth len=%u data=%s\n";
static const char f_bdelay[] = "%u.%03u L delayed pairing requested\n";
static const char f_bopen[] = "%u.%03u C open svc=%u ch=%u\n";
static const char f_bclose[] = "%u.%03u C close svc=%u ch=%u\n";

static bt_state *bt_get(void) { return (bt_state *)cfg_state.bt; }

static void bt_time(bt_state *b, u32 *s, u32 *ms)
{
    qnx_timespec ts;
    *s = *ms = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    *s = ts.sec - b->sec0;
    *ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    if (*ms > 999) *ms = 999;
}

/* printable copy of a std::string, at most BT_TXT-1 bytes */
static u32 bt_str(char *d, const void *s)
{
    u32 len = 0, i;
    const unsigned char *p = s ? str_data(s, &len) : 0;
    u32 k = len < BT_TXT - 1 ? len : BT_TXT - 1;
    for (i = 0; i < k && p; ++i) d[i] = (char)(p[i] < 0x20 || p[i] > 0x7e ? '.' : p[i]);
    d[p ? k : 0] = 0;
    return len;
}

/* own stack buffer per line: the wrappers run in several threads */
static void bt_putl(bt_state *b, const char *ln, int len, u32 cap)
{
    if (len > 0 && b->fd >= 0) oem_write(b->fd, ln, len < (int)cap ? (u32)len : cap - 1);
}
#define BT_LOG(b, ...) do { char ln_[192]; bt_putl(b, ln_, oem_snprintf(ln_, sizeof ln_, __VA_ARGS__), sizeof ln_); } while (0)

#define BT_T(b) u32 s_, ms_; bt_time(b, &s_, &ms_)

__attribute__((used)) int bt_disc(void *cb, const void *sm, const void *md, const void *lg, const void *label,
                                   const void *dev)
{
    bt_state *b = bt_get();
    if (b) {
        char l[BT_TXT], d[BT_TXT];
        u32 a, m, g;
        BT_T(b);
        bt_str(l, label);
        bt_str(d, dev);
        str_data(sm, &a); str_data(md, &m); str_data(lg, &g);
        BT_LOG(b, f_bdisc, s_, ms_, l, d, sm ? a : 0, md ? m : 0, lg ? g : 0);
    }
    return ((bt_disc_fn)BT_OEM_DISC)(cb, sm, md, lg, label, dev);
}

__attribute__((used)) int bt_pair(void *cb, const void *addr, int method)
{
    bt_state *b = bt_get();
    if (b) {
        char a[BT_TXT];
        BT_T(b);
        bt_str(a, addr);
        BT_LOG(b, f_bpair, s_, ms_, a, method);
    }
    return ((bt_pair_fn)BT_OEM_PAIR)(cb, addr, method);
}

__attribute__((used)) int bt_addr(void *ep, u32 str)
{
    bt_state *b = bt_get();
    char a[BT_TXT];
    BT_T(b);
    bt_str(a, (const void *)str);
    BT_LOG(b, f_baddr, s_, ms_, a);
    return b->addr(ep, str);
}

__attribute__((used)) int bt_meth(void *ep, u32 pm)
{
    bt_state *b = bt_get();
    BT_T(b);
    BT_LOG(b, f_bmeth, s_, ms_, pm ? *(const int *)pm : -1);
    return b->meth(ep, pm);
}

__attribute__((used)) int bt_ready(void *ep, u32 paired)
{
    bt_state *b = bt_get();
    BT_T(b);
    BT_LOG(b, f_bready, s_, ms_, (int)(paired & 0xff));
    return b->ready(ep, paired);
}

__attribute__((used)) int bt_auth(void *ep, u32 str)
{
    bt_state *b = bt_get();
    char a[BT_TXT];
    u32 n;
    BT_T(b);
    n = bt_str(a, (const void *)str);
    BT_LOG(b, f_bauth, s_, ms_, n, a);
    return b->auth(ep, str);
}

__attribute__((used)) int bt_delay(void *ep)
{
    bt_state *b = bt_get();
    BT_T(b);
    BT_LOG(b, f_bdelay, s_, ms_);
    return b->delay(ep);
}

__attribute__((used)) int bt_open(void *ep, u32 ch)
{
    bt_state *b = bt_get();
    BT_T(b);
    BT_LOG(b, f_bopen, s_, ms_, ep ? ((const u32 *)ep)[3] : 0, ch & 0xff);
    return b->open(ep, ch);
}

__attribute__((used)) int bt_close(void *ep, u32 ch)
{
    bt_state *b = bt_get();
    BT_T(b);
    BT_LOG(b, f_bclose, s_, ms_, ep ? ((const u32 *)ep)[3] : 0, ch & 0xff);
    return b->close(ep, ch);
}

/* slot holds PLT0 or the library function, and the function starts with w0 */
static int bt_got_ok(u32 slot, u32 fn, u32 w0)
{
    u32 cur = *(volatile u32 *)slot;
    return (cur == BT_PLT0 || cur == fn) && *(volatile u32 *)fn == w0;
}

static void bt_gal(const struct cfg *c0)
{
    struct cfg *c = (struct cfg *)c0;
    static const u32 got[7] = { BT_GOT_ADDR, BT_GOT_METH, BT_GOT_READY, BT_GOT_AUTH, BT_GOT_DELAY,
                                BT_GOT_OPEN, BT_GOT_CLOSE };
    static const u32 off[7] = { LIB_BT_ADDR, LIB_BT_METH, LIB_BT_READY, LIB_BT_AUTH, LIB_BT_DELAY,
                                LIB_EP_OPENED, LIB_EP_CLOSED };
    static const u32 w0[7] = { 0xe92d47f0u, 0xe92d41f0u, 0xe92d4010u, 0xe92d47f0u, 0xe92d4010u,
                               0xe5c01005u, 0xe5d03004u };
    bt_state *b;
    qnx_timespec ts;
    u32 lib, i;
    if (!c->num[K_BT] || c->bt) return;        /* once per AA process */
    lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    b = (bt_state *)OEM_NEW(sizeof(bt_state));
    if (!b) return;
    for (i = 0; i < sizeof(bt_state); ++i) ((char *)b)[i] = 0;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) b->sec0 = ts.sec;
    b->fd = log_open(0, bt_default_log);
    if (b->fd < 0) return;                     /* no log, no hook, c->bt stays 0 */
    oem_write(b->fd, bt_head, sizeof bt_head - 1);
    for (i = 0; i < 7; ++i)
        if (!*(volatile u32 *)GOT_BT_VTABLE || !bt_got_ok(got[i], lib + off[i], w0[i])) {
            BT_LOG(b, f_berr, (int)i, *(volatile u32 *)got[i]);
            return;
        }
    if (*(volatile u32 *)BT_VT_PAIR != BT_OEM_PAIR || *(volatile u32 *)BT_VT_DISC != BT_OEM_DISC) {
        BT_LOG(b, f_berr, 7, *(volatile u32 *)BT_VT_PAIR);
        return;
    }
    b->addr = (bt_fn1)(lib + LIB_BT_ADDR);
    b->meth = (bt_fn1)(lib + LIB_BT_METH);
    b->ready = (bt_fn1)(lib + LIB_BT_READY);
    b->auth = (bt_fn1)(lib + LIB_BT_AUTH);
    b->delay = (bt_fn0)(lib + LIB_BT_DELAY);
    b->open = (bt_fn1)(lib + LIB_EP_OPENED);
    b->close = (bt_fn1)(lib + LIB_EP_CLOSED);
    c->bt = b;                                 /* before the slots: wrappers read it */
    *(volatile u32 *)BT_GOT_ADDR = (u32)bt_addr;
    *(volatile u32 *)BT_GOT_METH = (u32)bt_meth;
    *(volatile u32 *)BT_GOT_READY = (u32)bt_ready;
    *(volatile u32 *)BT_GOT_AUTH = (u32)bt_auth;
    *(volatile u32 *)BT_GOT_DELAY = (u32)bt_delay;
    *(volatile u32 *)BT_GOT_OPEN = (u32)bt_open;
    *(volatile u32 *)BT_GOT_CLOSE = (u32)bt_close;
    *(volatile u32 *)BT_VT_PAIR = (u32)bt_pair;
    *(volatile u32 *)BT_VT_DISC = (u32)bt_disc;
    BT_LOG(b, f_bbegin, lib, 9);
}
#endif

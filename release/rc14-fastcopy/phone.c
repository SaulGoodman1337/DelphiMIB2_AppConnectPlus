/* RC11 phone trace (issue #10): announce the OEM PhoneStatusEndpoint of
 * libautoreceiver to the phone and log the structure of what it sends.
 * Lengths, states and durations only: no phone number, name or image byte is
 * ever written. Nothing goes to the HMI, DSI, Bluetooth/HFP or the phone
 * (0x8002 / reportAction is never used).
 *
 * Same scheme as the nav trace (nav.c): one object of the OEM class with our
 * static callback object, registered from nav_gal_start (hook 0x11eb94) after
 * the nav service, first free service ID from 9. Ring buffer, try-lock emit()
 * and timestamps are the nav.c ones on a second nav_state instance.
 *
 * Callback, record layout and freeing: features/aa-phone-status/trace/
 * phone_trace.c (emulated against the real handlePhoneStatus, emu_phone.py).
 *
 * Config: phonetrace=0 (default) does nothing: no allocation, thread, file or
 * registration. phonetrace=1 announces the service. phonetrace_log= path,
 * default /sdc1/mods/log/phone.log.
 *
 * PhoneStatusEndpoint (lib, 0x1c bytes): ProtocolEndpointBase +0..+0x10,
 * +0x14 refcount*, +0x18 callback*. addDiscoveryInfo 0x81604 reads only the
 * service id +0xc (empty PhoneStatusService, no options).
 */
#include "phone_trace.c"   /* copy of features/aa-phone-status/trace/phone_trace.c (4f75d2d) */

#define LIB_PHONE_VTABLE 0x1171d8u
#define LIB_PHONE_D1     0x82794u
#define LIB_PHONE_ROUTE  0x820b8u
#define LIB_PHONE_DISC   0x81604u

extern nav_state *phone;          /* aa.ld: zero-filled RW tail */

static const char phone_default_log[] = "/sdc1/mods/log/phone.log";
static const char phone_head[] =
    "# aa-phone v1: s.ms kind fields (RC11 phone trace; lengths only, sig_raw unvalidated)\n";
static const char f_pbegin[] = "B lib=%x gal=%x\n";

/* phone_trace.c output: one complete line including timestamp. */
void trace_put(const char *line, u32 n)
{
    char buf[NAV_LINE];
    nav_state *p = phone;
    u32 i;
    if (!p) return;
    if (n >= NAV_LINE) n = NAV_LINE - 1;
    for (i = 0; i < n; ++i) buf[i] = line[i];
    buf[n] = 0;
    emit(p, buf);
}

u32 trace_now_ms(void)
{
    qnx_timespec ts;
    nav_state *p = phone;
    u32 ms;
    if (!p || oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return 0;
    ms = (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);   /* nsec / 10^6 */
    if (ms > 999) ms = 999;
    return (ts.sec - p->sec0) * 1000u + ms;
}

static void phone_opened(void *ep, unsigned char ch)
{
    nav_state *p = phone;
    ((void (*)(void *, unsigned char))(p->lib + LIB_EP_OPENED))(ep, ch);
    LOG1(p, f_open, ch);
}

static int phone_closed(void *ep, unsigned char ch)
{
    nav_state *p = phone;
    LOG1(p, f_close, ch);
    return ((int (*)(void *, unsigned char))(p->lib + LIB_EP_CLOSED))(ep, ch);
}

/* Logger thread: like nav_main, without a start message. */
THREAD_ENTRY static void *phone_main(void *arg)
{
    nav_state *p = (nav_state *)arg;
    oem_write(p->fd, phone_head, sizeof phone_head - 1);
    for (;;) {
        u32 dropped;
        oem_delay(200);
        dropped = __atomic_exchange_n(&p->dropped, 0, __ATOMIC_RELAXED);
        if (dropped) LOG1(p, f_drop, (int)dropped);
        for (;;) {
            u32 len;
            if (!try_lock(p)) break;
            if (p->tail == p->head) { unlock(p); break; }
            {
                const char *src = p->slot[p->tail & (NAV_SLOTS - 1)];
                for (len = 0; src[len]; ++len) p->out[len] = src[len];
            }
            ++p->tail;
            unlock(p);
            oem_write(p->fd, p->out, len);
        }
    }
    return 0;
}

static nav_state *phone_init(const struct cfg *c)
{
    nav_state *p = (nav_state *)OEM_NEW(sizeof(nav_state));
    const char *path = c->str[S_PHONE_LOG] ? c->str[S_PHONE_LOG] : phone_default_log;
    qnx_timespec ts;
    u32 i;
    if (!p) return 0;
    for (i = 0; i < sizeof(nav_state); ++i) ((char *)p)[i] = 0;
    p->mode = c->num[K_PHONE];
    p->refcount = 0x10000000;     /* never reaches 0: nothing ever deletes */
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) p->sec0 = ts.sec;
    p->fd = OEM_OPEN(path, QNX_LOG_FLAGS, 0644);
    if (p->fd < 0) return 0;      /* no log, no announcement */
    if (oem_pthread_create(&p->tid, 0, phone_main, p) != 0) return 0;
    return p;
}

static void phone_register(nav_state *p, void *gal)
{
    u32 lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    const u32 *ov = (const u32 *)(lib + LIB_PHONE_VTABLE);
    u32 *ep, i, id;
    int ok = 0;
    LOG3(p, f_pbegin, (int)lib, (int)gal, 0);
    if (!(*(volatile u32 *)GOT_BT_VTABLE) || ov[2] != lib + LIB_PHONE_D1 ||
        ov[VT_ROUTE] != lib + LIB_PHONE_ROUTE || ov[VT_DISC] != lib + LIB_PHONE_DISC ||
        !ep_slot_ok(ov[VT_OPENED], lib + LIB_EP_OPENED, AA_EP_OPENED) ||
        !ep_slot_ok(ov[VT_CLOSED], lib + LIB_EP_CLOSED, AA_EP_CLOSED)) {
        LOG0(p, f_vt);
        return;
    }
    ep = (u32 *)OEM_NEW(PHONE_EP_SIZE);
    if (!ep) return;
    p->lib = lib;
    for (i = 0; i < VT_WORDS; ++i) p->vt[i] = ov[i];
    p->vt[VT_OPENED] = (u32)phone_opened;
    p->vt[VT_CLOSED] = (u32)phone_closed;
    for (i = 0; i < PHONE_EP_SIZE / 4; ++i) ep[i] = 0;
    phone_ep_init(ep, lib, (void *)&p->refcount);   /* +0x14 refcount, +0x18 callback */
    ep[0] = (u32)(p->vt + 2);     /* vtable copy, address point */
    ep[2] = (u32)gal;             /* +8 MessageRouter* = GalReceiver* */
    for (id = NAV_FIRST_ID; id <= NAV_LAST_ID && !ok; ++id) {
        ep[3] = id;
        ok = OEM_REGISTER(gal, ep) != 0;
    }
    if (!ok) ep[3] = 0;
    LOG3(p, f_reg, (int)(ok ? ep[3] : 0), ok, 0);
    if (ok) {
        p->gal = gal;
        p->ep = (nav_ep *)ep;
    }
}

static void phone_gal(const struct cfg *c, void *gal)
{
    if (!c->num[K_PHONE]) return;
    if (!phone) phone = phone_init(c);
    if (phone && phone->gal != gal) phone_register(phone, gal);
}

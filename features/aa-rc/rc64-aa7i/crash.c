/* RC22 crash logger. Two parts:
 *
 * 1. Event ring: the video path (decode, zero-copy setup/post/teardown,
 *    flush/uninit, window buffers, copy hook) and the nav route wrapper write
 *    small records (time, kind, 4 words) into a lock-free ring of 512 entries
 *    in RAM. Nothing is written to the card while AA runs normally.
 *
 * 2. Fault handler: SIGSEGV, SIGBUS, SIGILL, SIGFPE and (RC43) SIGABRT are
 *    caught with libc
 *    sigaction. libc is found through the resolved GOT slot of memset
 *    (AndroidAuto 0x17636c) and checked against the device libc.so.3
 *    (sha 76ff9b07..2e9b: memset 0x5c228, sigaction 0x198ec). On a fault the
 *    handler first puts the default action back, then writes to
 *    <card>/mods/log/crash.log: signal, code, fault address and ip from
 *    siginfo, all registers from the ucontext (r0..r15, cpsr), the raw
 *    siginfo/ucontext words, 64 stack words, every word in the next 2 KiB of
 *    stack that points into code (backtrace candidates), the video object and
 *    zero-copy state, which buffer the fault address belongs to, and the whole
 *    event ring, oldest first. Then it returns: the faulting instruction runs
 *    again, faults again with the default action, and procman restarts AA as
 *    before. Only write() and our own hex formatter are used in the handler.
 *
 * libc memset is a leaf function: at a fault inside it, lr is the caller.
 * All ARM code (see qnx build rules). */

#ifndef PIPE_HOST_TEST
#define CR_GOT_MEMSET     0x17636cu
#define CR_LIBC_MEMSET    0x5c228u
#define CR_LIBC_SIGACTION 0x198ecu
#define CR_MEMSET_W0      0xe20110ffu
#define CR_SIGACTION_W0   0xe59fc02cu
#define CR_SIGACTION_W1   0xe1a03001u
#define CR_PTHREAD_SELF   ((int (*)(void))0x104d94)
#define CR_WRITE          ((int (*)(int, const void *, u32))0x104d04)
#define CR_EVENTS 512                 /* power of two */
#define QSA_SIGINFO 0x0002            /* QNX SA_SIGINFO */

enum { EV_DEC = 'D', EV_NOPIC = 'd', EV_OVER = 'O', EV_POST = 'P', EV_ZSET = 'S', EV_ZDOWN = 'T',
       EV_FLUSH = 'F', EV_UNINIT = 'U', EV_WINBUF = 'W', EV_COPY = 'C', EV_NAV = 'N',
       EV_GAL = 'G' };

typedef struct { u32 t, kind, a, b, c, d; } cr_event;

typedef struct {
    int fd;
    u32 libc;
    int armed;                     /* 1 handler installed, <0 reason it is not */
    volatile u32 head;
    void *vobj;                    /* last video object seen by pipeline_decode */
    u32 in_max;                    /* largest in_len after the OEM memcpy */
    u32 dec_n, post_n;
    u32 faults;
    u32 rx_tid[4];                 /* RC25: threads that got rxprio */
    int af_vw;                     /* RC27: last focus state from the VW side (0 none) */
    int af_drop;                   /* RC27: number of states the OEM dropped (sink not ready) */
    volatile u32 cpu_done[2];      /* RC45: bit per thread id < 64 already handled by cpu_pin */
    cr_event ev[CR_EVENTS];
} crash_state;

extern crash_state *crash;         /* aa.ld: last word of the RW tail */

struct qsigaction { void *handler; int flags; u32 mask[2]; };

static u32 now_us(void);
static int log_open(const char *val, const char *name);

__attribute__((target("arm"), noinline)) static void EV(u32 kind, u32 a, u32 b, u32 c, u32 d)
{
    crash_state *s = crash;
    cr_event *e;
    if (!s) return;
    e = &s->ev[__atomic_fetch_add(&s->head, 1, __ATOMIC_RELAXED) & (CR_EVENTS - 1)];
    e->kind = 0;                   /* torn record shows as kind 0 */
    e->t = now_us();
    e->a = a; e->b = b; e->c = c; e->d = d;
    __atomic_store_n(&e->kind, kind | (u32)(CR_PTHREAD_SELF() & 0xff) << 8, __ATOMIC_RELEASE);
}

static void cr_dec(void *o, u32 in_len, u32 in_cap, u32 in, u32 len)
{
    crash_state *s = crash;
    if (!s) return;
    s->vobj = o;
    ++s->dec_n;
    if (in_len > s->in_max) s->in_max = in_len;
    if (in_len > in_cap) EV(EV_OVER, in_len, in_cap, in, len);
}

static void cr_post(void)
{
    if (crash) ++crash->post_n;
}

/* ---- handler side: no libc except write ---- */

static const char cr_hex[] = "0123456789abcdef";

static char *cr_x(char *p, u32 v)
{
    int i;
    for (i = 28; i >= 0; i -= 4) *p++ = cr_hex[(v >> i) & 15];
    return p;
}

static char *cr_s(char *p, const char *s)
{
    while (*s) *p++ = *s++;
    return p;
}

static void cr_out(crash_state *s, const char *b, char *p)
{
    *p++ = '\n';
    CR_WRITE(s->fd, b, (u32)(p - b));
}

static int cr_code(u32 v)
{
    return (v >= 0x100000u && v < 0x175000u) || (v >= 0x200000u && v < 0x208000u) ||
           (v >= 0x1000000u && v < 0x1080000u) || (v >= 0x78000000u && v < 0x78400000u);
}

static int cr_in(u32 a, const void *base, u32 len)
{
    return base && a >= (u32)base && a - (u32)base < len + 0x10000u;   /* also 64 KiB behind */
}

typedef int (*cr_sigaction_t)(int, const struct qsigaction *, struct qsigaction *);

__attribute__((target("arm"), noinline)) static void crash_handler(int sig, const u32 *si, u32 *uc)
{
    crash_state *s = crash;
    struct qsigaction dfl;
    char b[200], *p;
    u32 i, k, base = 6, ip, sp, n;
    const u32 *st;
    dfl.handler = 0; dfl.flags = 0; dfl.mask[0] = dfl.mask[1] = 0;
    if (!s) return;
    ((cr_sigaction_t)(s->libc + CR_LIBC_SIGACTION))(sig, &dfl, 0);   /* next fault: default action */
    ++s->faults;
    lb_crash_flush(CR_WRITE);      /* RC45: lines still in the log ring go out first */
    if (s->fd < 0) return;
    ip = si ? si[4] : 0;
    /* QNX ucontext: uc_link, uc_sigmask[2], uc_stack[3], then gpr[17] at word 6.
     * Self-check: gpr[15] must be the fault ip, otherwise search for it. */
    if (uc && ip && uc[base + 15] != ip)
        for (i = 0; i < 40; ++i) if (uc[i] == ip && i >= 15) { base = i - 15; break; }

    p = cr_s(b, "#CRASH sig="); p = cr_x(p, (u32)sig);
    p = cr_s(p, " code="); p = cr_x(p, si ? si[1] : 0);
    p = cr_s(p, " fltno="); p = cr_x(p, si ? si[3] : 0);
    p = cr_s(p, " ip="); p = cr_x(p, ip);
    p = cr_s(p, " addr="); p = cr_x(p, si ? si[5] : 0);
    p = cr_s(p, " tid="); p = cr_x(p, (u32)CR_PTHREAD_SELF());
    p = cr_s(p, " t="); p = cr_x(p, now_us());
    p = cr_s(p, " gpr@"); p = cr_x(p, base);
    cr_out(s, b, p);
    if (si) {
        p = cr_s(b, "siginfo");
        for (i = 0; i < 8; ++i) { *p++ = ' '; p = cr_x(p, si[i]); }
        cr_out(s, b, p);
    }
    if (!uc) return;
    for (k = 0; k < 2; ++k) {
        p = cr_s(b, k ? "uc+20" : "uc+00");
        for (i = 0; i < 16; ++i) { *p++ = ' '; p = cr_x(p, uc[k * 16 + i]); }
        cr_out(s, b, p);
    }
    for (k = 0; k < 17; k += 4) {
        p = b;
        for (i = k; i < k + 4 && i < 17; ++i) {
            static const char *const rn[17] = {"r0", "r1", "r2", "r3", "r4", "r5", "r6", "r7", "r8",
                                               "r9", "r10", "r11", "r12", "sp", "lr", "pc", "cpsr"};
            p = cr_s(p, rn[i]); *p++ = '='; p = cr_x(p, uc[base + i]); *p++ = ' ';
        }
        cr_out(s, b, p);
    }
    sp = uc[base + 13];
    p = cr_s(b, "# lr is the caller when ip is in memset (libc+5c228..5c2bc): lr-libc=");
    p = cr_x(p, uc[base + 14] - s->libc);
    cr_out(s, b, p);

    /* video object (offsets see pipeline.c video_obj) and zero copy */
    if (s->vobj) {
        const u32 *o = (const u32 *)s->vobj;
        static const char *const vn[13] = {"ready", "w", "h", "proxy", "in", "out1", "out2", "in_cap",
                                           "cap1", "cap2", "counter", "unk2c", "in_len"};
        p = cr_s(b, "vobj="); p = cr_x(p, (u32)o);
        for (i = 0; i < 13; ++i) { *p++ = ' '; p = cr_s(p, vn[i]); *p++ = '='; p = cr_x(p, o[i]); }
        cr_out(s, b, p);
        {
            u32 a = si ? si[5] : 0, r3 = uc[base + 3];
            p = cr_s(b, "addr in:");
            if (cr_in(a, (void *)o[4], o[7]) || cr_in(r3, (void *)o[4], o[7])) p = cr_s(p, " INPUT");
            if (cr_in(a, (void *)o[5], o[8]) || cr_in(r3, (void *)o[5], o[8])) p = cr_s(p, " OUT1");
            if (cr_in(a, (void *)o[6], o[9]) || cr_in(r3, (void *)o[6], o[9])) p = cr_s(p, " OUT2");
            cr_out(s, b, p);
        }
    }
    p = cr_s(b, "zc state="); p = cr_x(p, (u32)zc.state);
    p = cr_s(p, " step="); p = cr_x(p, (u32)zc.step);
    p = cr_s(p, " lib="); p = cr_x(p, zc.lib);
    p = cr_s(p, " buf="); p = cr_x(p, (u32)zc.buf[0]); *p++ = ','; p = cr_x(p, (u32)zc.buf[1]);
    p = cr_s(p, " next="); p = cr_x(p, zc.next);
    p = cr_s(p, " in_max="); p = cr_x(p, s->in_max);
    p = cr_s(p, " dec="); p = cr_x(p, s->dec_n);
    p = cr_s(p, " post="); p = cr_x(p, s->post_n);
    p = cr_s(p, " win="); p = cr_x(p, *(volatile u32 *)AA_WINDOW);
    cr_out(s, b, p);

    /* stack: 64 raw words, then code pointers in the next 2 KiB */
    if (sp && !(sp & 3)) {
        st = (const u32 *)sp;
        for (k = 0; k < 64; k += 8) {
            p = cr_s(b, "sp+"); p = cr_x(p, k * 4); *p++ = ':';
            for (i = k; i < k + 8; ++i) { *p++ = ' '; p = cr_x(p, st[i]); }
            cr_out(s, b, p);
        }
        p = cr_s(b, "bt:");
        n = 0;
        k = 0;
        for (i = 0; i < 512 && n < 24; ++i)
            if (cr_code(st[i])) {
                *p++ = ' '; p = cr_x(p, i * 4); *p++ = '='; p = cr_x(p, st[i]);
                ++n;
                if (++k == 6) { cr_out(s, b, p); p = cr_s(b, "bt:"); k = 0; }
            }
        cr_out(s, b, p);
    }

    /* event ring, oldest first */
    n = s->head;
    p = cr_s(b, "# events (t_us kind tid a b c d), head="); p = cr_x(p, n);
    cr_out(s, b, p);
    for (i = n > CR_EVENTS ? n - CR_EVENTS : 0; i != n; ++i) {
        const cr_event *e = &s->ev[i & (CR_EVENTS - 1)];
        u32 kd = e->kind;
        if (!kd) continue;
        p = cr_x(b, e->t); *p++ = ' ';
        *p++ = (char)(kd & 0xff); *p++ = ' ';
        p = cr_x(p, kd >> 8);
        *p++ = ' '; p = cr_x(p, e->a); *p++ = ' '; p = cr_x(p, e->b);
        *p++ = ' '; p = cr_x(p, e->c); *p++ = ' '; p = cr_x(p, e->d);
        cr_out(s, b, p);
    }
    p = cr_s(b, "#END");
    cr_out(s, b, p);
}

static const char cr_log[] = "crash.log";
static const char cr_fmt[] = "# aa-crash v1 armed=%d libc=%x fd=%d (RC22)\n";
/* SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGABRT (QNX numbers). SIGABRT since RC43:
 * on 2026-12-02 08:20:52 AndroidAuto ended with exit status 134 (128+6) after a
 * failed re-link ("Encounted fatal error on write") and crash.log stayed empty.
 * abort() comes from 190 call sites in AndroidAuto (C++ runtime checks) and
 * from the library. For SIGABRT siginfo has no fault ip: pc/lr in the ucontext
 * are inside libc (raise/abort), the caller is in the "bt:" lines. The handler
 * puts the default action back first, so abort() ends the process as before
 * and procman restarts AA. */
#define CR_NSIGS 5
static const int cr_sigs[CR_NSIGS] = {11, 10, 4, 8, 6};

/* Once per process, from nav_gal_start (before the session starts). */
__attribute__((target("arm"), noinline)) static void crash_init(void)
{
    crash_state *s;
    struct qsigaction sa;
    u32 m, i;
    char line[96];
    int n;
    if (crash) return;
    s = (crash_state *)OEM_NEW(sizeof(crash_state));
    if (!s) return;
    for (i = 0; i < sizeof(crash_state); ++i) ((char *)s)[i] = 0;
    s->fd = log_open_raw(0, cr_log);   /* RC45: never through the log ring */
    m = *(volatile u32 *)CR_GOT_MEMSET;
    s->libc = m - CR_LIBC_MEMSET;
    if (m < 0x1000000u || (s->libc & 0xfffu)) s->armed = -1;
    else if (*(volatile u32 *)m != CR_MEMSET_W0) s->armed = -2;
    else if (*(volatile u32 *)(s->libc + CR_LIBC_SIGACTION) != CR_SIGACTION_W0 ||
             *(volatile u32 *)(s->libc + CR_LIBC_SIGACTION + 4) != CR_SIGACTION_W1) s->armed = -3;
    else if (s->fd < 0) s->armed = -4;
    crash = s;                     /* ring runs even when the handler is not installed */
    if (s->armed == 0) {
        sa.handler = (void *)crash_handler;
        sa.flags = QSA_SIGINFO;
        sa.mask[0] = sa.mask[1] = 0;
        s->armed = 1;
        for (i = 0; i < CR_NSIGS; ++i)
            if (((cr_sigaction_t)(s->libc + CR_LIBC_SIGACTION))(cr_sigs[i], &sa, 0) != 0) s->armed = -5;
    }
    if (s->fd >= 0) {
        n = oem_snprintf(line, sizeof line, cr_fmt, s->armed, s->libc, s->fd);
        if (n > 0 && n < (int)sizeof line) oem_write(s->fd, line, (u32)n);
    }
}

/* RC25 rxprio: the phone's audio reaches the DSP from the library thread that
 * calls the AA audio sink callbacks (AudioSink::handleDataAvailable ->
 * IAudioSinkCallbacks slot +0xc). That is the USB receive/route path, which
 * runs at the inherited default priority. With rxprio=10..40 the first audio
 * callback in each such thread raises it to that fixed SCHED_RR priority, so
 * busy video/render threads (prio=21) cannot delay the audio enough for the
 * DSP to run dry (rare crackles/dropouts while driving). pthread_setschedparam
 * is not imported by AndroidAuto: it is taken from the libc found by
 * crash_init (libc.so.3 sha 76ff9b07.., 0x202f0, first words checked).
 * One line per thread in crash.log: "# rxprio tid=.. old=policy/prio new=.. rc=..". */
#define CR_LIBC_SETSCHED   0x202f0u
#define CR_SETSCHED_W0     0xe1a0c001u
#define CR_SETSCHED_W1     0xe1a03002u
#define CR_GETSCHED        ((int (*)(int, int *, u32 *))0x105010)
#define CR_SCHED_RR 2
typedef int (*cr_setsched_t)(int, int, const u32 *);
static const char rx_fmt[] = "# rxprio tid=%d old=%d/%d new=%d rc=%d\n";

/* RC45 cpu=1|2: the AA threads that do the work (video decode, render, the
 * library's receive/audio threads) are bound to one core: cpu=1 the second
 * core (run mask 2), cpu=2 the first (run mask 1). The HMI (j9) and the touch
 * path get the other core from the SD script mods/cpupin/cpupin.sh, which
 * reads the same key. ThreadCtl(_NTO_TCTL_RUNMASK = 4, mask) binds the calling
 * thread only, so it is called once per thread from the hooks these threads
 * pass anyway (pipeline_decode, render, audio sink callback, routeMessage).
 * ThreadCtl is not imported by AndroidAuto: libc.so.3 +0x38884 (first words
 * checked), libc base from crash_init. One line per thread in crash.log:
 * "# cpu tid=.. mask=.. rc=..". */
#define CR_LIBC_THREADCTL 0x38884u
#define CR_THREADCTL_W0   0xe92d4000u
#define CR_THREADCTL_W1   0xe3a0c034u
#define QNX_TCTL_RUNMASK  4
typedef int (*cr_threadctl_t)(int, void *);
static const char cpu_fmt[] = "# cpu tid=%d mask=%x rc=%d\n";

__attribute__((used, noinline)) static void cpu_pin(void)
{
    crash_state *s = crash;
    int cpu = cfg_get()->num[K_CPU], tid, rc, n;
    u32 bit, mask;
    char line[64];
    if (!cpu || !s || !s->libc || s->armed == -1 || s->armed == -2) return;
    tid = CR_PTHREAD_SELF();
    if (tid < 0 || tid >= 64) return;
    bit = 1u << (tid & 31);
    if (s->cpu_done[tid >> 5] & bit) return;
    if (__atomic_fetch_or(&s->cpu_done[tid >> 5], bit, __ATOMIC_SEQ_CST) & bit) return;
    mask = cpu == 2 ? 1u : 2u;
    if (*(volatile u32 *)(s->libc + CR_LIBC_THREADCTL) != CR_THREADCTL_W0 ||
        *(volatile u32 *)(s->libc + CR_LIBC_THREADCTL + 4) != CR_THREADCTL_W1) rc = -100;
    else rc = ((cr_threadctl_t)(s->libc + CR_LIBC_THREADCTL))(QNX_TCTL_RUNMASK, (void *)mask);
    if (s->fd >= 0) {
        n = oem_snprintf(line, sizeof line, cpu_fmt, tid, mask, rc);
        if (n > 0 && n < (int)sizeof line) oem_write_raw(s->fd, line, (u32)n);
    }
}

__attribute__((used, noinline)) void rx_prio(void)
{
    cpu_pin();                                /* RC45 */
    crash_state *s = crash;
    int prio = cfg_get()->num[K_RXPRIO], tid, policy = -1, rc, n, i;
    u32 param[16];
    char line[80];
    if (!prio || !s || !(s->armed == 1 || s->armed == -4 || s->armed == -5)) return;
    tid = CR_PTHREAD_SELF();
    for (i = 0; i < 4; ++i) {
        if (s->rx_tid[i] == (u32)tid) return;
        if (!s->rx_tid[i]) break;
    }
    if (i == 4) return;                       /* four threads done: nothing more */
    s->rx_tid[i] = (u32)tid;
    for (n = 0; n < 16; ++n) param[n] = 0;
    CR_GETSCHED(tid, &policy, param);
    n = (int)param[0];
    if (*(volatile u32 *)(s->libc + CR_LIBC_SETSCHED) != CR_SETSCHED_W0 ||
        *(volatile u32 *)(s->libc + CR_LIBC_SETSCHED + 4) != CR_SETSCHED_W1) {
        rc = -100;
    } else {
        param[0] = (u32)prio;
        rc = ((cr_setsched_t)(s->libc + CR_LIBC_SETSCHED))(tid, CR_SCHED_RR, param);
    }
    EV('R', (u32)tid, (u32)n, (u32)prio, (u32)rc);
    if (s->fd >= 0) {
        int k = oem_snprintf(line, sizeof line, rx_fmt, tid, policy, n, prio, rc);
        if (k > 0 && k < (int)sizeof line) oem_write(s->fd, line, (u32)k);
    }
}

/* vtable slot +0xc of AaMediaAudioSinkCallbacks (0x175d7c -> 0x1276fc) and
 * AaGuidAudioSinkCallbacks (0x175de4 -> 0x128b84): rx_prio, then the OEM
 * callback with all arguments (registers and stack) untouched. */
#define RX_WRAP(name, target) \
    __attribute__((naked, used)) void name(void) { \
        __asm__ volatile("push {r0, r1, r2, r3, r12, lr}\n\tbl rx_prio\n\tpop {r0, r1, r2, r3, r12, lr}\n\t" \
                         "movw r12, #:lower16:" #target "\n\tmovt r12, #:upper16:" #target "\n\tbx r12\n"); }
/* RC63: both data callbacks first let sysaudio.c mix the system sound into the PCM
 * (stack after the push: +24 shared_ptr *, +28 data, +32 len). */
__attribute__((naked, used)) void rx_media_data(void)
{
    __asm__ volatile("push {r0, r1, r2, r3, r12, lr}\n\tldr r0, [sp, #28]\n\tldr r1, [sp, #32]\n\tbl sa_mix_media\n\tbl rx_prio\n\tpop {r0, r1, r2, r3, r12, lr}\n\t"
                     "movw r12, #:lower16:0x1276fc\n\tmovt r12, #:upper16:0x1276fc\n\tbx r12\n");
}
/* RC56: the guidance callback also stamps the prompt (gd_mark, focus.c) */
__attribute__((naked, used)) void rx_guid_data(void)
{
    __asm__ volatile("push {r0, r1, r2, r3, r12, lr}\n\tbl gd_mark\n\tldr r0, [sp, #28]\n\tldr r1, [sp, #32]\n\tbl sa_mix_guid\n\tbl rx_prio\n\tpop {r0, r1, r2, r3, r12, lr}\n\t"
                     "movw r12, #:lower16:0x128b84\n\tmovt r12, #:upper16:0x128b84\n\tbx r12\n");
}
#else
#define EV(k, a, b, c, d) ((void)0)
#endif

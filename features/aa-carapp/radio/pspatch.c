/*
 * pspatch - RAM-only Bluetooth PAN enable for the MIB2 Delphi PhoneServer
 * (MST2_EU_VW_P0879D, PhoneServer SOP4.1). Writes ONLY into the address
 * space of the running PhoneServer process via /proc/<pid>/as. No file on
 * flash is touched, nothing survives a restart (AP protection unaffected).
 *
 * Every write is guarded: the build signature string and the exact original
 * bytes must match this firmware, otherwise nothing is written.
 *
 * What it changes (addresses from static analysis of PhoneServer):
 *  P1 data  0x004ce81c  ALPS-function -> DSI profile table, entry for
 *                       bit 19 (PANU): 0 -> SERVICETYPE_PAN_USER (0x100000),
 *                       so updateSupportedBTProfiles reports PAN.
 *  P2 hook  0x0031b188  DSI service -> ALPS function conversion (fn
 *                       0x31b0cc) has no PAN case. v2: the code is NOT
 *                       written any more (procfs refuses writes to text with
 *                       EFAULT "Server fault on msg pass" on this firmware).
 *                       Instead "pspatch hook" stays attached as debugger
 *                       with ONE execution breakpoint at 0x31b188. When it
 *                       hits, the stack result [sp+0x14] gets ALPS PANU
 *                       (0x80000) if the DSI input [sp+0xc] asks for
 *                       PAN_NAP/PAN_USER, r3 = result, pc = 0x31b18c (the
 *                       emulated ldr), and PhoneServer runs on. Only stack
 *                       data and registers change. Killing the hook (TERM)
 *                       removes the breakpoint and detaches.
 *  P3 bss   0x004cec00  enabledFunctions_ |= 0x80000 (PANU requested at the
 *           0x00503040  next service reconfiguration), disabledFunctions
 *                       &= ~0x80000. The reconfiguration is triggered by
 *                       DSIBluetooth.requestSetA2DPUserSetting (hmi-ext).
 *
 *   pspatch check   read-only: pid, signature, state of P1..P3, values
 *   pspatch probe   check + writes the unchanged original word back to one
 *                   code address (tests whether code is writable, no change)
 *   pspatch apply   apply P1 + P3 (saves P3 originals to the state file)
 *   pspatch hook    P2 as debugger breakpoint (runs until TERM, log stdout)
 *   pspatch undo    restore P1 and P3 from the state file (stop hook first)
 *
 * Build: radio/build.sh (ntoarmv7-gcc, -marm).
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#ifdef __QNX__
#include <devctl.h>
#include <sys/procfs.h>
#include <sys/debug.h>
#include <sys/fault.h>
#include <signal.h>
#include <time.h>
/* not in the 6.5 headers: fault sets use the sigset bit layout (bit fltno-1), as in gdb/pdebug */
#ifndef premptyset
#define premptyset(s) memset((s), 0, sizeof *(s))
#define praddset(s, f) sigaddset((sigset_t *)(void *)(s), (f))
#endif
#endif

#define STATE_DEF "/ramdisk/sdmods/aaapp/pspatch.state"
static const char *STATE = STATE_DEF;

#define SIG_ADDR 0x004b68c4u
static const char SIG[] = "updateSupportedBTProfiles 0x%x";

#define P1_ADDR 0x004ce81cu
#define P1_OLD  0x00000000u
#define P1_NEW  0x00100000u

#define P2_ADDR 0x0031b188u
static const unsigned P2_OLD[7] = {
    0xe59d3014, 0xe3530000, 0x1a000017, 0xebf8fc20, 0xe1a03000, 0xe593301c, 0xe3a00000 };
static const unsigned P2_NEW[7] = {
    0xe59d300c, 0xe3130701, 0x03130601, 0xe59d3014, 0x13833702, 0xe58d3014, 0xea000013 };

#define P2_IN_OFF  0x0c   /* [sp+0xc]  DSI service bits (fn argument r0) */
#define P2_RES_OFF 0x14   /* [sp+0x14] ALPS function bits (result) */
#define DSI_PAN    (0x00040000u | 0x00100000u) /* SERVICETYPE_PAN_NAP | _PAN_USER */

#define EN_ADDR  0x004cec00u
#define DIS_ADDR 0x00503040u
#define PANU     0x00080000u

static int find_pid(void)
{
#ifndef __QNX__
    return getenv("PSPATCH_AS") ? 1 : -1;
#else
    DIR *d = opendir("/proc");
    struct dirent *e;
    int found = -1;
    if (!d) return -1;
    while ((e = readdir(d)) != NULL) {
        char p[64];
        int fd;
        struct { procfs_debuginfo i; char buf[256]; } m;
        if (e->d_name[0] < '1' || e->d_name[0] > '9') continue;
        snprintf(p, sizeof p, "/proc/%s/as", e->d_name);
        fd = open(p, O_RDONLY);
        if (fd < 0) continue;
        memset(&m, 0, sizeof m);
        if (devctl(fd, DCMD_PROC_MAPDEBUG_BASE, &m, sizeof m, 0) == EOK) {
            const char *b = strrchr(m.i.path, '/');
            b = b ? b + 1 : m.i.path;
            if (strcmp(b, "PhoneServer") == 0) found = atoi(e->d_name);
        }
        close(fd);
        if (found > 0) break;
    }
    closedir(d);
    return found;
#endif
}

static int rd(int fd, unsigned addr, void *buf, int n)
{
    if (lseek(fd, (off_t)addr, SEEK_SET) == -1) return -1;
    return read(fd, buf, n) == n ? 0 : -1;
}

static int wr(int fd, unsigned addr, const void *buf, int n)
{
    if (lseek(fd, (off_t)addr, SEEK_SET) == -1) return -1;
    return write(fd, buf, n) == n ? 0 : -1;
}

static unsigned rd32(int fd, unsigned addr, int *err)
{
    unsigned v = 0;
    if (rd(fd, addr, &v, 4)) *err = 1;
    return v;
}

/* 0 = original, 1 = patched, -1 = unknown bytes (wrong firmware) */
static int p2_state(int fd)
{
    unsigned cur[7];
    if (rd(fd, P2_ADDR, cur, sizeof cur)) return -1;
    if (memcmp(cur, P2_OLD, sizeof cur) == 0) return 0;
    if (memcmp(cur, P2_NEW, sizeof cur) == 0) return 1;
    return -1;
}

static int p1_state(int fd)
{
    int err = 0;
    unsigned v = rd32(fd, P1_ADDR, &err);
    if (err) return -1;
    return v == P1_OLD ? 0 : v == P1_NEW ? 1 : -1;
}

static const char *st(int s) { return s == 0 ? "original" : s == 1 ? "gepatcht" : "UNBEKANNT"; }

static int report(int fd, int pid)
{
    char sig[sizeof SIG];
    int err = 0, sigok, s1, s2;
    unsigned en, dis;
    memset(sig, 0, sizeof sig);
    sigok = rd(fd, SIG_ADDR, sig, sizeof SIG - 1) == 0 && memcmp(sig, SIG, sizeof SIG - 1) == 0;
    s1 = p1_state(fd);
    s2 = p2_state(fd);
    en = rd32(fd, EN_ADDR, &err);
    dis = rd32(fd, DIS_ADDR, &err);
    printf("pid=%d\n", pid);
    printf("signatur=%s\n", sigok ? "ok" : "FALSCH (andere Firmware, nichts wird geschrieben)");
    printf("p1_tabelle=%s\n", st(s1));
    printf("p2_code=%s\n", st(s2));
    if (err) printf("p3=lesefehler\n");
    else printf("p3 enabled=0x%08x disabled=0x%08x panu_angefragt=%s\n", en, dis,
                (en != 0xffffffffu && (en & PANU) && !(dis & PANU)) ? "ja" : "nein");
    return sigok && s1 >= 0 && s2 >= 0 && !err ? 0 : 1;
}


#ifdef __QNX__
static volatile sig_atomic_t quit;
static void on_sig(int s) { (void)s; quit = 1; }

static void stamp(const char *what)
{
    time_t t = time(NULL);
    struct tm *tm = localtime(&t);
    char b[32];
    strftime(b, sizeof b, "%Y-%m-%d %H:%M:%S", tm);
    printf("%s [pspatch hook] %s\n", b, what);
    fflush(stdout);
}

static int hook_run(int fd)
{
    procfs_run run;
    memset(&run, 0, sizeof run);
    run.flags = _DEBUG_RUN_FAULT | _DEBUG_RUN_TRACE | _DEBUG_RUN_CLRFLT;
    premptyset(&run.fault);
    praddset(&run.fault, FLTBPT);
    sigemptyset(&run.trace);         /* signals reach PhoneServer as usual */
    return devctl(fd, DCMD_PROC_RUN, &run, sizeof run, 0);
}

static void hook_detach(int fd)
{
    procfs_break b;
    procfs_status st;
    devctl(fd, DCMD_PROC_STOP, &st, sizeof st, 0);
    memset(&b, 0, sizeof b);
    b.type = _DEBUG_BREAK_EXEC;
    b.addr = P2_ADDR;
    b.size = -1;                     /* remove */
    devctl(fd, DCMD_PROC_BREAK, &b, sizeof b, 0);
    {
        procfs_run r;
        memset(&r, 0, sizeof r);
        r.flags = _DEBUG_RUN_CLRFLT | _DEBUG_RUN_FAULT | _DEBUG_RUN_TRACE;
        premptyset(&r.fault);
        sigemptyset(&r.trace);
        devctl(fd, DCMD_PROC_RUN, &r, sizeof r, 0);
    }
}

/* P2 as breakpoint: returns only on TERM/INT or when PhoneServer is gone */
static int hook(int fd)
{
    procfs_break b;
    procfs_status st;
    struct sigaction sa;
    unsigned hits = 0, pan = 0;
    char m[160];

    memset(&sa, 0, sizeof sa);
    sa.sa_handler = on_sig;          /* no SA_RESTART: interrupts WAITSTOP */
    sigaction(SIGTERM, &sa, NULL);
    sigaction(SIGINT, &sa, NULL);
    sigaction(SIGHUP, &sa, NULL);

    memset(&st, 0, sizeof st);
    if (devctl(fd, DCMD_PROC_STOP, &st, sizeof st, 0) != EOK) {
        snprintf(m, sizeof m, "FEHLER stop: %s", strerror(errno)); stamp(m); return 5;
    }
    memset(&b, 0, sizeof b);
    b.type = _DEBUG_BREAK_EXEC;
    b.addr = P2_ADDR;
    b.size = 0;
    if (devctl(fd, DCMD_PROC_BREAK, &b, sizeof b, 0) != EOK) {
        snprintf(m, sizeof m, "FEHLER breakpoint: %s", strerror(errno)); stamp(m);
        hook_run(fd);
        return 5;
    }
    if (hook_run(fd) != EOK) {
        snprintf(m, sizeof m, "FEHLER run: %s", strerror(errno)); stamp(m);
        hook_detach(fd);
        return 5;
    }
    stamp("aktiv: Breakpoint 0x31b188 gesetzt, PhoneServer laeuft");

    while (!quit) {
        procfs_greg g;
        int sz = 0;
        unsigned sp, in, res;
        int tid;

        memset(&st, 0, sizeof st);
        if (devctl(fd, DCMD_PROC_WAITSTOP, &st, sizeof st, 0) != EOK) {
            if (errno == EINTR) continue;
            snprintf(m, sizeof m, "Ende: waitstop %s (PhoneServer weg?)", strerror(errno)); stamp(m);
            return 6;
        }
        if (st.why != _DEBUG_WHY_FAULTED || st.what != FLTBPT || (unsigned)st.ip != P2_ADDR) {
            snprintf(m, sizeof m, "fremder Halt why=%d what=%d ip=0x%x - weiter", st.why, st.what, (unsigned)st.ip);
            stamp(m);
            hook_run(fd);
            continue;
        }
        tid = st.tid;
        devctl(fd, DCMD_PROC_CURTHREAD, &tid, sizeof tid, 0);
        if (devctl(fd, DCMD_PROC_GETGREG, &g, sizeof g, &sz) != EOK) {
            stamp("FEHLER getgreg - Hook wird entfernt");
            break;
        }
        sp = g.arm.gpr[ARM_REG_SP];
        {
            int err = 0;
            in = rd32(fd, sp + P2_IN_OFF, &err);
            res = rd32(fd, sp + P2_RES_OFF, &err);
            if (err) { stamp("FEHLER Stack lesen - Hook wird entfernt"); break; }
        }
        hits++;
        if ((in & DSI_PAN) && !(res & PANU)) {
            res |= PANU;
            if (wr(fd, sp + P2_RES_OFF, &res, 4)) { stamp("FEHLER Stack schreiben - Hook wird entfernt"); break; }
            pan++;
        }
        /* emulate "ldr r3, [sp, #0x14]" and continue behind the breakpoint */
        g.arm.gpr[ARM_REG_R3] = res;
        g.arm.gpr[ARM_REG_PC] = P2_ADDR + 4;
        if (devctl(fd, DCMD_PROC_SETGREG, &g, sizeof g, 0) != EOK) { stamp("FEHLER setgreg - Hook wird entfernt"); break; }
        if (hook_run(fd) != EOK) { stamp("FEHLER run - Hook wird entfernt"); break; }
        snprintf(m, sizeof m, "Treffer %u: DSI 0x%x -> ALPS 0x%x%s", hits, in, res,
                 (in & DSI_PAN) ? " (PAN -> PANU)" : "");
        stamp(m);
    }
    hook_detach(fd);
    snprintf(m, sizeof m, "beendet, Breakpoint entfernt (Treffer %u, davon PAN %u)", hits, pan);
    stamp(m);
    return 0;
}
#endif

int main(int argc, char **argv)
{
    const char *cmd = argc > 1 ? argv[1] : "check";
    char p[64];
    int pid, fd, rc;

    if (getenv("PSPATCH_STATE")) STATE = getenv("PSPATCH_STATE"); /* host test */
    pid = find_pid();
    if (pid <= 0) {
        printf("FEHLER PhoneServer-Prozess nicht gefunden\n");
        return 2;
    }
    snprintf(p, sizeof p, "/proc/%d/as", pid);
    if (getenv("PSPATCH_AS")) snprintf(p, sizeof p, "%s", getenv("PSPATCH_AS")); /* host test */
    fd = open(p, strcmp(cmd, "check") == 0 ? O_RDONLY : O_RDWR);
    if (fd < 0) {
        printf("FEHLER open %s: %s\n", p, strerror(errno));
        return 2;
    }
    rc = report(fd, pid);
    if (strcmp(cmd, "check") == 0) return rc;
    if (rc) {
        printf("FEHLER Firmware passt nicht oder Lesefehler - nichts geschrieben\n");
        return 3;
    }

    if (strcmp(cmd, "probe") == 0) {
        unsigned w;
        int err = 0;
        w = rd32(fd, P2_ADDR + 24, &err);
        if (err || wr(fd, P2_ADDR + 24, &w, 4)) {
            printf("probe=FEHLER Code nicht beschreibbar: %s\n", strerror(errno));
            return 4;
        }
        printf("probe=ok (Code beschreibbar, nichts geaendert)\n");
        return 0;
    }

#ifdef __QNX__
    if (strcmp(cmd, "hook") == 0) {
        setvbuf(stdout, NULL, _IOLBF, 0);
        return hook(fd);
    }
#endif

    if (strcmp(cmd, "apply") == 0) {
        int err = 0;
        unsigned en = rd32(fd, EN_ADDR, &err), dis = rd32(fd, DIS_ADDR, &err), v;
        FILE *f;
        if (err) return 3;
        if (p1_state(fd) == 0) {
            v = P1_NEW;
            if (wr(fd, P1_ADDR, &v, 4)) { printf("FEHLER P1: %s\n", strerror(errno)); return 4; }
        }
        /* P2 is the breakpoint hook (pspatch hook), no code write */
        f = fopen(STATE, "r");
        if (f) fclose(f); /* keep the first saved originals */
        else if ((f = fopen(STATE, "w")) != NULL) {
            fprintf(f, "%x %x\n", en, dis);
            fclose(f);
        }
        if (en != 0xffffffffu && !(en & PANU)) {
            v = en | PANU;
            if (wr(fd, EN_ADDR, &v, 4)) { printf("FEHLER P3a: %s\n", strerror(errno)); return 4; }
        }
        if (dis & PANU) {
            v = dis & ~PANU;
            if (wr(fd, DIS_ADDR, &v, 4)) { printf("FEHLER P3b: %s\n", strerror(errno)); return 4; }
        }
        if (en == 0xffffffffu) printf("hinweis=enabledFunctions noch nicht gesetzt (Bluetooth noch nicht gestartet?)\n");
        printf("OK gepatcht\n");
        report(fd, pid);
        return 0;
    }

    if (strcmp(cmd, "undo") == 0) {
        unsigned v = P1_OLD, en, dis;
        FILE *f;
        if (p2_state(fd) == 1 && wr(fd, P2_ADDR, P2_OLD, sizeof P2_OLD)) printf("FEHLER P2: %s\n", strerror(errno));
        if (p1_state(fd) == 1 && wr(fd, P1_ADDR, &v, 4)) printf("FEHLER P1: %s\n", strerror(errno));
        f = fopen(STATE, "r");
        if (f) {
            if (fscanf(f, "%x %x", &en, &dis) == 2) {
                int err = 0;
                unsigned cen = rd32(fd, EN_ADDR, &err), cdis = rd32(fd, DIS_ADDR, &err);
                /* only take back the PANU bit, keep anything PhoneServer changed since */
                if (!err && !(en & PANU)) { cen &= ~PANU; wr(fd, EN_ADDR, &cen, 4); }
                if (!err && (dis & PANU)) { cdis |= PANU; wr(fd, DIS_ADDR, &cdis, 4); }
            }
            fclose(f);
            unlink(STATE);
        }
        printf("OK zurueckgesetzt (wirkt nach Bluetooth aus/an oder Neustart vollstaendig)\n");
        report(fd, pid);
        return 0;
    }

    printf("pspatch check|probe|apply|hook|undo\n");
    return 1;
}

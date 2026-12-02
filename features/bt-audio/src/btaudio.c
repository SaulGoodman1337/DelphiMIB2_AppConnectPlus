/*
 * btaudio - Bluetooth-Telefonie in Breitband (HFP Wideband Speech, mSBC 16 kHz)
 * fuer das MIB2 Delphi (MST2_EU_VW_P0879D, PhoneServer SOP4.1, ALPS UGZZF D409).
 *
 * Befund (docs/analysis/bt-audio-wideband.md):
 *  - Der BT-Stack (BlueDragon) laeuft IM ALPS-Modul. PhoneServer spricht per UART
 *    mit dem Modul und konfiguriert es beim Bluetooth-Start (PWR_StartBt) mit
 *    einer Liste von BT_APPL_SET_CONFIGURATION-Nachrichten (Typ 0x200, je ein
 *    TLV id/len/wert aus der Modul-Konfig-DB).
 *  - PhoneServer meldet HF-Features 0xF7 (Codec Negotiation an), setzt aber den
 *    Modul-Schalter WBS_enable (Konfig-ID 0x100F, Instanz 2: 0x105F) NICHT. Der
 *    bleibt auf dem Modul-Standardwert.
 *  - Ob ein Gespraech in Breitband laeuft, meldet das Modul bei jedem SCO-Aufbau;
 *    PhoneServer legt das in 0x00503154 ab (GEM "Telephone" -> "WBS activity").
 *
 * Was btaudio macht (nur RAM, keine Datei wird geaendert, AP-Schutz unberuehrt):
 *   btaudio status   nur lesen: PhoneServer, Firmware-Signatur, WBS-Status
 *   btaudio mon      nur lesen: schreibt jede Aenderung des WBS-Status (Gespraech
 *                    Breitband ja/nein) mit Zeit nach stdout, bis TERM
 *   btaudio hook     haengt sich als Debugger an PhoneServer (wie pspatch hook):
 *                    EIN Ausfuehrungs-Breakpoint in PWR_StartBt direkt hinter dem
 *                    Einreihen der HF-Feature-Nachricht (0x3a2210 bzw. 0x3a24ac).
 *                    Bei Treffer ruft btaudio im PhoneServer-Thread die vorhandenen
 *                    Funktionen auf, die eine SET_CONFIGURATION-Nachricht bauen
 *                    (0x3a8930) und an die Liste haengen (0x3a8dd4): WBS_enable=1
 *                    fuer beide HFP-Instanzen. Danach Register zurueck, weiter.
 *                    Kein Code wird geschrieben; nur Register und neue Heap-Objekte,
 *                    die PhoneServer selbst anlegt (operator new) und selbst sendet.
 *                    Laeuft bis TERM (dann Breakpoints raus, Debugger ab). Ein
 *                    Kind-Prozess schreibt nebenbei den WBS-Status wie "mon".
 *
 * Wirkung: beim naechsten Bluetooth-Start (Radiostart, BT aus/an im Menue). Die
 * Breitband-Aushandlung passiert beim Verbinden des Handys (AT+BAC/+BCS).
 *
 * Build: features/bt-audio/build.sh (ntoarmv7-gcc, -marm).
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <signal.h>
#include <time.h>
#ifdef __QNX__
#include <devctl.h>
#include <sys/procfs.h>
#include <sys/debug.h>
#include <sys/fault.h>
#ifndef premptyset
#define premptyset(s) memset((s), 0, sizeof *(s))
#define praddset(s, f) sigaddset((sigset_t *)(void *)(s), (f))
#endif
#endif

/* --- Firmware P0879D, PhoneServer sha256 bc80d850e17884a3... --- */
#define SIG_ADDR   0x004b9930u
static const char SIG[] = "PS_GEMDiag_updateWBSActive %d";
#define WBS_FLAG   0x00503154u   /* int, 1 = laufendes SCO in Breitband (mSBC) */

#define SITE_A     0x003a2210u   /* PWR_StartBt: mov r4, r0 nach list<<hf(0) */
#define SITE_B     0x003a24acu   /* zweiter Pfad, gleicher Aufbau            */
#define SITE_INSN  0xe1a04000u   /* mov r4, r0 */
static const unsigned SITE_A_OLD[6] = { 0xe1a03000, 0xe1a00004, 0xe1a01003, 0xeb001af0, 0xe1a04000, 0xe1dd35ba };
static const unsigned SITE_B_OLD[6] = { 0xe1a03000, 0xe1a00004, 0xe1a01003, 0xeb001a49, 0xe1a04000, 0xe1dd35ba };
#define SITE_OFF   0x10u         /* Breakpoint = 5. Wort der Vergleichsfolge */

#define FN_NEW     0x0010aea8u   /* operator new(unsigned) @plt */
#define FN_CFG8    0x003a8930u   /* SetConfiguration(u16 id, u8 wert) ctor */
#define FN_APPEND  0x003a8dd4u   /* list << msg, gibt list zurueck */
#define TRAP       0x0010a418u   /* _init: laeuft nur beim Prozessstart */
#define MSG_SIZE   76u           /* wie PhoneServer selbst (0x3a1640) */
static const unsigned FN_NEW_OLD[3]    = { 0xe28fc603, 0xe28ccac2, 0xe5bcf670 };
static const unsigned FN_CFG8_OLD[4]   = { 0xe92d4010, 0xe24dd030, 0xe58d000c, 0xe58d1008 };
static const unsigned FN_APPEND_OLD[4] = { 0xe52de004, 0xe24dd00c, 0xe58d0004, 0xe58d1000 };
static const unsigned TRAP_OLD[2]      = { 0xe92d4000, 0xe8bd8000 };

#define CFG_WBS0   0x100fu       /* WBS_enable  (HFP-Instanz 0) */
#define CFG_WBS1   0x105fu       /* WBS_enable1 (HFP-Instanz 1) */

static void stamp(const char *what)
{
    time_t t = time(NULL);
    struct tm *tm = localtime(&t);
    char b[32];
    strftime(b, sizeof b, "%Y-%m-%d %H:%M:%S", tm);
    printf("%s [btaudio] %s\n", b, what);
    fflush(stdout);
}

static int find_pid(void)
{
#ifndef __QNX__
    return getenv("BTAUDIO_AS") ? 1 : -1;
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

static int same(int fd, unsigned addr, const unsigned *w, int n)
{
    unsigned cur[8];
    if (n > 8 || rd(fd, addr, cur, n * 4)) return 0;
    return memcmp(cur, w, n * 4) == 0;
}

static int wbs_flag(int fd, int *v)
{
    return rd(fd, WBS_FLAG, v, 4);
}

/* 0 = Firmware passt (alles, was hook braucht), sonst Fehlertext */
static const char *check_fw(int fd)
{
    char sig[sizeof SIG];
    memset(sig, 0, sizeof sig);
    if (rd(fd, SIG_ADDR, sig, sizeof SIG - 1) || memcmp(sig, SIG, sizeof SIG - 1)) return "Signatur";
    if (!same(fd, SITE_A - SITE_OFF, SITE_A_OLD, 6)) return "Stelle A";
    if (!same(fd, SITE_B - SITE_OFF, SITE_B_OLD, 6)) return "Stelle B";
    if (!same(fd, FN_NEW, FN_NEW_OLD, 3)) return "operator new";
    if (!same(fd, FN_CFG8, FN_CFG8_OLD, 4)) return "SetConfiguration";
    if (!same(fd, FN_APPEND, FN_APPEND_OLD, 4)) return "Liste";
    if (!same(fd, TRAP, TRAP_OLD, 2)) return "Ruecksprung";
    return NULL;
}

static int report(int fd, int pid)
{
    const char *e = check_fw(fd);
    int v = -1;
    printf("pid=%d\n", pid);
    printf("firmware=%s\n", e ? "FALSCH" : "ok");
    if (e) printf("abweichung=%s (andere Firmware, hook wird nicht gesetzt)\n", e);
    if (wbs_flag(fd, &v)) printf("wbs_aktiv=lesefehler\n");
    else printf("wbs_aktiv=%d (%s)\n", v, v == 1 ? "Gespraech laeuft in Breitband/mSBC" :
                v == 0 ? "kein Gespraech oder Schmalband/CVSD" : "unbekannt");
    return e ? 1 : 0;
}

static volatile sig_atomic_t quit;
static void on_sig(int s) { (void)s; quit = 1; }

static void catch_sigs(void)
{
    struct sigaction sa;
    memset(&sa, 0, sizeof sa);
    sa.sa_handler = on_sig;            /* kein SA_RESTART: unterbricht WAITSTOP/sleep */
    sigaction(SIGTERM, &sa, NULL);
    sigaction(SIGINT, &sa, NULL);
    sigaction(SIGHUP, &sa, NULL);
}

/* nur lesen: WBS-Status alle 1 s, jede Aenderung ins Log */
static int mon(int fd)
{
    int last = -2, v;
    char m[128];
    stamp("Monitor: WBS-Status (GEM Telephone/WBS activity) wird alle 1 s gelesen");
    while (!quit) {
        if (wbs_flag(fd, &v)) { stamp("Monitor: PhoneServer nicht mehr lesbar - Ende"); return 6; }
        if (v != last) {
            snprintf(m, sizeof m, "WBS aktiv=%d%s", v,
                     v == 1 ? "  -> Gespraech in BREITBAND (mSBC 16 kHz)" :
                     last == 1 ? "  -> Gespraech beendet / Schmalband" :
                     last == -2 ? "  (Startwert)" : "  -> Schmalband (CVSD 8 kHz) oder kein Gespraech");
            stamp(m);
            last = v;
        }
        sleep(1);
    }
    return 0;
}

#ifdef __QNX__
static int run_all(int fd)
{
    procfs_run run;
    memset(&run, 0, sizeof run);
    run.flags = _DEBUG_RUN_FAULT | _DEBUG_RUN_TRACE | _DEBUG_RUN_CLRFLT;
    premptyset(&run.fault);
    praddset(&run.fault, FLTBPT);
    sigemptyset(&run.trace);           /* Signale gehen normal an PhoneServer */
    return devctl(fd, DCMD_PROC_RUN, &run, sizeof run, 0);
}

static int setbrk(int fd, unsigned addr, int on)
{
    procfs_break b;
    memset(&b, 0, sizeof b);
    b.type = _DEBUG_BREAK_EXEC;
    b.addr = addr;
    b.size = on ? 0 : -1;
    return devctl(fd, DCMD_PROC_BREAK, &b, sizeof b, 0);
}

static void detach(int fd)
{
    procfs_status st;
    procfs_run r;
    devctl(fd, DCMD_PROC_STOP, &st, sizeof st, 0);
    setbrk(fd, SITE_A, 0);
    setbrk(fd, SITE_B, 0);
    setbrk(fd, TRAP, 0);
    memset(&r, 0, sizeof r);
    r.flags = _DEBUG_RUN_CLRFLT | _DEBUG_RUN_FAULT | _DEBUG_RUN_TRACE;
    premptyset(&r.fault);
    sigemptyset(&r.trace);
    devctl(fd, DCMD_PROC_RUN, &r, sizeof r, 0);
}

/* Funktion fn(a0, a1) im gestoppten Thread tid ausfuehren, Ruecksprung auf TRAP.
 * g = Registersatz des Treffers (sp bleibt, darunter ist der Stack frei).
 * Liefert 0 und *ret = r0 oder -1. */
static int call_in(int fd, int tid, const procfs_greg *g, unsigned fn, unsigned a0, unsigned a1, unsigned *ret)
{
    procfs_greg c = *g;
    procfs_status st;
    int sz = 0, guard = 0;
    c.arm.gpr[ARM_REG_R0] = a0;
    c.arm.gpr[ARM_REG_R1] = a1;
    c.arm.gpr[ARM_REG_LR] = TRAP;
    c.arm.gpr[ARM_REG_PC] = fn;
    c.arm.spsr &= ~0x20u;               /* ARM-Modus (alles hier ist ARM-Code) */
    devctl(fd, DCMD_PROC_CURTHREAD, &tid, sizeof tid, 0);
    if (devctl(fd, DCMD_PROC_SETGREG, &c, sizeof c, 0) != EOK) return -1;
    if (run_all(fd) != EOK) return -1;
    for (;;) {
        memset(&st, 0, sizeof st);
        if (devctl(fd, DCMD_PROC_WAITSTOP, &st, sizeof st, 0) != EOK) {
            if (errno == EINTR && ++guard < 50) continue;
            return -1;
        }
        if (st.why == _DEBUG_WHY_FAULTED && st.what == FLTBPT && (unsigned)st.ip == TRAP && st.tid == tid) break;
        /* anderer Thread an einem unserer Breakpoints (PWR_StartBt laeuft nur
         * in einem Thread) oder fremder Halt: einfach weiterlaufen lassen */
        if (run_all(fd) != EOK) return -1;
    }
    devctl(fd, DCMD_PROC_CURTHREAD, &tid, sizeof tid, 0);
    if (devctl(fd, DCMD_PROC_GETGREG, &c, sizeof c, &sz) != EOK) return -1;
    *ret = c.arm.gpr[ARM_REG_R0];
    return 0;
}

/* am Treffer: zwei SET_CONFIGURATION(WBS_enable[1] = 1) an die Liste haengen */
static int inject(int fd, int tid, procfs_greg *g, char *m, int mlen)
{
    unsigned list = g->arm.gpr[ARM_REG_R0], obj = 0, r = 0;
    static const unsigned ids[2] = { CFG_WBS0, CFG_WBS1 };
    int i, done = 0;
    for (i = 0; i < 2; i++) {
        if (call_in(fd, tid, g, FN_NEW, MSG_SIZE, 0, &obj) || obj == 0) break;
        if (call_in(fd, tid, g, FN_CFG8, obj, (1u << 16) | ids[i], &r)) break;
        if (call_in(fd, tid, g, FN_APPEND, list, obj, &r)) break;
        done++;
    }
    snprintf(m, mlen, "PWR_StartBt @0x%x: WBS_enable=1 eingereiht fuer %d/2 HFP-Instanzen (Liste 0x%x)",
             (unsigned)g->arm.gpr[ARM_REG_PC], done, list);
    return done == 2 ? 0 : -1;
}

static int hook(int fd)
{
    procfs_status st;
    char m[192];
    unsigned hits = 0, ok = 0;

    catch_sigs();
    memset(&st, 0, sizeof st);
    if (devctl(fd, DCMD_PROC_STOP, &st, sizeof st, 0) != EOK) {
        snprintf(m, sizeof m, "FEHLER stop: %s - nichts gesetzt", strerror(errno)); stamp(m); return 5;
    }
    if (setbrk(fd, SITE_A, 1) != EOK || setbrk(fd, SITE_B, 1) != EOK || setbrk(fd, TRAP, 1) != EOK) {
        snprintf(m, sizeof m, "FEHLER Breakpoint: %s - wird entfernt", strerror(errno)); stamp(m);
        detach(fd);
        return 5;
    }
    if (run_all(fd) != EOK) {
        snprintf(m, sizeof m, "FEHLER run: %s", strerror(errno)); stamp(m);
        detach(fd);
        return 5;
    }
    stamp("aktiv: Breakpoints in PWR_StartBt gesetzt, wartet auf naechsten Bluetooth-Start");

    while (!quit) {
        procfs_greg g;
        int sz = 0, tid;
        unsigned ip;

        memset(&st, 0, sizeof st);
        if (devctl(fd, DCMD_PROC_WAITSTOP, &st, sizeof st, 0) != EOK) {
            if (errno == EINTR) continue;
            snprintf(m, sizeof m, "Ende: waitstop %s (PhoneServer weg?)", strerror(errno)); stamp(m);
            return 6;
        }
        ip = (unsigned)st.ip;
        if (st.why != _DEBUG_WHY_FAULTED || st.what != FLTBPT || (ip != SITE_A && ip != SITE_B)) {
            snprintf(m, sizeof m, "fremder Halt why=%d what=%d ip=0x%x - weiter", st.why, st.what, ip);
            stamp(m);
            if (run_all(fd) != EOK) break;
            continue;
        }
        tid = st.tid;
        devctl(fd, DCMD_PROC_CURTHREAD, &tid, sizeof tid, 0);
        if (devctl(fd, DCMD_PROC_GETGREG, &g, sizeof g, &sz) != EOK) { stamp("FEHLER getgreg - Hook wird entfernt"); break; }
        hits++;
        if (inject(fd, tid, &g, m, sizeof m) == 0) ok++;
        stamp(m);
        /* Original-Register zurueck, "mov r4, r0" nachbilden, hinter dem Breakpoint weiter */
        g.arm.gpr[ARM_REG_R4] = g.arm.gpr[ARM_REG_R0];
        g.arm.gpr[ARM_REG_PC] = ip + 4;
        devctl(fd, DCMD_PROC_CURTHREAD, &tid, sizeof tid, 0);
        if (devctl(fd, DCMD_PROC_SETGREG, &g, sizeof g, 0) != EOK) { stamp("FEHLER setgreg - Hook wird entfernt"); break; }
        if (run_all(fd) != EOK) { stamp("FEHLER run - Hook wird entfernt"); break; }
    }
    detach(fd);
    snprintf(m, sizeof m, "beendet, Breakpoints entfernt (Treffer %u, erfolgreich %u)", hits, ok);
    stamp(m);
    return 0;
}
#endif

int main(int argc, char **argv)
{
    const char *cmd = argc > 1 ? argv[1] : "status";
    char p[64];
    int pid, fd;

    setvbuf(stdout, NULL, _IOLBF, 0);
    pid = find_pid();
    if (pid <= 0) { printf("FEHLER PhoneServer-Prozess nicht gefunden\n"); return 2; }
    snprintf(p, sizeof p, "/proc/%d/as", pid);
    if (getenv("BTAUDIO_AS")) snprintf(p, sizeof p, "%s", getenv("BTAUDIO_AS")); /* Host-Test */

    if (strcmp(cmd, "status") == 0) {
        fd = open(p, O_RDONLY);
        if (fd < 0) { printf("FEHLER open %s: %s\n", p, strerror(errno)); return 2; }
        return report(fd, pid);
    }
    if (strcmp(cmd, "mon") == 0) {
        fd = open(p, O_RDONLY);
        if (fd < 0) { printf("FEHLER open %s: %s\n", p, strerror(errno)); return 2; }
        catch_sigs();
        return mon(fd);
    }
#ifdef __QNX__
    if (strcmp(cmd, "hook") == 0) {
        const char *e;
        int rc, child;
        fd = open(p, O_RDWR);
        if (fd < 0) { printf("FEHLER open %s: %s\n", p, strerror(errno)); return 2; }
        if ((e = check_fw(fd)) != NULL) {
            char m[96];
            snprintf(m, sizeof m, "Firmware passt nicht (%s) - nichts gesetzt", e);
            stamp(m);
            return 3;
        }
        /* Kind: WBS-Status nur lesen und loggen */
        child = fork();
        if (child == 0) {
            int rfd = open(p, O_RDONLY);
            close(fd);
            if (rfd < 0) _exit(2);
            catch_sigs();
            _exit(mon(rfd));
        }
        rc = hook(fd);
        if (child > 0) kill(child, SIGTERM);
        return rc;
    }
#endif
    printf("btaudio status|mon|hook\n");
    return 1;
}

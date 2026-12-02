/*
 * wlanign - WLAN und Bluetooth ohne Zuendung (MIB2 Delphi, PhoneServer P0879D)
 *
 * PhoneServer koppelt WLAN und BT an Klemme S (PS_PWR.cpp):
 *   CheckStartWlan  @0x3a2728: gate = (alpsState == 2) && PWR_GetClampS()
 *   IsBtStartAllowed @0x3a3bac: nutzt PWR_GetClampS()
 *   PWR_SetClamps   @0x3a390c: bei S aus -> PWR_StopBt
 *
 * Modus "on" (= "Display oder Zuendung"): Klemme S gilt fuer PhoneServer als
 * immer an. WLAN und BT laufen dann, solange das Radio wach ist (Display an
 * oder Zuendung an). Geht das Radio schlafen, stoppt PhoneServer das
 * ALPS-Modul wie bisher ueber den Runlevel.
 *
 * Patches (nur im RAM ueber /proc/<pid>/as, Datei bleibt unveraendert):
 *   0x3a3a20 PWR_GetClampS:  ldrb r3,[r3]     -> mov r3,#1
 *   0x3a39b4 PWR_SetClamps:  ldrb r3,[sp,#23] -> mov r3,#1
 * Jeder Patch ist ein einzelnes Wort (atomar). Vorher werden je 5 Woerter
 * Kontext mit der bekannten Firmware verglichen, sonst wird nichts geschrieben.
 * Der fruehere Einzelpatch 0x3a2790 (nur WLAN) wird bei "off" ebenfalls
 * zurueckgesetzt.
 *
 *   wlanign status | on | off     Exit 0 = an, 1 = aus, 2 = Fehler
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <limits.h>
#include <devctl.h>
#include <sys/procfs.h>

struct patch {
    unsigned long ctx;          /* Adresse des ersten Kontextworts */
    unsigned int  w[5];         /* Kontext, w[2] = Original */
    unsigned int  patched;      /* neuer Wert fuer w[2] */
    int           active;       /* Teil von "on"? (0 = nur zuruecksetzen) */
    const char   *name;
};

static const struct patch P[] = {
    { 0x3a3a18, { 0xe3033044, 0xe3403050, 0xe5d33000, 0xe1a00003, 0xe12fff1e },
      0xe3a03001, 1, "PWR_GetClampS" },
    { 0x3a39ac, { 0xe5dd2016, 0xe5c32000, 0xe5dd3017, 0xe3530000, 0x1a000004 },
      0xe3a03001, 1, "PWR_SetClamps" },
    { 0x3a2788, { 0xe12fff3c, 0xeb0004a0, 0xe1a03000, 0xe5cd300f, 0xe3033038 },
      0, 0, "CheckStartWlan (alt)" },
};
#define NP (int)(sizeof P / sizeof P[0])

static int find_pid(void)
{
    DIR *d = opendir("/proc");
    struct dirent *e;
    int found = -1;
    if (!d) return -1;
    while ((e = readdir(d)) != NULL) {
        char p[64];
        int fd, pid;
        /* info.path ist char[1], buf dahinter nimmt den Pfad auf */
        struct { procfs_debuginfo info; char buf[PATH_MAX]; } map;
        const char *b;
        if (e->d_name[0] < '1' || e->d_name[0] > '9') continue;
        pid = atoi(e->d_name);
        snprintf(p, sizeof p, "/proc/%d/as", pid);
        fd = open(p, O_RDONLY);
        if (fd < 0) continue;
        memset(&map, 0, sizeof map);
        if (devctl(fd, DCMD_PROC_MAPDEBUG_BASE, &map, sizeof map, 0) != EOK
            || map.info.path[0] == '\0') {
            int xf;
            ssize_t n;
            snprintf(p, sizeof p, "/proc/%d/exefile", pid);
            xf = open(p, O_RDONLY);
            n = xf >= 0 ? read(xf, map.info.path, PATH_MAX - 1) : -1;
            if (xf >= 0) close(xf);
            if (n < 0) n = 0;
            map.info.path[n] = '\0';
            while (n > 0 && (map.info.path[n-1] == '\n' || map.info.path[n-1] == '\0'))
                map.info.path[--n] = '\0';
        }
        b = strrchr(map.info.path, '/');
        b = b ? b + 1 : map.info.path;
        if (strcmp(b, "PhoneServer") == 0) {
            if (found > 0) {
                fprintf(stderr, "wlanign: mehrere PhoneServer (%d, %d)\n", found, pid);
                close(fd); closedir(d); return -2;
            }
            found = pid;
        }
        close(fd);
    }
    closedir(d);
    return found;
}

/* Zustand eines Patches: 1 gesetzt, 0 Original, -1 unbekannt.
 * Der alte Patch 0x3a2790 (Index 2) liegt bei w[1], nicht w[2]. */
static int slot_of(int i) { return i == 2 ? 1 : 2; }
static unsigned int patched_of(int i) { return i == 2 ? 0xe3a00001 : P[i].patched; }

static int pstate(int fd, int i)
{
    unsigned int w[5];
    int k, s = slot_of(i);
    if (lseek(fd, (off_t)P[i].ctx, SEEK_SET) == (off_t)-1 ||
        read(fd, w, sizeof w) != (ssize_t)sizeof w) return -1;
    for (k = 0; k < 5; k++)
        if (k != s && w[k] != P[i].w[k]) return -1;
    if (w[s] == patched_of(i)) return 1;
    if (w[s] == P[i].w[s]) return 0;
    return -1;
}

static int pwrite_(int fd, int i, int on)
{
    unsigned int v = on ? patched_of(i) : P[i].w[slot_of(i)];
    unsigned long a = P[i].ctx + 4UL * slot_of(i);
    if (lseek(fd, (off_t)a, SEEK_SET) == (off_t)-1 ||
        write(fd, &v, sizeof v) != (ssize_t)sizeof v) return -1;
    return pstate(fd, i) == on ? 0 : -1;
}

int main(int argc, char **argv)
{
    const char *cmd = argc > 1 ? argv[1] : "status";
    int want, pid, fd, i, st[NP], on = 1;
    char p[64];

    if (!strcmp(cmd, "on")) want = 1;
    else if (!strcmp(cmd, "off")) want = 0;
    else if (!strcmp(cmd, "status")) want = -1;
    else { fprintf(stderr, "Aufruf: wlanign on|off|status\n"); return 2; }

    pid = find_pid();
    if (pid <= 0) { printf("PhoneServer laeuft nicht\n"); return 2; }
    snprintf(p, sizeof p, "/proc/%d/as", pid);
    fd = open(p, want < 0 ? O_RDONLY : O_RDWR);
    if (fd < 0) { printf("%s: %s\n", p, strerror(errno)); return 2; }

    for (i = 0; i < NP; i++) {
        st[i] = pstate(fd, i);
        if (st[i] < 0) {
            printf("unbekannte PhoneServer-Version (pid %d, %s), nichts geaendert\n", pid, P[i].name);
            close(fd); return 2;
        }
    }
    if (want >= 0) {
        for (i = 0; i < NP; i++) {
            int t = want && P[i].active;
            if (st[i] != t && pwrite_(fd, i, t) != 0) {
                printf("Schreiben fehlgeschlagen (%s): %s\n", P[i].name, strerror(errno));
                close(fd); return 2;
            }
            st[i] = t;
        }
    }
    close(fd);
    for (i = 0; i < NP; i++) if (P[i].active && !st[i]) on = 0;
    if (!on && (st[0] || st[1] || st[2])) {
        printf("teilweise (GetClampS=%d SetClamps=%d alt=%d, pid %d)\n", st[0], st[1], st[2], pid);
        return 2;
    }
    printf("%s (pid %d)\n", on ? "on" : "off", pid);
    return on ? 0 : 1;
}

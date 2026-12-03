/*
 * wlanhold - WLAN (und BT) ohne Zuendung, nur ueber DATEN von PhoneServer (P0879D)
 *
 * Warum nicht mehr wlanign: das Schreiben in den Code von PhoneServer ueber
 * /proc/<pid>/as scheiterte am Radio jedes Mal mit "Server fault on msg pass"
 * (EFAULT, Codeseiten sind schreibgeschuetzt). Daten-Seiten sind beschreibbar.
 *
 * PhoneServer-Daten (aus dem Disassembly, Datei bleibt unveraendert):
 *   0x503038 (int)  alpsState, 2 = ALPS-Modul laeuft
 *   0x503044 (byte) Klemme S, geschrieben von PWR_SetClamps @0x3a390c,
 *                   gelesen von PWR_GetClampS @0x3a3a18
 *   0x503046 (byte) letzter WLAN-"gate"-Wert von CheckStartWlan @0x3a2728:
 *                   gate = (alpsState == 2) && PWR_GetClampS();
 *                   nur wenn gate != gespeicherter Wert, geht ein Ereignis an
 *                   PS_WLAN (1 = WLAN an/Startup, 0 = WLAN aus).
 *
 * Verfahren "hold" (Schleife alle 250 ms):
 *   1. Klemme S == 0  -> 1 schreiben. Damit ergibt jede spaetere Pruefung
 *      (ALPS-Start nach Wecken ohne Zuendung, BT-Freigabe) "Klemme an".
 *   2. gespeichertes gate == 1 -> 0 schreiben (WLAN laeuft schon, PS_WLAN hat
 *      das Ereignis 1 bekommen). Beim Abziehen der Zuendung rechnet
 *      CheckStartWlan dann gate 0 == gespeichert 0 -> KEIN Aus-Ereignis.
 *      Folge: beim naechsten Zuendung-an kommt ein zweites "an" (On_Startup),
 *      PS_WLAN ist dann schon an.
 * Vor dem ersten Schreiben werden Codewoerter um CheckStartWlan, GetClampS
 * und SetClamps mit dieser Firmware verglichen; passt etwas nicht, wird
 * nichts geschrieben ("unbekannte PhoneServer-Version").
 *
 *   wlanhold status        Werte lesen (Exit 0)
 *   wlanhold hold          Schleife, Ausgabe nur bei Aenderungen
 *   Exit 2 = Fehler
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <limits.h>
#include <time.h>
#include <devctl.h>
#include <sys/procfs.h>

#define A_ALPS  0x503038UL
#define A_CLAMP 0x503044UL
#define A_GATE  0x503046UL

struct ctx { unsigned long a; unsigned int w[5]; const char *name; };
static const struct ctx C[] = {
    { 0x3a3a18, { 0xe3033044, 0xe3403050, 0xe5d33000, 0xe1a00003, 0xe12fff1e }, "PWR_GetClampS" },
    { 0x3a3994, { 0xe3033044, 0xe3403050, 0xe5dd2017, 0xe5c32000, 0xe3033045 }, "PWR_SetClamps" },
    { 0x3a279c, { 0xe3033038, 0xe3403050, 0xe5933000, 0xe3530002, 0x1a000013 }, "CheckStartWlan/alps" },
    { 0x3a27bc, { 0xe3033046, 0xe3403050, 0xe5d33000, 0xe2233001, 0xe6ef3073 }, "CheckStartWlan/gate" },
};
#define NC (int)(sizeof C / sizeof C[0])

static void ts(char *b, size_t n)
{
    time_t t = time(NULL);
    struct tm *tm = localtime(&t);
    if (!tm || !strftime(b, n, "%Y-%m-%d %H:%M:%S", tm)) snprintf(b, n, "?");
}

static int find_pid(void)
{
    DIR *d = opendir("/proc");
    struct dirent *e;
    int found = -1;
    if (!d) return -1;
    while ((e = readdir(d)) != NULL) {
        char p[64];
        int fd, pid;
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
            if (found > 0) { close(fd); closedir(d); return -2; }
            found = pid;
        }
        close(fd);
    }
    closedir(d);
    return found;
}

static int rd(int fd, unsigned long a, void *v, size_t n)
{
    return (lseek(fd, (off_t)a, SEEK_SET) == (off_t)-1 || read(fd, v, n) != (ssize_t)n) ? -1 : 0;
}

static int wr8(int fd, unsigned long a, unsigned char v)
{
    unsigned char c = 0xff;
    if (lseek(fd, (off_t)a, SEEK_SET) == (off_t)-1 || write(fd, &v, 1) != 1) return -1;
    return rd(fd, a, &c, 1) == 0 && c == v ? 0 : -1;
}

static int check(int fd)
{
    int i, k;
    for (i = 0; i < NC; i++) {
        unsigned int w[5];
        if (rd(fd, C[i].a, w, sizeof w)) return i;
        for (k = 0; k < 5; k++) if (w[k] != C[i].w[k]) return i;
    }
    return -1;
}

static int openps(int *pid, int rw)
{
    char p[64];
    int fd, bad;
    *pid = find_pid();
    if (*pid <= 0) return -1;
    snprintf(p, sizeof p, "/proc/%d/as", *pid);
    fd = open(p, rw ? O_RDWR : O_RDONLY);
    if (fd < 0) return -2;
    bad = check(fd);
    if (bad >= 0) {
        printf("unbekannte PhoneServer-Version (pid %d, %s), nichts geaendert\n", *pid, C[bad].name);
        close(fd);
        return -3;
    }
    return fd;
}

int main(int argc, char **argv)
{
    const char *cmd = argc > 1 ? argv[1] : "status";
    int pid = -1, fd, alps = -1;
    unsigned char cl = 0xff, gt = 0xff;
    char t[32];

    if (!strcmp(cmd, "status")) {
        fd = openps(&pid, 0);
        if (fd < 0) { if (fd != -3) printf("PhoneServer nicht erreichbar (%d)\n", fd); return 2; }
        rd(fd, A_ALPS, &alps, sizeof alps); rd(fd, A_CLAMP, &cl, 1); rd(fd, A_GATE, &gt, 1);
        printf("pid %d alps=%d klemmeS=%u gate=%u\n", pid, alps, cl, gt);
        close(fd);
        return 0;
    }
    if (strcmp(cmd, "hold")) { fprintf(stderr, "Aufruf: wlanhold status|hold\n"); return 2; }

    setvbuf(stdout, NULL, _IOLBF, 0);
    for (;;) {
        int la = -9, nfix = 0;
        unsigned char lc = 0xfe, lg = 0xfe;
        fd = openps(&pid, 1);
        if (fd == -3) return 2;
        if (fd < 0) { sleep(2); continue; }
        ts(t, sizeof t);
        printf("%s [wlanhold] PhoneServer pid %d, Version ok, halte Klemme S\n", t, pid);
        for (;;) {
            if (rd(fd, A_ALPS, &alps, sizeof alps) || rd(fd, A_CLAMP, &cl, 1) || rd(fd, A_GATE, &gt, 1))
                break;                                  /* PhoneServer weg -> neu suchen */
            if (alps != la || cl != lc || gt != lg) {
                ts(t, sizeof t);
                printf("%s [wlanhold] alps=%d klemmeS=%u gate=%u\n", t, alps, cl, gt);
                la = alps; lc = cl; lg = gt;
            }
            if (cl == 0) {
                if (wr8(fd, A_CLAMP, 1)) {
                    ts(t, sizeof t);
                    printf("%s [wlanhold] FEHLER Schreiben Klemme S: %s\n", t, strerror(errno));
                    close(fd); return 2;
                }
                nfix++;
            }
            if (gt == 1 && alps == 2) {
                if (wr8(fd, A_GATE, 0)) {
                    ts(t, sizeof t);
                    printf("%s [wlanhold] FEHLER Schreiben gate: %s\n", t, strerror(errno));
                    close(fd); return 2;
                }
            }
            if (nfix == 1) {
                ts(t, sizeof t);
                printf("%s [wlanhold] Klemme S war 0, auf 1 gesetzt (Daten-Schreiben klappt)\n", t);
                nfix = 2;
            }
            usleep(250000);
        }
        close(fd);
        sleep(2);
    }
}

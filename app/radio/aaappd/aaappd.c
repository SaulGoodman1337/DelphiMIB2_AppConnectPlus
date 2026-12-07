/*
 * aaappd - WLAN bridge for the Android Auto vehicle app (MIB2 Delphi, QNX 6.5).
 *
 * The Java HMI (hmi-ext component aaapp) cannot open sockets on the WLAN
 * network stack (separate io-pkt instance /dev/d_ugzzf). This daemon is
 * started from the SD card with SOCK=/dev/d_ugzzf and only moves text
 * between the phone app and files in a RAM directory:
 *
 *   GET /v            -> <dir>/values.txt (vehicle values, written by Java)
 *   GET /c?<command>  -> writes "<id> <command>" to <dir>/cmd.txt, waits up
 *                        to 4 s for <dir>/res.txt starting with "<id> "
 *   GET /ping         -> "aaappd 2"
 *   GET /m?a=<w1>+<w2>... -> runs the GEM AA-Mods menu script
 *                        (menu.sh, same checks/dependencies as in GEM) with
 *                        these words, returns its output. First word must be
 *                        on a whitelist, words only [A-Za-z0-9_.:=*-]. Used by
 *                        the app page "AA-Mods" (menu.sh catalog / status /
 *                        set / switch ...). No pin (Daniel 2026-12-01).
 *   GET /s?limit=<v>[+<src>] -> writes <dir>/limit.txt "<v> <src>" (atomic),
 *                        v = 5..300 (km/h) or "frei"; src [a-z0-9]{0,12}.
 *                        Speed limit from the app (OSM); hmi-ext aacar uses
 *                        it only while the file is <= 15 s old.
 *   GET /l            -> "name size" per line for the files in the log dir
 *   GET /l?<name>     -> one log file (binary safe, streamed). Names only
 *                        [A-Za-z0-9_.-], no subdirectories. The app shows them
 *                        and exports all as ZIP on the phone.
 *
 * v3 (AppConnect+ 1.0.2, 2026-12-03): direct WLAN link for the app when the
 * radio is a client in the aa-proxy WLAN (same network as the phone):
 *
 *   TCP <rport> (default 7315), one client at a time, frames in both
 *   directions: u16 length (big endian, 1..9000) + type byte + data.
 *     'P' ping                -> 'P' "aaappd 3 card=<root> rport=<n>"
 *     'B' <RadioFiles request> -> 'B' <answer>, byte-identical to the dongle
 *                               tunnel (RC43 link.c link_bin): op u8, seq u16,
 *                               args -> op u8, seq u16, status s8, data.
 *                               1 INFO 2 READ 3 OPENW 4 WRITE (no answer on
 *                               success) 5 CLOSE 6 REMOVE 7 LIST 8 MKDIR.
 *                               Paths relative to the card root (from
 *                               /ramdisk/sdmods/card) or "ram/<rel>" for
 *                               /ramdisk/sdmods/<rel>; no "..", printable.
 *     'M' "key=value"          -> 'M' "ok" | "err <reason>", same keys as the
 *                               tunnel: limit= (aaapp/limit.txt), nav= (line
 *                               appended to <card>/mods/log/nav.log),
 *                               ram=<rel>|<text>, other -> aalink/<key>.txt
 *   A new connection replaces the old one (phone reconnects after a drop).
 *
 *   Every 5 s <dir>/wlan.txt gets "ip=<a>[,<b>..] rport=<n> http=<port> v=3
 *   t=<unix time>" with all IPv4 addresses of this network stack (without
 *   loopback). The app reads that file through the dongle tunnel and then
 *   connects directly; without a usable address it stays on the tunnel.
 *
 * Plain HTTP/1.0, one request per connection, so it can be tested with a
 * browser. A UDP beacon "AAAPP 1 <port> r=<rport>" goes to 255.255.255.255:<beacon>
 * and to each interface's directed broadcast every 2 s so the app finds the radio
 * in any WLAN (phone hotspot, dongle WLAN, home WLAN) WITHOUT the dongle tunnel
 * (app 1.0.41+, RadioFinder.java). Commands are restricted to [a-z0-9_.=-]{1,40}.
 * Never touches the car, never writes outside <dir>.
 *
 *   SOCK=/dev/d_ugzzf aaappd [-p 7313] [-b 7314] [-d /ramdisk/sdmods/aaapp]
 *                            [-m /ramdisk/sdmods/menu/menu.sh] [-l <card>/mods/log]
 *
 * Build: ARM mode (-marm), GCC 4.4.2, see build.sh.
 */
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <netinet/tcp.h>
#include <time.h>
#include <unistd.h>
#include <sys/wait.h>
#include <dirent.h>
#include <ifaddrs.h>
#include <net/if.h>

static char dir[200] = "/ramdisk/sdmods/aaapp";
static int port = 7313, bport = 7314;
static unsigned cmd_id;
static char menu[200] = "/ramdisk/sdmods/menu/menu.sh";
static char logdir[200] = "";
static int rport = 7315;

/* menu.sh sub-commands the app may run (no backup/hmilat/gen/ssh/log) */
static const char *const MENU_OK[] = {
    "catalog", "status", "variant", "set", "unset", "ident", "proto", "defaults",
    "switch", "app", "car", "nav", "keys", "cp", "wlanign", "net", "restart", "reboot", 0 };

static void path(char *out, size_t n, const char *name)
{
    snprintf(out, n, "%s/%s", dir, name);
}

static int read_file(const char *name, char *buf, int max)
{
    char p[256];
    int fd, n, total = 0;
    path(p, sizeof p, name);
    fd = open(p, O_RDONLY);
    if (fd < 0) return -1;
    while (total < max - 1 && (n = read(fd, buf + total, max - 1 - total)) > 0) total += n;
    close(fd);
    buf[total] = 0;
    return total;
}

static void send_all(int s, const char *b, int n)
{
    while (n > 0) {
        int w = send(s, b, n, 0);
        if (w <= 0) return;
        b += w;
        n -= w;
    }
}

static void reply(int s, int code, const char *body, int len)
{
    char h[200];
    int n = snprintf(h, sizeof h,
                     "HTTP/1.0 %d %s\r\nContent-Type: text/plain; charset=utf-8\r\n"
                     "Content-Length: %d\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n",
                     code, code == 200 ? "OK" : "Error", len);
    send_all(s, h, n);
    send_all(s, body, len);
}

static int valid_cmd(const char *c)
{
    int n = 0;
    for (; *c; c++, n++) {
        if (!((*c >= 'a' && *c <= 'z') || (*c >= '0' && *c <= '9') || *c == '_' || *c == '.' || *c == '=' ||
              *c == '-'))
            return 0;
    }
    return n > 0 && n <= 40;
}

static void do_cmd(int s, const char *c)
{
    char p[256], tmp[256], line[80], res[512];
    int fd, n, i;
    if (!valid_cmd(c)) {
        reply(s, 400, "ERR bad command\n", 16);
        return;
    }
    cmd_id++;
    path(tmp, sizeof tmp, "cmd.tmp");
    path(p, sizeof p, "cmd.txt");
    n = snprintf(line, sizeof line, "%u %s\n", cmd_id, c);
    fd = open(tmp, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) {
        reply(s, 500, "ERR no dir\n", 11);
        return;
    }
    write(fd, line, n);
    close(fd);
    unlink(p);
    rename(tmp, p);
    snprintf(line, sizeof line, "%u ", cmd_id);
    for (i = 0; i < 40; i++) { /* 4 s */
        usleep(100000);
        n = read_file("res.txt", res, sizeof res);
        if (n > 0 && strncmp(res, line, strlen(line)) == 0) {
            const char *body = res + strlen(line);
            reply(s, 200, body, (int)strlen(body));
            return;
        }
    }
    reply(s, 504, "ERR timeout (hmi-ext aaapp aktiv?)\n", 35);
}

static int word_ok(const char *w)
{
    if (!*w || strlen(w) > 40) return 0;
    for (; *w; w++)
        if (!((*w >= 'a' && *w <= 'z') || (*w >= 'A' && *w <= 'Z') || (*w >= '0' && *w <= '9') ||
              *w == '_' || *w == '.' || *w == ':' || *w == '=' || *w == '*' || *w == '-')) return 0;
    return 1;
}

/* query "a=w1+w2" -> argv words (in place), returns count or -1 */
int parse_menu_query(char *q, char **argv, int max)
{
    char *a = 0, *t;
    int n = 0;
    for (t = strtok(q, "&"); t; t = strtok(0, "&"))
        if (strncmp(t, "a=", 2) == 0) a = t + 2;
    if (!a) return -1;
    for (t = a; *t && n < max; ) {
        char *e = strchr(t, '+');
        if (e) *e = 0;
        if (!word_ok(t)) return -1;
        argv[n++] = t;
        if (!e) break;
        t = e + 1;
    }
    if (n == 0) return -1;
    {
        int i, ok = 0;
        for (i = 0; MENU_OK[i]; i++) if (strcmp(argv[0], MENU_OK[i]) == 0) ok = 1;
        if (!ok) return -1;
    }
    return n;
}

static void do_menu(int s, char *q)
{
    char *w[9], *argv[12], out[12288];
    int n = parse_menu_query(q, w, 8), i, fd[2], len = 0;
    pid_t pid;
    time_t end;
    if (n < 0) { reply(s, 400, "ERR Befehl nicht erlaubt\n", 25); return; }
    if (access(menu, R_OK) != 0) { reply(s, 503, "ERR GEM-Menue (menu.sh) nicht installiert\n", 42); return; }
    argv[0] = "sh";
    argv[1] = menu;
    for (i = 0; i < n; i++) argv[2 + i] = w[i];
    argv[2 + n] = 0;
    if (pipe(fd) < 0) { reply(s, 500, "ERR pipe\n", 9); return; }
    pid = fork();
    if (pid == 0) {
        dup2(fd[1], 1);
        dup2(fd[1], 2);
        close(fd[0]);
        close(fd[1]);
        unsetenv("SOCK"); /* menu.sh selects the stack itself */
        execv("/bin/sh", argv);
        _exit(127);
    }
    close(fd[1]);
    if (pid < 0) { close(fd[0]); reply(s, 500, "ERR fork\n", 9); return; }
    end = time(0) + 40;
    for (;;) {
        fd_set fs;
        struct timeval tv;
        int r;
        if (time(0) >= end) { kill(pid, SIGKILL); break; }
        FD_ZERO(&fs);
        FD_SET(fd[0], &fs);
        tv.tv_sec = 1;
        tv.tv_usec = 0;
        if (select(fd[0] + 1, &fs, 0, 0, &tv) <= 0) continue;
        r = read(fd[0], out + len, sizeof out - 1 - len);
        if (r <= 0) break;
        len += r;
        if (len >= (int)sizeof out - 1) { kill(pid, SIGKILL); break; }
    }
    close(fd[0]);
    waitpid(pid, 0, 0);
    out[len] = 0;
    reply(s, 200, out, len);
}

static int name_ok(const char *n)
{
    if (!*n || *n == '.' || strlen(n) > 80) return 0;
    for (; *n; n++)
        if (!((*n >= 'a' && *n <= 'z') || (*n >= 'A' && *n <= 'Z') || (*n >= '0' && *n <= '9') ||
              *n == '_' || *n == '.' || *n == '-')) return 0;
    return 1;
}

static void do_logs(int s, const char *name)
{
    char p[300], buf[8192];
    struct stat st;
    if (!logdir[0]) { reply(s, 503, "ERR kein Log-Verzeichnis\n", 25); return; }
    if (!name) {
        DIR *d = opendir(logdir);
        struct dirent *e;
        int len = 0;
        if (!d) { reply(s, 503, "ERR Log-Verzeichnis fehlt\n", 26); return; }
        while ((e = readdir(d)) != NULL && len < (int)sizeof buf - 120) {
            if (!name_ok(e->d_name)) continue;
            snprintf(p, sizeof p, "%s/%s", logdir, e->d_name);
            if (stat(p, &st) != 0 || !S_ISREG(st.st_mode)) continue;
            len += snprintf(buf + len, sizeof buf - len, "%s %ld\n", e->d_name, (long)st.st_size);
        }
        closedir(d);
        reply(s, 200, buf, len);
        return;
    }
    if (!name_ok(name)) { reply(s, 400, "ERR Name\n", 9); return; }
    snprintf(p, sizeof p, "%s/%s", logdir, name);
    {
        int fd = open(p, O_RDONLY), n;
        char h[200];
        if (fd < 0 || fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) {
            if (fd >= 0) close(fd);
            reply(s, 404, "ERR nicht gefunden\n", 19);
            return;
        }
        n = snprintf(h, sizeof h, "HTTP/1.0 200 OK\r\nContent-Type: application/octet-stream\r\n"
                     "Content-Length: %ld\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n",
                     (long)st.st_size);
        send_all(s, h, n);
        while ((n = read(fd, buf, sizeof buf)) > 0) send_all(s, buf, n);
        close(fd);
    }
}

/* "limit=80+osm" -> "80 osm" in out; 0 = ok */
int parse_limit(const char *q, char *out, int max)
{
    char v[8], src[16];
    int i = 0, j = 0, n;
    if (strncmp(q, "limit=", 6) != 0) return -1;
    q += 6;
    while (*q && *q != '+' && *q != '&' && i < 7) v[i++] = *q++;
    v[i] = 0;
    if (*q && *q != '+' && *q != '&') return -1;
    if (*q == '+') {
        q++;
        while (*q && *q != '&' && j < 12) {
            if (!((*q >= 'a' && *q <= 'z') || (*q >= '0' && *q <= '9'))) return -1;
            src[j++] = *q++;
        }
        if (*q && *q != '&') return -1;
    }
    src[j] = 0;
    if (strcmp(v, "frei") != 0) {
        if (i == 0 || i > 3) return -1;
        for (n = 0; n < i; n++) if (v[n] < '0' || v[n] > '9') return -1;
        n = atoi(v);
        if (n < 5 || n > 300) return -1;
        snprintf(v, sizeof v, "%d", n);
    }
    snprintf(out, max, j ? "%s %s\n" : "%s\n", v, src);
    return 0;
}

static void do_limit(int s, const char *q)
{
    char line[40], p[256], t[256];
    int fd, n;
    if (parse_limit(q, line, sizeof line)) { reply(s, 400, "ERR limit\n", 10); return; }
    path(p, sizeof p, "limit.txt");
    path(t, sizeof t, "limit.tmp");
    fd = open(t, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) { reply(s, 500, "ERR schreiben\n", 14); return; }
    n = strlen(line);
    if (write(fd, line, n) != n) { close(fd); reply(s, 500, "ERR schreiben\n", 14); return; }
    close(fd);
    if (rename(t, p) != 0) { reply(s, 500, "ERR rename\n", 11); return; }
    reply(s, 200, "OK\n", 3);
}

static void handle(int s)
{
    char req[512], body[16384];
    int n = 0, r;
    fd_set fs;
    struct timeval tv;
    while (n < (int)sizeof req - 1) {
        FD_ZERO(&fs);
        FD_SET(s, &fs);
        tv.tv_sec = 2;
        tv.tv_usec = 0;
        if (select(s + 1, &fs, 0, 0, &tv) <= 0) break;
        r = recv(s, req + n, sizeof req - 1 - n, 0);
        if (r <= 0) break;
        n += r;
        req[n] = 0;
        if (strstr(req, "\r\n\r\n") || strstr(req, "\n\n")) break;
    }
    req[n] = 0;
    if (strncmp(req, "GET ", 4) != 0) {
        reply(s, 400, "ERR\n", 4);
        return;
    }
    {
        char *u = req + 4, *e = strchr(u, ' ');
        if (e) *e = 0;
        e = strchr(u, '\r');
        if (e) *e = 0;
        e = strchr(u, '\n');
        if (e) *e = 0;
        if (strcmp(u, "/ping") == 0) {
            reply(s, 200, "aaappd 3\n", 9);
        } else if (strcmp(u, "/v") == 0) {
            int len = read_file("values.txt", body, sizeof body);
            if (len < 0) reply(s, 503, "ERR keine Werte (hmi-ext aaapp aus?)\n", 37);
            else reply(s, 200, body, len);
        } else if (strncmp(u, "/c?", 3) == 0) {
            do_cmd(s, u + 3);
        } else if (strncmp(u, "/m?", 3) == 0) {
            do_menu(s, u + 3);
        } else if (strncmp(u, "/s?", 3) == 0) {
            do_limit(s, u + 3);
        } else if (strcmp(u, "/l") == 0) {
            do_logs(s, 0);
        } else if (strncmp(u, "/l?", 3) == 0) {
            do_logs(s, u + 3);
        } else {
            reply(s, 404, "ERR\n", 4);
        }
    }
}

/* ---------------- v3: direct link (RadioFiles over TCP) ---------------- */

#define RF_MAX 9000
#define RF_DATA 4000
#define RF_LIST 4000
/* host test: AAAPPD_RAM=<dir>/ replaces /ramdisk/sdmods/ */
static char ram_dir[200] = "/ramdisk/sdmods/";
static char card_file[220] = "/ramdisk/sdmods/card";

struct rf_client {
    int fd;
    unsigned char in[RF_MAX + 2];
    int have;
    int wfd;            /* open write file or -1 */
    unsigned long wpos;
};
static struct rf_client rc = { -1, {0}, 0, -1, 0 };

/* card root ("/sdc1") without trailing slash; 0 if unknown */
static int card_root(char *root, int cap)
{
    int fd = open(card_file, O_RDONLY), n;
    if (fd < 0) return 0;
    n = read(fd, root, cap - 1);
    close(fd);
    while (n > 0 && (root[n - 1] == '\n' || root[n - 1] == '\r' || root[n - 1] == ' ' || root[n - 1] == '/')) --n;
    if (n <= 0 || root[0] != '/') return 0;
    root[n] = 0;
    return 1;
}

/* same rules as RC43 link_rel_ok */
int rf_rel_ok(const char *r, int n)
{
    int i;
    if (n <= 0 || n > 120 || r[0] == '/') return 0;
    for (i = 0; i < n; ++i) {
        char c = r[i];
        if (c < 0x21 || c > 0x7e || c == '\\') return 0;
        if (c == '.' && i + 1 < n && r[i + 1] == '.') return 0;
    }
    return 1;
}

/* request path (not terminated) -> full path; 0 = rejected */
int rf_path(const unsigned char *r, int n, char *out, int cap)
{
    char root[64];
    int k;
    if (!rf_rel_ok((const char *)r, n)) return 0;
    if (n > 4 && memcmp(r, "ram/", 4) == 0) {
        k = snprintf(out, cap, "%s", ram_dir);
        r += 4; n -= 4;
    } else {
        if (!card_root(root, sizeof root)) return 0;
        k = snprintf(out, cap, "%s/", root);
    }
    if (k < 0 || k + n + 1 > cap) return 0;
    memcpy(out + k, r, n);
    out[k + n] = 0;
    return 1;
}

static void mkparents(char *p)
{
    char *q;
    for (q = p + 1; *q; ++q)
        if (*q == '/') { *q = 0; mkdir(p, 0755); *q = '/'; }
}

static unsigned long be32(const unsigned char *p)
{
    return (unsigned long)p[0] << 24 | (unsigned long)p[1] << 16 | (unsigned long)p[2] << 8 | p[3];
}

static void rf_close(void)
{
    if (rc.fd >= 0) close(rc.fd);
    if (rc.wfd >= 0) close(rc.wfd);
    rc.fd = -1; rc.wfd = -1; rc.have = 0; rc.wpos = 0;
}

static void rf_send(int type, const void *d, int n)
{
    unsigned char h[3];
    if (rc.fd < 0) return;
    h[0] = (unsigned char)((n + 1) >> 8); h[1] = (unsigned char)(n + 1); h[2] = (unsigned char)type;
    send_all(rc.fd, (const char *)h, 3);
    if (n > 0) send_all(rc.fd, (const char *)d, n);
}

/* LIST: names of a directory from index start, "more" byte first */
static int rf_list(const char *p, unsigned start, unsigned char *out, int cap, int *len)
{
    DIR *d = opendir(p);
    struct dirent *e;
    unsigned idx = 0;
    int w = 1;
    if (!d) return -2;
    out[0] = 0;
    while ((e = readdir(d)) != NULL) {
        int nl = (int)strlen(e->d_name);
        if (strcmp(e->d_name, ".") == 0 || strcmp(e->d_name, "..") == 0) continue;
        if (idx++ < start) continue;
        if (w + nl + 1 > cap) { out[0] = 1; break; }
        memcpy(out + w, e->d_name, nl);
        w += nl;
        out[w++] = '\n';
    }
    closedir(d);
    *len = w;
    return 0;
}

/* one RadioFiles request (op u8, seq u16, args); answer as in link.c */
void rf_bin(const unsigned char *p, int n)
{
    unsigned char out[4 + RF_DATA + 8];
    unsigned char *o = out + 4;
    char path[300], root[64];
    int op, seq, st = 0, dn = 0;
    if (n < 3) return;
    op = p[0]; seq = p[1] << 8 | p[2];
    p += 3; n -= 3;
    switch (op) {
    case 1:
        if (!card_root(root, sizeof root)) root[0] = 0;
        dn = snprintf((char *)o, RF_DATA, "aaappd 3 direkt card=%s link=1 wopen=%d", root, rc.wfd >= 0);
        if (dn < 0 || dn >= RF_DATA) dn = 0;
        break;
    case 2: {
        int fd;
        unsigned long off, len;
        if (n < 7 || !rf_path(p + 6, n - 6, path, sizeof path)) { st = -1; break; }
        off = be32(p); len = (unsigned long)p[4] << 8 | p[5];
        if (len > RF_DATA) len = RF_DATA;
        fd = open(path, O_RDONLY);
        if (fd < 0) { st = -2; break; }
        if (off && lseek(fd, (off_t)off, SEEK_SET) != (off_t)off) { close(fd); st = -3; break; }
        while ((unsigned long)dn < len) {
            int r = read(fd, o + dn, len - dn);
            if (r <= 0) break;
            dn += r;
        }
        close(fd);
        if ((unsigned long)dn < len) st = 1;
        break;
    }
    case 3:
        if (n < 2 || !rf_path(p + 1, n - 1, path, sizeof path)) { st = -1; break; }
        if (rc.wfd >= 0) { close(rc.wfd); rc.wfd = -1; }
        mkparents(path);
        rc.wfd = open(path, O_WRONLY | O_CREAT | (p[0] ? O_APPEND : O_TRUNC), 0644);
        if (rc.wfd < 0) { st = -2; break; }
        rc.wpos = 0;
        break;
    case 4:
        if (rc.wfd < 0) { st = -4; break; }
        if (n < 4 || be32(p) != rc.wpos) { st = -5; break; }
        if (n > 4) {
            int w = write(rc.wfd, p + 4, n - 4);
            if (w != n - 4) { st = -2; break; }
            rc.wpos += n - 4;
        }
        return; /* no answer on success */
    case 5: {
        unsigned long a = rc.wpos;
        if (rc.wfd >= 0) { if (close(rc.wfd) != 0) st = -2; rc.wfd = -1; } else st = -4;
        o[0] = (unsigned char)(a >> 24); o[1] = (unsigned char)(a >> 16); o[2] = (unsigned char)(a >> 8); o[3] = (unsigned char)a;
        dn = 4;
        break;
    }
    case 6:
        if (!rf_path(p, n, path, sizeof path)) { st = -1; break; }
        st = remove(path) == 0 ? 0 : -2;
        break;
    case 7:
        if (n < 3 || !rf_path(p + 2, n - 2, path, sizeof path)) { st = -1; break; }
        st = rf_list(path, (unsigned)(p[0] << 8 | p[1]), o, RF_LIST, &dn);
        break;
    case 8: {
        int a;
        if (!rf_path(p, n, path, sizeof path)) { st = -1; break; }
        a = (int)strlen(path);
        if (a + 1 < (int)sizeof path) { path[a] = '/'; path[a + 1] = 0; mkparents(path); path[a] = 0; }
        break;
    }
    default:
        st = -7;
    }
    out[0] = (unsigned char)op; out[1] = (unsigned char)(seq >> 8); out[2] = (unsigned char)seq; out[3] = (unsigned char)st;
    rf_send('B', out, 4 + dn);
}

/* file rewritten atomically (tmp + rename) */
static int put_file(const char *p, const char *d, int n)
{
    char t[320];
    int fd, w;
    snprintf(t, sizeof t, "%s.tmp", p);
    fd = open(t, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) return -1;
    w = write(fd, d, n);
    close(fd);
    if (w != n || rename(t, p) != 0) { unlink(t); return -1; }
    return 0;
}

/* "key=value" as in RC43 link_msg; reply text into r */
void rf_msg(const unsigned char *p, int n, char *r, int rcap)
{
    char txt[256], file[320], root[64];
    int i, eq = 0;
    if (n < 3 || n > 200) { snprintf(r, rcap, "err length"); return; }
    for (i = 0; i < n; ++i) {
        char ch = (char)p[i];
        if (ch < 0x20 || ch > 0x7e) { snprintf(r, rcap, "err char"); return; }
        if (!eq) {
            if (ch == '=') { eq = i; if (!i || i > 16) { snprintf(r, rcap, "err key"); return; } }
            else if (!((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '_')) { snprintf(r, rcap, "err key"); return; }
        }
        txt[i] = ch;
    }
    if (!eq) { snprintf(r, rcap, "err no ="); return; }
    txt[n] = 0;
    txt[eq] = 0;
    {
        const char *k = txt, *v = txt + eq + 1;
        int vn = n - eq - 1, rcode;
        if (strcmp(k, "limit") == 0) {
            char line[220];
            int ln = snprintf(line, sizeof line, "%s\n", v);
            path(file, sizeof file, "limit.txt");
            rcode = put_file(file, line, ln);
        } else if (strcmp(k, "nav") == 0) {
            char line[260];
            struct timeval tv;
            int fd, ln;
            if (!card_root(root, sizeof root)) { snprintf(r, rcap, "err card"); return; }
            gettimeofday(&tv, 0);
            ln = snprintf(line, sizeof line, "%lu.%03lu %s\n", (unsigned long)tv.tv_sec % 100000, (unsigned long)tv.tv_usec / 1000, v);
            snprintf(file, sizeof file, "%s/mods/log/nav.log", root);
            fd = open(file, O_WRONLY | O_CREAT | O_APPEND, 0644);
            rcode = fd < 0 ? -1 : (write(fd, line, ln) == ln ? 0 : -1);
            if (fd >= 0) close(fd);
        } else if (strcmp(k, "ram") == 0) {
            char buf[220];
            int rn = 0, b = 0, j;
            while (rn < vn && v[rn] != '|') ++rn;
            if (rn >= vn || !rf_rel_ok(v, rn) || rn + (int)strlen(ram_dir) + 2 >= (int)sizeof file) { snprintf(r, rcap, "err path"); return; }
            snprintf(file, sizeof file, "%s%.*s", ram_dir, rn, v);
            for (j = rn + 1; j < vn && b < (int)sizeof buf - 1; ++j) {
                if (v[j] == '\\' && j + 1 < vn && v[j + 1] == 'n') { buf[b++] = '\n'; ++j; }
                else buf[b++] = v[j];
            }
            mkparents(file);
            rcode = put_file(file, buf, b);
        } else {
            char line[220];
            int ln = snprintf(line, sizeof line, "%s\n", v);
            snprintf(file, sizeof file, "%saalink", ram_dir);
            mkdir(file, 0755);
            snprintf(file, sizeof file, "%saalink/%s.txt", ram_dir, k);
            rcode = put_file(file, line, ln);
        }
        snprintf(r, rcap, rcode == 0 ? "ok" : "err write");
    }
}

/* complete frames in rc.in */
static void rf_frames(void)
{
    int off = 0;
    while (rc.have - off >= 2) {
        int len = rc.in[off] << 8 | rc.in[off + 1];
        const unsigned char *f = rc.in + off + 2;
        if (len < 1 || len > RF_MAX) { rf_close(); return; }
        if (rc.have - off - 2 < len) break;
        switch (f[0]) {
        case 'P': {
            char t[160], root[64];
            int k;
            if (!card_root(root, sizeof root)) root[0] = 0;
            k = snprintf(t, sizeof t, "aaappd 3 card=%s rport=%d", root, rport);
            rf_send('P', t, k);
            break;
        }
        case 'B':
            rf_bin(f + 1, len - 1);
            break;
        case 'M': {
            char r[64];
            rf_msg(f + 1, len - 1, r, sizeof r);
            rf_send('M', r, (int)strlen(r));
            break;
        }
        default:
            rf_send('E', "unknown", 7);
        }
        if (rc.fd < 0) return;
        off += 2 + len;
    }
    if (off > 0) {
        memmove(rc.in, rc.in + off, rc.have - off);
        rc.have -= off;
    }
}

static void rf_read(void)
{
    int r = recv(rc.fd, rc.in + rc.have, sizeof rc.in - rc.have, 0);
    if (r <= 0) { rf_close(); return; }
    rc.have += r;
    rf_frames();
}

static int listen_on(int p)
{
    int on = 1, l = socket(AF_INET, SOCK_STREAM, 0);
    struct sockaddr_in a;
    if (l < 0) return -1;
    setsockopt(l, SOL_SOCKET, SO_REUSEADDR, &on, sizeof on);
    memset(&a, 0, sizeof a);
    a.sin_family = AF_INET;
    a.sin_port = htons(p);
    a.sin_addr.s_addr = htonl(INADDR_ANY);
    if (bind(l, (struct sockaddr *)&a, sizeof a) < 0 || listen(l, 2) < 0) { close(l); return -1; }
    return l;
}

/* <dir>/wlan.txt with all IPv4 addresses of this stack */
static void write_wlan(void)
{
    struct ifaddrs *ia, *i;
    char line[300], file[256];
    int n = 0, k;
    if (getifaddrs(&ia) != 0) return;
    n = snprintf(line, sizeof line, "ip=");
    k = n;
    for (i = ia; i; i = i->ifa_next) {
        struct sockaddr_in *s = (struct sockaddr_in *)i->ifa_addr;
        unsigned long h;
        if (!s || s->sin_family != AF_INET || !(i->ifa_flags & IFF_UP)) continue;
        h = ntohl(s->sin_addr.s_addr);
        if ((h >> 24) == 127 || h == 0) continue;
        if (n < (int)sizeof line - 40)
            n += snprintf(line + n, sizeof line - n, "%s%s", n > k ? "," : "", inet_ntoa(s->sin_addr));
    }
    freeifaddrs(ia);
    n += snprintf(line + n, sizeof line - n, " rport=%d http=%d v=3 t=%lu\n", rport, port, (unsigned long)time(0));
    path(file, sizeof file, "wlan.txt");
    put_file(file, line, n);
}

static int udp_beacon(void)
{
    int on = 1, b = socket(AF_INET, SOCK_DGRAM, 0);
    if (b < 0) return -1;
    setsockopt(b, SOL_SOCKET, SO_BROADCAST, &on, sizeof on);
    return b;
}

/*
 * Beacon "AAAPP 1 <http> r=<rport>" every 2 s (r= since 07.12.2026; older apps ignore
 * extra words, the app reads a missing r= as 7315). Sent to 255.255.255.255 and, since
 * 07.12.2026, also to the directed broadcast of every IPv4 interface of this stack
 * (e.g. 10.33.143.255 in the phone hotspot): some stacks send the limited broadcast
 * only on the interface of the default route. The app finds the radio with it without
 * the dongle tunnel (thread "Tunnel App zum Radio ohne MITM").
 */
static void beacon_to(int b, unsigned long addr_be, const char *msg, int n)
{
    struct sockaddr_in a;
    memset(&a, 0, sizeof a);
    a.sin_family = AF_INET;
    a.sin_port = htons(bport);
    a.sin_addr.s_addr = addr_be;
    sendto(b, msg, n, 0, (struct sockaddr *)&a, sizeof a);
}

static void beacon(int b)
{
    struct ifaddrs *ia, *i;
    char msg[48];
    int n = snprintf(msg, sizeof msg, "AAAPP 1 %d r=%d\n", port, rport);
    beacon_to(b, htonl(INADDR_BROADCAST), msg, n);
    if (getifaddrs(&ia) != 0) return;
    for (i = ia; i; i = i->ifa_next) {
        struct sockaddr_in *s = (struct sockaddr_in *)i->ifa_addr;
        struct sockaddr_in *m = (struct sockaddr_in *)i->ifa_netmask;
        unsigned long h, mk;
        if (!s || !m || s->sin_family != AF_INET || !(i->ifa_flags & IFF_UP)) continue;
        if (i->ifa_flags & IFF_LOOPBACK) continue;
        h = ntohl(s->sin_addr.s_addr);
        mk = ntohl(m->sin_addr.s_addr);
        if ((h >> 24) == 127 || h == 0 || mk == 0 || mk == 0xffffffffUL) continue;
        beacon_to(b, htonl((h & mk) | ~mk), msg, n);
    }
    freeifaddrs(ia);
}

int main(int argc, char **argv)
{
    int i, l, r, b;
    time_t last = 0, lastw = 0;
    for (i = 1; i + 1 < argc; i += 2) {
        if (strcmp(argv[i], "-p") == 0) port = atoi(argv[i + 1]);
        else if (strcmp(argv[i], "-b") == 0) bport = atoi(argv[i + 1]);
        else if (strcmp(argv[i], "-r") == 0) rport = atoi(argv[i + 1]);
        else if (strcmp(argv[i], "-d") == 0) snprintf(dir, sizeof dir, "%s", argv[i + 1]);
        else if (strcmp(argv[i], "-m") == 0) snprintf(menu, sizeof menu, "%s", argv[i + 1]);
        else if (strcmp(argv[i], "-l") == 0) snprintf(logdir, sizeof logdir, "%s", argv[i + 1]);
    }
    if (getenv("AAAPPD_RAM")) {
        snprintf(ram_dir, sizeof ram_dir, "%s", getenv("AAAPPD_RAM"));
        snprintf(card_file, sizeof card_file, "%scard", ram_dir);
    }
    signal(SIGPIPE, SIG_IGN);
    signal(SIGCHLD, SIG_DFL);
    mkdir(dir, 0755);
    l = listen_on(port);
    if (l < 0) {
        perror("aaappd bind");
        return 1;
    }
    r = rport > 0 ? listen_on(rport) : -1;
    if (rport > 0 && r < 0) perror("aaappd bind rport");
    b = bport > 0 ? udp_beacon() : -1;
    fprintf(stderr, "aaappd 3: http %d direct %d beacon %d dir %s\n", port, rport, bport, dir);
    for (;;) {
        fd_set fs;
        struct timeval tv;
        time_t now = time(0);
        int mx = l;
        if (b >= 0 && now - last >= 2) {
            beacon(b);
            last = now;
        }
        if (now - lastw >= 5 || now < lastw) {
            write_wlan();
            lastw = now;
        }
        FD_ZERO(&fs);
        FD_SET(l, &fs);
        if (r >= 0) { FD_SET(r, &fs); if (r > mx) mx = r; }
        if (rc.fd >= 0) { FD_SET(rc.fd, &fs); if (rc.fd > mx) mx = rc.fd; }
        tv.tv_sec = 1;
        tv.tv_usec = 0;
        if (select(mx + 1, &fs, 0, 0, &tv) <= 0) continue;
        if (FD_ISSET(l, &fs)) {
            int s = accept(l, 0, 0);
            if (s >= 0) {
                handle(s);
                close(s);
            }
        }
        if (r >= 0 && FD_ISSET(r, &fs)) {
            int s = accept(r, 0, 0);
            if (s >= 0) {
                int on = 1;
                rf_close();           /* newest connection wins */
                setsockopt(s, IPPROTO_TCP, TCP_NODELAY, &on, sizeof on);
                setsockopt(s, SOL_SOCKET, SO_KEEPALIVE, &on, sizeof on);
                {   /* a stalled phone must not block the HTTP side for long */
                    struct timeval to;
                    to.tv_sec = 3;
                    to.tv_usec = 0;
                    setsockopt(s, SOL_SOCKET, SO_SNDTIMEO, &to, sizeof to);
                }
                rc.fd = s;
                fprintf(stderr, "aaappd: direct client connected\n");
            }
        } else if (rc.fd >= 0 && FD_ISSET(rc.fd, &fs)) {
            rf_read();
        }
    }
}

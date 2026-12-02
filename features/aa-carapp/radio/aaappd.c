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
 * Plain HTTP/1.0, one request per connection, so it can be tested with a
 * browser. A UDP beacon "AAAPP 1 <port>" goes to 255.255.255.255:<beacon>
 * every 2 s so the app finds the radio in any WLAN (radio hotspot, phone
 * hotspot, home WLAN). Commands are restricted to [a-z0-9_.=-]{1,40}.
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
#include <time.h>
#include <unistd.h>
#include <sys/wait.h>
#include <dirent.h>

static char dir[200] = "/ramdisk/sdmods/aaapp";
static int port = 7313, bport = 7314;
static unsigned cmd_id;
static char menu[200] = "/ramdisk/sdmods/menu/menu.sh";
static char logdir[200] = "";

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
            reply(s, 200, "aaappd 2\n", 9);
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

static int udp_beacon(void)
{
    int on = 1, b = socket(AF_INET, SOCK_DGRAM, 0);
    if (b < 0) return -1;
    setsockopt(b, SOL_SOCKET, SO_BROADCAST, &on, sizeof on);
    return b;
}

static void beacon(int b)
{
    struct sockaddr_in a;
    char msg[40];
    int n = snprintf(msg, sizeof msg, "AAAPP 1 %d\n", port);
    memset(&a, 0, sizeof a);
    a.sin_family = AF_INET;
    a.sin_port = htons(bport);
    a.sin_addr.s_addr = htonl(INADDR_BROADCAST);
    sendto(b, msg, n, 0, (struct sockaddr *)&a, sizeof a);
}

int main(int argc, char **argv)
{
    int i, l, b, on = 1;
    struct sockaddr_in a;
    time_t last = 0;
    for (i = 1; i + 1 < argc; i += 2) {
        if (strcmp(argv[i], "-p") == 0) port = atoi(argv[i + 1]);
        else if (strcmp(argv[i], "-b") == 0) bport = atoi(argv[i + 1]);
        else if (strcmp(argv[i], "-d") == 0) snprintf(dir, sizeof dir, "%s", argv[i + 1]);
        else if (strcmp(argv[i], "-m") == 0) snprintf(menu, sizeof menu, "%s", argv[i + 1]);
        else if (strcmp(argv[i], "-l") == 0) snprintf(logdir, sizeof logdir, "%s", argv[i + 1]);
    }
    signal(SIGPIPE, SIG_IGN);
    signal(SIGCHLD, SIG_DFL);
    mkdir(dir, 0755);
    l = socket(AF_INET, SOCK_STREAM, 0);
    if (l < 0) {
        perror("aaappd socket");
        return 1;
    }
    setsockopt(l, SOL_SOCKET, SO_REUSEADDR, &on, sizeof on);
    memset(&a, 0, sizeof a);
    a.sin_family = AF_INET;
    a.sin_port = htons(port);
    a.sin_addr.s_addr = htonl(INADDR_ANY);
    if (bind(l, (struct sockaddr *)&a, sizeof a) < 0 || listen(l, 4) < 0) {
        perror("aaappd bind");
        return 1;
    }
    b = bport > 0 ? udp_beacon() : -1;
    fprintf(stderr, "aaappd: port %d beacon %d dir %s\n", port, bport, dir);
    for (;;) {
        fd_set fs;
        struct timeval tv;
        time_t now = time(0);
        if (b >= 0 && now - last >= 2) {
            beacon(b);
            last = now;
        }
        FD_ZERO(&fs);
        FD_SET(l, &fs);
        tv.tv_sec = 1;
        tv.tv_usec = 0;
        if (select(l + 1, &fs, 0, 0, &tv) > 0) {
            int s = accept(l, 0, 0);
            if (s >= 0) {
                handle(s);
                close(s);
            }
        }
    }
}

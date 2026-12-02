/* RC42: phone app link (link=1 in aa.cfg) -> <card>/mods/log/aalink.log
 *
 * A way for our own Android app to reach the radio while the phone's WLAN is
 * busy with the wireless Android Auto dongle: the app talks to the dongle
 * (aa-proxy-rs, WebSocket), a WASM hook there (features/aa-link/dongle-hook)
 * puts one extra frame into the Android Auto stream towards the radio:
 * control channel 0, message type LINK_TYPE (0x4d32), payload = text
 * "key=value" (printable ASCII, at most 200 bytes, key [a-z0-9_]{1,16}).
 *
 * six_route (control channel wrapper, RC31) hands every message of that type
 * to link_msg and returns 0, so the VW library never sees it (no
 * "unexpected message" answer). With link=0 the message is dropped silently.
 *
 *   limit=<v> ..   -> /ramdisk/sdmods/aaapp/limit.txt  (hmi-ext aacar {limapp}:
 *                     first word km/h or "frei", used while the file is fresh)
 *   <key>=<v>      -> /ramdisk/sdmods/aalink/<key>.txt (nobody reads these yet)
 *
 * The file is rewritten in place with one write() of a blank padded record
 * (32 bytes + newline, longer values: whole text, then truncating open), so a
 * reader never finds it empty; every message renews the file time. The
 * directory is created on demand (mkdir PLT 0x104a28).
 *
 * Runs in the receive thread: one small ramdisk write per message; the SD log
 * gets a line only when the text changes and for every 12th repeat.
 *
 *   L #<count> len=<n> <text>   message as received
 *   W <file> rc=<bytes|-1>      file written
 *   E <reason> len=<n>          rejected
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define LINK_REC 32
#define LINK_REPEAT 12
#define OEM_MKDIR ((int (*)(const char *, int))0x104a28)

static const char link_default_log[] = "aalink.log";
static const char link_head[] =
    "# aalink v1 (RC42): s.ms L message from the phone app (#count, repeats every 12th) | W file written | E rejected\n";
static const char link_dir_app[] = "/ramdisk/sdmods/aaapp";
static const char link_dir_gen[] = "/ramdisk/sdmods/aalink";
static const char link_key_limit[] = "limit";
static const char link_ext[] = ".txt";
static const char link_slash[] = "/";
static const char f_lmsg[] = "%u.%03u L #%u len=%u %s\n";
static const char f_lfile[] = "%u.%03u W %s rc=%d\n";
static const char f_lerr[] = "%u.%03u E %s len=%u\n";
static const char s_l_bad[] = "bad message";

static void link_putl(six_state *s, const char *ln, int len, u32 cap)
{
    if (len > 0 && s->link_fd >= 0) oem_write(s->link_fd, ln, len < (int)cap ? (u32)len : cap - 1);
}
#define LINK_LOG(s, ...) do { char ln_[320]; link_putl(s, ln_, oem_snprintf(ln_, sizeof ln_, __VA_ARGS__), sizeof ln_); } while (0)

static int link_file(const char *dir, const char *key, const char *val, u32 vn, char *path, u32 cap)
{
    char rec[LINK_MAX + 1];
    char *d = path, *end = path + cap - 1;
    u32 i, n = vn < LINK_REC ? LINK_REC : vn;
    int fd, rc, flags = 0x1 | 0x100 | (vn > LINK_REC ? 0x200 : 0);   /* O_WRONLY | O_CREAT (| O_TRUNC) */
    d = put(d, end, dir);
    d = put(d, end, link_slash);
    d = put(d, end, key);
    d = put(d, end, link_ext);
    *d = 0;
    fd = OEM_OPEN(path, flags, 0644);
    if (fd < 0) {
        OEM_MKDIR(dir, 0755);
        fd = OEM_OPEN(path, flags, 0644);
        if (fd < 0) return -1;
    }
    for (i = 0; i < n; ++i) rec[i] = i < vn ? val[i] : ' ';
    rec[n] = '\n';
    rc = oem_write(fd, rec, n + 1);
    OEM_CLOSE(fd);
    return rc;
}

static void link_msg(six_state *s, const u8 *p, u32 n)
{
    struct cfg *c = cfg_get();
    char txt[LINK_MAX + 1], path[64];
    u32 i, eq = 0;
    int ok = p && n >= 3 && n <= LINK_MAX, dup, rc;
    if (!c->num[K_LINK]) return;
    if (!s->link_open) {
        s->link_open = 1;
        s->link_fd = log_open(0, link_default_log);
        if (s->link_fd >= 0) oem_write(s->link_fd, link_head, sizeof link_head - 1);
    }
    for (i = 0; ok && i < n; ++i) {
        char ch = (char)p[i];
        if (ch < 0x20 || ch > 0x7e) ok = 0;
        else if (!eq) {
            if (ch == '=') { eq = i; if (!i || i > 16) ok = 0; }
            else if (!((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '_')) ok = 0;
        }
        txt[i] = ch;
    }
    if (!ok || !eq) {
        SIX_T(s);
        LINK_LOG(s, f_lerr, s_, ms_, s_l_bad, n);
        return;
    }
    txt[n] = 0;
    dup = n == s->link_len;
    for (i = 0; dup && i < n; ++i) dup = s->link_last[i] == txt[i];
    for (i = 0; i < n; ++i) s->link_last[i] = txt[i];
    s->link_len = n;
    ++s->link_n;
    if (dup && ++s->link_rep < LINK_REPEAT) dup = 2;   /* quiet repeat */
    else s->link_rep = 0;
    if (dup != 2) {
        SIX_T(s);
        LINK_LOG(s, f_lmsg, s_, ms_, s->link_n, n, txt);
    }
    txt[eq] = 0;
    rc = link_file(same(txt, link_key_limit) ? link_dir_app : link_dir_gen, txt, txt + eq + 1, n - eq - 1, path, sizeof path);
    if (dup != 2 || rc < 0) {
        SIX_T(s);
        LINK_LOG(s, f_lfile, s_, ms_, path, rc);
    }
}
#else
static void link_msg(six_state *s, const u8 *p, u32 n) { (void)s; (void)p; (void)n; }
#endif

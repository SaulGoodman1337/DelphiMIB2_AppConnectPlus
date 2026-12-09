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
 * RC43 additions (same switch link=1):
 *   nav=<line>       one line for <card>/mods/log/nav.log, as if the phone had
 *                    sent it (aanav reads that file): "S 1", "T side=.. ev=..
 *                    ang=.. num=.. img=0 rlen=0 road=<hex utf8>", "D m=.. s=..
 *                    e3=0 u=0", "S 2". Goes through the nav trace ring
 *                    (navtrace=1) with its time stamp, else appended directly.
 *   ram=<rel>|<text> writes /ramdisk/sdmods/<rel> (e.g. aa_battery,
 *                    media/now.txt); "\n" in the text becomes a line break.
 *   Binary requests, message type LINK_BIN (0x4d34), for the maintenance
 *   page of the app: payload op u8, seq u16 (big endian), arguments.
 *     1 INFO                      -> text "RC43-AA6M card=<card> ..."
 *     2 READ  off u32, len u16, path  -> up to 4000 bytes (status 1 = end)
 *     3 OPENW mode u8 (0 new, 1 append), path   (creates parent dirs)
 *     4 WRITE off u32, data       -> answer only on error (off must match)
 *     5 CLOSE                     -> u32 bytes written
 *     6 REMOVE path   7 LIST start u16, path -> more u8 + "name\n"...
 *     8 MKDIR path
 *   Paths: relative to the card ("mods/log/aa6.log"), or "ram/<rel>" for
 *   /ramdisk/sdmods/<rel>. No "..", no leading "/", printable ASCII.
 *   The answer goes to the phone as control message LINK_REPLY (0x4d33):
 *   op u8, seq u16, status s8, data. The hook keeps a copy for the app and
 *   replaces the frame by a PingRequest before it reaches the phone.
 *   Directory listing reads the QNX dirent records from read() on the
 *   directory (AndroidAuto imports no opendir).
 * RC59 addition (same switch link=1): clear text answers for the aa-proxy-rs
 *   patch plain_link (passthrough, MITM off). Without MITM the dongle cannot
 *   read encrypted frames, so it sends "plain=1" (clear text 0x4d32, once per
 *   session, before anything else). link_msg sets link_plain and answers at
 *   once with op 0 (hello, data "RC60-AA7E plain") through
 *   MessageRouter::queueOutgoingUnencrypted (lib 0x7f758, checked against the
 *   prologue word). From then on every 0x4d33 answer goes out unencrypted
 *   (frame flags without 0x08) until the next session start (link_session
 *   resets it) or "plain=0". The dongle sends binary requests only after the
 *   hello answer. MITM + hook never send plain=1: answers stay encrypted.
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define LINK_REC 32
#define LINK_REPEAT 12
#define OEM_MKDIR ((int (*)(const char *, int))0x104a28)
/* RC43: PLT stubs, checked against .rel.plt (stub -> GOT slot): remove 0x1761d8,
 * fopen 0x1762c0, fseek 0x1763bc, fread 0x1762b8, fclose 0x1762ac */
#define OEM_REMOVE ((int (*)(const char *))0x1049d4)
#define OEM_FOPEN  ((void *(*)(const char *, const char *))0x104c8c)
#define OEM_FSEEK  ((int (*)(void *, long, int))0x104f80)
#define OEM_FREAD  ((u32 (*)(void *, u32, u32, void *))0x104c74)
#define OEM_FCLOSE ((int (*)(void *))0x104c50)
#define LINK_DATA 4000

static const char link_default_log[] = "aalink.log";
static const char link_head[] =
    "# aalink v2 (RC43): s.ms L message from the phone app (#count, repeats every 12th) | W file written | E rejected | B binary request (op seq status len path) | S session start (RC57) | P clear text answers on/off (RC59)\n";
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


/* ---------------- RC43 ---------------- */
static const char link_key_nav[] = "nav";
static const char link_key_ram[] = "ram";
static const char link_nav_name[] = "nav.log";
static const char link_ram_dir[] = "/ramdisk/sdmods/";
static const char link_ram_pfx[] = "ram/";
static const char link_rb[] = "rb";
static const char link_rc[] = "RC43-AA6M";
static const char f_linfo[] = "%s card=%s link=%d nav=%d wopen=%u";
static const char f_lsess[] = "%u.%03u S session control wrapper=1 rewraps=%u\n";   /* RC57 */
static const char link_key_plain[] = "plain";   /* RC59 */
static const char link_hello[] = "RC60-AA7E plain";
static const char f_lplain[] = "%u.%03u P plain=%u answers=%s sent=%u\n";
static const char s_lp_clear[] = "clear";
static const char s_lp_enc[] = "encrypted";
static const char f_lbin[] = "%u.%03u B op=%u seq=%u st=%d len=%u %s\n";

static u32 link_slen(const char *a) { u32 i = 0; while (a[i]) ++i; return i; }
static int link_pfx(const u8 *a, const char *b, u32 k) { u32 i; for (i = 0; i < k; ++i) if (a[i] != (u8)b[i]) return 0; return 1; }

/* relative path ok: printable, no "..", no leading '/', no backslash */
static int link_rel_ok(const char *r, u32 n)
{
    u32 i;
    if (!n || n > 120 || r[0] == '/') return 0;
    for (i = 0; i < n; ++i) {
        char c = r[i];
        if (c < 0x21 || c > 0x7e || c == '\\') return 0;
        if (c == '.' && i + 1 < n && r[i + 1] == '.') return 0;
    }
    return 1;
}

/* card root ("/sdc1") from /ramdisk/sdmods/card; 0 if unknown */
static int link_card(char *root, u32 cap)
{
    int fd = OEM_OPEN(card_file, 0), n;
    if (fd < 0) return 0;
    n = OEM_READ(fd, root, cap - 1);
    OEM_CLOSE(fd);
    while (n > 0 && (root[n - 1] == '\n' || root[n - 1] == '\r' || root[n - 1] == ' ' || root[n - 1] == '/')) --n;
    if (n <= 0 || root[0] != '/') return 0;
    root[n] = 0;
    return 1;
}

/* full path from a request path (not 0-terminated); 0 = rejected */
static int link_path(const u8 *r, u32 n, char *out, u32 cap)
{
    char root[32], *d = out, *end = out + cap - 1;
    u32 i, k = link_slen(link_ram_pfx);
    if (!link_rel_ok((const char *)r, n)) return 0;
    if (n > k && link_pfx(r, link_ram_pfx, k)) {
        d = put(d, end, link_ram_dir);
        r += k; n -= k;
    } else {
        if (!link_card(root, sizeof root)) return 0;
        d = put(d, end, root);
        d = put(d, end, link_slash);
    }
    for (i = 0; i < n && d < end; ++i) *d++ = (char)r[i];
    *d = 0;
    return i == n;
}

/* mkdir for every parent of path (errors ignored: most exist) */
static void link_parents(char *path)
{
    char *q;
    for (q = path + 1; *q; ++q)
        if (*q == '/') { *q = 0; OEM_MKDIR(path, 0755); *q = '/'; }
}

static int link_nav(six_state *s, const char *v, u32 vn)
{
    char ln[NAV_LINE];
    int t, fd, rc;
    u32 i;
    if (nav && nav->sec0) {
        t = stamp(nav, ln);
        if (t < 0 || t >= NAV_LINE - 2) t = 0;
    } else {
        SIX_T(s);
        t = oem_snprintf(ln, NAV_LINE, f_time, s_, ms_);
        if (t < 0 || t >= NAV_LINE - 2) t = 0;
    }
    for (i = 0; i < vn && (u32)t < NAV_LINE - 2; ++i) ln[t++] = v[i];
    ln[t++] = '\n';
    ln[t] = 0;
    if (nav && nav->sec0) { emit(nav, ln); return t; }
    fd = log_open(0, nav_default_log);
    if (fd < 0) return -1;
    rc = oem_write(fd, ln, (u32)t);
    OEM_CLOSE(fd);
    return rc;
}

static int link_ram(const char *v, char *path, u32 cap)
{
    char buf[LINK_MAX + 1], *d = path, *end = path + cap - 1;
    u32 i = 0, k = 0, rn;
    int fd, rc;
    while (v[i] && v[i] != '|') ++i;
    rn = i;
    if (v[i] != '|' || !link_rel_ok(v, rn)) { *path = 0; return -2; }
    d = put(d, end, link_ram_dir);
    for (i = 0; i < rn && d < end; ++i) *d++ = v[i];
    *d = 0;
    for (i = rn + 1; v[i]; ++i) {
        if (v[i] == '\\' && v[i + 1] == 'n') { buf[k++] = '\n'; ++i; }
        else buf[k++] = v[i];
    }
    link_parents(path);
    fd = OEM_OPEN(path, 0x1 | 0x100 | 0x200, 0644);
    if (fd < 0) return -1;
    rc = oem_write(fd, buf, k);
    OEM_CLOSE(fd);
    return rc;
}

static void link_reply(six_state *s, u32 op, u32 seq, int st, const void *data, u32 dn)
{
    u8 *o = s->link_out;
    if (dn > LINK_OUT) dn = LINK_OUT;
    o[0] = 0x4d; o[1] = 0x33; o[2] = (u8)op; o[3] = (u8)(seq >> 8); o[4] = (u8)seq; o[5] = (u8)st;
    if (data && dn && data != o + 6) oem_memcpy(o + 6, data, dn);
    if (!s->router || !s->qout) return;
    if (s->link_plain && *(volatile u32 *)(s->lib + LIB_SIX_QOUTU) == LIB_SIX_QOUT_W) {   /* RC59 */
        ++s->link_pn;
        ((six_qout_fn)(s->lib + LIB_SIX_QOUTU))(s->router, 0, o, 6 + dn);
        return;
    }
    s->qout(s->router, 0, o, 6 + dn);
}

static u32 be32(const u8 *p) { return (u32)p[0] << 24 | (u32)p[1] << 16 | (u32)p[2] << 8 | p[3]; }

/* QNX directory read: dirent records (ino 8, offset 8, reclen s16, namelen s16, name) */
static int link_list(six_state *s, const char *path, u32 start, u8 *out, u32 cap, u32 *len)
{
    u8 b[2048];
    int fd = OEM_OPEN(path, 0), n, st = 0;
    u32 idx = 0, w = 1;
    if (fd < 0) return -2;
    out[0] = 0;
    while ((n = OEM_READ(fd, b, sizeof b)) > 0) {
        u32 o = 0;
        while (o + 20 <= (u32)n) {
            u32 rl = (u32)(b[o + 16] | b[o + 17] << 8), nl = (u32)(b[o + 18] | b[o + 19] << 8);
            if (rl < 20 || o + rl > (u32)n || nl > rl - 20) { st = -6; break; }
            if (!(nl == 1 && b[o + 20] == '.') && !(nl == 2 && b[o + 20] == '.' && b[o + 21] == '.')) {
                if (idx >= start) {
                    if (w + nl + 1 > cap) { out[0] = 1; break; }
                    oem_memcpy(out + w, b + o + 20, nl);
                    w += nl;
                    out[w++] = '\n';
                }
                ++idx;
            }
            o += rl;
        }
        if (st || out[0]) break;
    }
    OEM_CLOSE(fd);
    (void)s;
    *len = w;
    return st;
}

static void link_bin(six_state *s, void *self, const u8 *p, u32 n)
{
    struct cfg *c = cfg_get();
    char path[160], root[32];
    u32 op, seq, dn = 0, a;
    int st = 0, quiet = 0;
    u8 *o = s->link_out + 6;
    (void)self;
    if (!c->num[K_LINK] || !p || n < 3) return;
    if (!s->link_open) {
        s->link_open = 1;
        s->link_fd = log_open(0, link_default_log);
        if (s->link_fd >= 0) oem_write(s->link_fd, link_head, sizeof link_head - 1);
    }
    op = p[0]; seq = (u32)p[1] << 8 | p[2];
    p += 3; n -= 3;
    path[0] = 0;
    ++s->link_bn;
    switch (op) {
    case 1:
        if (!link_card(root, sizeof root)) root[0] = 0;
        a = (u32)oem_snprintf((char *)o, LINK_OUT, f_linfo, link_rc, root, c->num[K_LINK], nav && nav->sec0 ? 1 : 0, s->link_wopen);
        dn = a < LINK_OUT ? a : 0;
        break;
    case 2: {
        void *f;
        u32 off, len;
        if (n < 7 || !link_path(p + 6, n - 6, path, sizeof path)) { st = -1; break; }
        off = be32(p); len = (u32)p[4] << 8 | p[5];
        if (len > LINK_DATA) len = LINK_DATA;
        f = OEM_FOPEN(path, link_rb);
        if (!f) { st = -2; break; }
        if (off && OEM_FSEEK(f, (long)off, 0) != 0) { OEM_FCLOSE(f); st = -3; break; }
        dn = OEM_FREAD(o, 1, len, f);
        OEM_FCLOSE(f);
        if (dn > len) dn = 0;
        if (dn < len) st = 1;
        quiet = 1;
        break;
    }
    case 3:
        if (n < 2 || !link_path(p + 1, n - 1, path, sizeof path)) { st = -1; break; }
        if (s->link_wopen) { OEM_CLOSE(s->link_wfd); s->link_wopen = 0; }
        link_parents(path);
        s->link_wfd = OEM_OPEN(path, 0x1 | 0x100 | (p[0] ? 0x8 : 0x200), 0644);
        if (s->link_wfd < 0) { st = -2; break; }
        s->link_wopen = 1;
        s->link_wpos = 0;
        break;
    case 4:
        if (!s->link_wopen) { st = -4; break; }
        if (n < 4 || be32(p) != s->link_wpos) { st = -5; break; }
        if (n > 4) {
            int w = oem_write(s->link_wfd, p + 4, n - 4);
            if (w != (int)(n - 4)) { st = -2; break; }
            s->link_wpos += n - 4;
        }
        return;   /* no answer on success */
    case 5:
        a = s->link_wpos;
        if (s->link_wopen) { OEM_CLOSE(s->link_wfd); s->link_wopen = 0; } else st = -4;
        o[0] = (u8)(a >> 24); o[1] = (u8)(a >> 16); o[2] = (u8)(a >> 8); o[3] = (u8)a;
        dn = 4;
        break;
    case 6:
        if (!link_path(p, n, path, sizeof path)) { st = -1; break; }
        st = OEM_REMOVE(path) == 0 ? 0 : -2;
        break;
    case 7:
        if (n < 3 || !link_path(p + 2, n - 2, path, sizeof path)) { st = -1; break; }
        st = link_list(s, path, (u32)p[0] << 8 | p[1], o, LINK_DATA, &dn);
        quiet = 1;
        break;
    case 8:
        if (!link_path(p, n, path, sizeof path)) { st = -1; break; }
        a = link_slen(path);
        if (a + 1 < sizeof path) { path[a] = '/'; path[a + 1] = 0; link_parents(path); path[a] = 0; }
        break;
    default:
        st = -7;
    }
    if (!quiet || st < 0) {
        SIX_T(s);
        LINK_LOG(s, f_lbin, s_, ms_, op, seq, st, dn, path);
    }
    link_reply(s, op, seq, st, o, dn);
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
    if (same(txt, link_key_plain)) {   /* RC59: hello of aa-proxy-rs plain_link */
        s->link_plain = n - eq - 1 == 1 && txt[eq + 1] == '1';
        if (s->link_plain) link_reply(s, 0, 0, 0, link_hello, sizeof link_hello - 1);
        SIX_T(s);
        LINK_LOG(s, f_lplain, s_, ms_, s->link_plain, s->link_plain ? s_lp_clear : s_lp_enc, s->link_pn);
        return;
    }
    if (same(txt, link_key_nav)) {
        rc = link_nav(s, txt + eq + 1, n - eq - 1);
        if (dup != 2 || rc < 0) { SIX_T(s); LINK_LOG(s, f_lfile, s_, ms_, link_nav_name, rc); }
        return;
    }
    if (same(txt, link_key_ram)) {
        rc = link_ram(txt + eq + 1, path, sizeof path);
        if (dup != 2 || rc < 0) { SIX_T(s); LINK_LOG(s, f_lfile, s_, ms_, path, rc); }
        return;
    }
    rc = link_file(same(txt, link_key_limit) ? link_dir_app : link_dir_gen, txt, txt + eq + 1, n - eq - 1, path, sizeof path);
    if (dup != 2 || rc < 0) {
        SIX_T(s);
        LINK_LOG(s, f_lfile, s_, ms_, path, rc);
    }
}
#else
static void link_msg(six_state *s, const u8 *p, u32 n) { (void)s; (void)p; (void)n; }
static void link_bin(six_state *s, void *self, const u8 *p, u32 n) { (void)s; (void)self; (void)p; (void)n; }
#endif

/* RC57: called from six_ctl at every session start while the control channel
 * wrapper is in place. aalink.log now always exists with link=1, so a missing
 * L/B line after a test means the dongle frames really did not arrive. */
static void link_session(six_state *s, const struct cfg *c)
{
    s->link_plain = 0;   /* RC59: a new session starts encrypted (MITM or no dongle patch) */
    if (!c->num[K_LINK]) return;
    if (!s->link_open) {
        s->link_open = 1;
        s->link_fd = log_open(0, link_default_log);
        if (s->link_fd >= 0) oem_write(s->link_fd, link_head, sizeof link_head - 1);
    }
    {
        SIX_T(s);
        LINK_LOG(s, f_lsess, s_, ms_, s->ctl_n);
    }
}

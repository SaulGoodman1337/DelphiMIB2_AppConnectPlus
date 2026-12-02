/*
 * mibdump - Rohabbild eines Geraets/einer Datei auf die SD-Karte (MIB2 Delphi)
 *
 * Liest die Quelle AUSSCHLIESSLICH mit O_RDONLY und schreibt nur in ein
 * Zielverzeichnis, das das Backup-Skript vorher mit der Markierungsdatei
 * ".mibbackup" angelegt hat. Ziele unter internen Pfaden (/dev, /ffs,
 * /extbin, /persistence, /proc, /ifs*, /lng, /media, /etc, /ramdisk, /tmp)
 * werden abgelehnt. Vorhandene Dateien werden nie ueberschrieben (O_EXCL).
 *
 *   mibdump size   <quelle>                    Groesse in Byte (lseek64 SEEK_END)
 *   mibdump free   <verzeichnis>               freie Byte (statvfs64)
 *   mibdump dump   <quelle> <zielverz> <name> [teil_MiB] [statusdatei]
 *        schreibt <name>.000, <name>.001, ... (je teil_MiB, Standard 1024),
 *        <name>.sha256 (SHA-256 je Teil, Format "sha256sum -c") und
 *        <name>.info (Quelle, Groesse, SHA-256 des Gesamtabbilds).
 *   mibdump verify <zielverz> <name>           liest alle Teile von der Karte
 *        zurueck und vergleicht mit <name>.sha256 (Kartenfehler finden)
 *   mibdump hash   <datei>                     SHA-256 einer Datei
 *
 * Exit: 0 ok, 1 Lese-/Schreibfehler, 2 Aufruf/Schutzregel verletzt.
 *
 * Bewusst ohne stdio-Datenobjekte und ohne 64-Bit-Division (keine
 * libgcc-Abhaengigkeit), damit der Build auch ohne SDK-crt laeuft.
 */
#include <stddef.h>
#include <stdint.h>

/* ---- libc.so.3 (QNX 6.5) ---- */
typedef long long off64_t_;
extern int open(const char *, int, ...);
extern int open64(const char *, int, ...);
extern int close(int);
extern int read(int, void *, unsigned);
extern int write(int, const void *, unsigned);
extern off64_t_ lseek64(int, off64_t_, int);
extern int fsync(int);
extern void *malloc(unsigned);
extern int *__get_errno_ptr(void);
extern char *strerror(int);
extern unsigned strlen(const char *);
extern int strcmp(const char *, const char *);
extern int strncmp(const char *, const char *, unsigned);
extern void *memcpy(void *, const void *, unsigned);
extern void *memset(void *, int, unsigned);
extern int atoi(const char *);
extern long time(long *);
extern int statvfs64(const char *, void *);
extern int access(const char *, int);
extern int unlink(const char *);
extern int rename(const char *, const char *);

/* QNX <fcntl.h> (HOST: Linux-Test auf dem PC, siehe ../tests) */
#ifdef HOST
#define O_RDONLY    0
#define O_WRONLY    1
#define O_CREAT     0x40
#define O_TRUNC     0x200
#define O_EXCL      0x80
#define O_LARGEFILE 0
#define SEEK_SET 0
#define SEEK_END 2
extern int *__errno_location(void);
int *__get_errno_ptr(void) { return __errno_location(); }
#else
#define O_RDONLY    0x0000
#define O_WRONLY    0x0001
#define O_CREAT     0x0100
#define O_TRUNC     0x0200
#define O_EXCL      0x0400
#define O_LARGEFILE 0x8000
#define SEEK_SET 0
#define SEEK_END 2
#endif

/* ARM-EABI-Hilfen, die clang fuer Struktur-Kopien erzeugt (QNX-libc hat sie nicht) */
void __aeabi_memcpy(void *d, const void *s, unsigned n) { memcpy(d, s, n); }
void __aeabi_memcpy4(void *d, const void *s, unsigned n) { memcpy(d, s, n); }
void __aeabi_memcpy8(void *d, const void *s, unsigned n) { memcpy(d, s, n); }
void __aeabi_memclr(void *d, unsigned n) { memset(d, 0, n); }
void __aeabi_memclr4(void *d, unsigned n) { memset(d, 0, n); }
void __aeabi_memclr8(void *d, unsigned n) { memset(d, 0, n); }

#define BUF (1u << 20)                 /* 1 MiB Lesepuffer */

static int errno_(void) { return *__get_errno_ptr(); }

/* ---------------- Ausgabe ---------------- */
static void wr(int fd, const char *s) { if (s) write(fd, s, strlen(s)); }
static void out(const char *s) { wr(1, s); }
static void err(const char *s) { wr(2, s); }

static char *u64s(uint64_t v, char *b)     /* Dezimal ohne Division durch 64 Bit */
{
    char t[24]; int n = 0;
    if (!v) t[n++] = '0';
    while (v) {
        /* v / 10 ueber Schieben und Abziehen (kein __aeabi_uldivmod) */
        uint64_t q = (v >> 1) + (v >> 2);
        q += q >> 4; q += q >> 8; q += q >> 16; q += q >> 32; q >>= 3;
        uint64_t r = v - ((q << 3) + (q << 1));
        while (r >= 10) { q++; r -= 10; }
        t[n++] = (char)('0' + (int)r); v = q;
    }
    int i = 0; while (n) b[i++] = t[--n]; b[i] = 0; return b;
}
static void outu(uint64_t v) { char b[24]; out(u64s(v, b)); }
static char *cat3(char *d, const char *a, const char *b, const char *c)
{
    unsigned i = 0, k;
    for (k = 0; a && a[k]; k++) d[i++] = a[k];
    for (k = 0; b && b[k]; k++) d[i++] = b[k];
    for (k = 0; c && c[k]; k++) d[i++] = c[k];
    d[i] = 0; return d;
}

/* ---------------- SHA-256 ---------------- */
typedef struct { uint32_t h[8]; uint64_t len; uint8_t b[64]; unsigned n; } sha_t;
static const uint32_t K[64] = {
0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2};
#define ROR(x,n) (((x) >> (n)) | ((x) << (32 - (n))))
static void sha_blk(sha_t *s, const uint8_t *p)
{
    uint32_t w[64], a, b, c, d, e, f, g, h, t1, t2; int i;
    for (i = 0; i < 16; i++)
        w[i] = (uint32_t)p[4*i] << 24 | (uint32_t)p[4*i+1] << 16 | (uint32_t)p[4*i+2] << 8 | p[4*i+3];
    for (; i < 64; i++)
        w[i] = (ROR(w[i-2],17) ^ ROR(w[i-2],19) ^ (w[i-2] >> 10)) + w[i-7]
             + (ROR(w[i-15],7) ^ ROR(w[i-15],18) ^ (w[i-15] >> 3)) + w[i-16];
    a = s->h[0]; b = s->h[1]; c = s->h[2]; d = s->h[3];
    e = s->h[4]; f = s->h[5]; g = s->h[6]; h = s->h[7];
    for (i = 0; i < 64; i++) {
        t1 = h + (ROR(e,6) ^ ROR(e,11) ^ ROR(e,25)) + ((e & f) ^ (~e & g)) + K[i] + w[i];
        t2 = (ROR(a,2) ^ ROR(a,13) ^ ROR(a,22)) + ((a & b) ^ (a & c) ^ (b & c));
        h = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2;
    }
    s->h[0] += a; s->h[1] += b; s->h[2] += c; s->h[3] += d;
    s->h[4] += e; s->h[5] += f; s->h[6] += g; s->h[7] += h;
}
static void sha_init(sha_t *s)
{
    static const uint32_t iv[8] = {0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,
                                   0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19};
    memcpy(s->h, iv, sizeof iv); s->len = 0; s->n = 0;
}
static void sha_add(sha_t *s, const uint8_t *p, unsigned n)
{
    s->len += n;
    if (s->n) {
        while (n && s->n < 64) { s->b[s->n++] = *p++; n--; }
        if (s->n == 64) { sha_blk(s, s->b); s->n = 0; }
    }
    while (n >= 64) { sha_blk(s, p); p += 64; n -= 64; }
    while (n) { s->b[s->n++] = *p++; n--; }
}
static void sha_hex(sha_t *s0, char *hex)     /* s0 bleibt unveraendert */
{
    sha_t s = *s0; uint64_t bits = s.len << 3; int i;
    uint8_t pad = 0x80, z = 0, L[8];
    sha_add(&s, &pad, 1);
    while (s.n != 56) sha_add(&s, &z, 1);
    for (i = 0; i < 8; i++) L[i] = (uint8_t)(bits >> (56 - 8*i));
    sha_add(&s, L, 8);
    for (i = 0; i < 32; i++) {
        uint8_t v = (uint8_t)(s.h[i >> 2] >> (24 - 8*(i & 3)));
        hex[2*i] = "0123456789abcdef"[v >> 4]; hex[2*i+1] = "0123456789abcdef"[v & 15];
    }
    hex[64] = 0;
}

/* ---------------- Schutzregeln ---------------- */
static int bad_target(const char *d)
{
    static const char *deny[] = { "/dev", "/ffs", "/extbin", "/persistence", "/proc",
        "/ifs", "/lng", "/media", "/etc", "/ramdisk", "/tmp", "/home", "/scripts",
        "/usr", "/bin", "/sbin", "/lib", 0 };
    char m[512]; int i;
    if (!d || d[0] != '/' || strlen(d) > 400) return 1;
    for (i = 0; d[i]; i++) if (d[i] == '.' && d[i+1] == '.') return 1;
    for (i = 0; deny[i]; i++) {
        unsigned n = strlen(deny[i]);
        if (!strncmp(d, deny[i], n) && (d[n] == 0 || d[n] == '/' || deny[i][1] == 'i')) return 1;
    }
    if (!strcmp(d, "/")) return 1;
    /* nur in vom Backup-Skript vorbereitete Verzeichnisse schreiben */
    if (access(cat3(m, d, "/.mibbackup", 0), 0) != 0) return 1;
    return 0;
}
static int bad_name(const char *n)
{
    int i;
    if (!n || !n[0] || strlen(n) > 40) return 1;
    for (i = 0; n[i]; i++) {
        char c = n[i];
        if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-'))
            return 1;
    }
    return 0;
}

/* ---------------- Hilfen ---------------- */
static int rd_full(int fd, uint8_t *b, unsigned want)  /* -1 Fehler, sonst gelesene Byte */
{
    unsigned got = 0;
    while (got < want) {
        int r = read(fd, b + got, want - got);
        if (r < 0) { if (errno_() == 4 /*EINTR*/) continue; return -1; }
        if (r == 0) break;
        got += (unsigned)r;
    }
    return (int)got;
}
static int wr_full(int fd, const uint8_t *b, unsigned n)
{
    while (n) {
        int w = write(fd, b, n);
        if (w <= 0) { if (w < 0 && errno_() == 4) continue; return -1; }
        b += w; n -= (unsigned)w;
    }
    return 0;
}
static uint64_t dev_size(const char *src)
{
    int fd = open64(src, O_RDONLY | O_LARGEFILE);
    off64_t_ e;
    if (fd < 0) return 0;
    e = lseek64(fd, 0, SEEK_END);
    close(fd);
    return e > 0 ? (uint64_t)e : 0;
}
static void put_status(const char *sf, const char *name, uint64_t done, uint64_t total,
                       long t0, const char *state)
{
    char p[600], b[24]; int fd; long dt;
    if (!sf || !sf[0]) return;
    cat3(p, sf, ".part", 0);
    fd = open(p, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) return;
    dt = time(0) - t0; if (dt < 1) dt = 1;
    wr(fd, state); wr(fd, " "); wr(fd, name); wr(fd, " ");
    wr(fd, u64s(done >> 20, b)); wr(fd, " MiB von ");
    wr(fd, total ? u64s(total >> 20, b) : "?"); wr(fd, " MiB");
    if (total) {
        unsigned dm = (unsigned)(done >> 20), tm = (unsigned)(total >> 20);
        unsigned pct = (dm * 100u) / (tm ? tm : 1u);
        wr(fd, ", "); wr(fd, u64s(pct > 100 ? 100 : pct, b)); wr(fd, " %");
    }
    wr(fd, ", "); wr(fd, u64s((unsigned)(done >> 20) / (unsigned)dt, b)); wr(fd, " MiB/s, ");
    wr(fd, u64s((uint64_t)dt, b)); wr(fd, " s\n");
    close(fd);
    rename(p, sf);
}

/* ---------------- dump ---------------- */
static int do_dump(const char *src, const char *dir, const char *name, unsigned part_mib, const char *sf)
{
    uint8_t *buf; sha_t all, part; char path[600], hex[65], suf[8], b[24];
    int in, o = -1, sumfd, inf, idx = 0, rc = 0;
    uint64_t total, done = 0, pdone = 0, plimit, next_rep = 0;
    long t0 = time(0);

    if (bad_target(dir)) { err("FEHLER: Zielverzeichnis nicht erlaubt (nur vorbereitete Karte)\n"); return 2; }
    if (bad_name(name)) { err("FEHLER: ungueltiger Name\n"); return 2; }
    if (part_mib < 16 || part_mib > 2048) part_mib = 1024;   /* FAT32: < 4 GiB */
    plimit = (uint64_t)part_mib << 20;

    total = dev_size(src);
    in = open64(src, O_RDONLY | O_LARGEFILE);
    if (in < 0) { err("FEHLER: Quelle nicht lesbar: "); err(src); err(": "); err(strerror(errno_())); err("\n"); return 1; }
    buf = malloc(BUF);
    if (!buf) { close(in); err("FEHLER: kein Speicher\n"); return 1; }

    sumfd = open(cat3(path, dir, "/", cat3((char[64]){0}, name, ".sha256", 0)), O_WRONLY | O_CREAT | O_EXCL, 0644);
    if (sumfd < 0) { close(in); err("FEHLER: "); err(path); err(" existiert oder nicht schreibbar\n"); return 1; }

    out("Quelle "); out(src); out(": "); if (total) { outu(total); out(" Byte"); } else out("Groesse unbekannt, lese bis Ende"); out("\n");
    sha_init(&all);
    for (;;) {
        int r = rd_full(in, buf, BUF);
        if (r < 0) {
            err("FEHLER: Lesefehler bei Byte "); { char t[24]; err(u64s(done, t)); } err(": "); err(strerror(errno_())); err("\n");
            rc = 1; break;
        }
        if (r == 0) break;
        if (total && done + (unsigned)r > total) r = (int)(total - done);   /* nie ueber Geraeteende */
        {
            unsigned off = 0;
            while (off < (unsigned)r) {
                unsigned n = (unsigned)r - off;
                if (o < 0) {
                    suf[0] = '.'; suf[1] = (char)('0' + idx / 100); suf[2] = (char)('0' + (idx / 10) % 10);
                    suf[3] = (char)('0' + idx % 10); suf[4] = 0;
                    cat3(path, dir, "/", name); cat3(path, path, suf, 0);
                    o = open(path, O_WRONLY | O_CREAT | O_EXCL, 0644);
                    if (o < 0) { err("FEHLER: Teil nicht anlegbar: "); err(path); err(": "); err(strerror(errno_())); err("\n"); rc = 1; break; }
                    sha_init(&part); pdone = 0;
                }
                if (pdone + n > plimit) n = (unsigned)(plimit - pdone);
                if (wr_full(o, buf + off, n)) { err("FEHLER: Schreibfehler auf der Karte (voll?): "); err(strerror(errno_())); err("\n"); rc = 1; break; }
                sha_add(&part, buf + off, n); sha_add(&all, buf + off, n);
                pdone += n; done += n; off += n;
                if (pdone == plimit) {
                    fsync(o); close(o); o = -1;
                    sha_hex(&part, hex);
                    wr(sumfd, hex); wr(sumfd, "  "); wr(sumfd, name); wr(sumfd, suf); wr(sumfd, "\n");
                    idx++;
                    if (idx > 999) { err("FEHLER: zu viele Teile\n"); rc = 1; break; }
                }
            }
            if (rc) break;
        }
        if (done >= next_rep) {
            put_status(sf, name, done, total, t0, "LAEUFT");
            out("  "); outu(done >> 20); out(" MiB"); if (total) { out(" / "); outu(total >> 20); out(" MiB"); } out("\n");
            next_rep = done + (64u << 20);
        }
        if (total && done >= total) break;
    }
    if (o >= 0) {
        fsync(o); close(o);
        sha_hex(&part, hex);
        wr(sumfd, hex); wr(sumfd, "  "); wr(sumfd, name); wr(sumfd, suf); wr(sumfd, "\n");
        idx++;
    }
    close(in);
    if (!rc && total && done != total) { err("FEHLER: vorzeitiges Ende der Quelle\n"); rc = 1; }
    if (!rc && done == 0) { err("FEHLER: Quelle leer\n"); rc = 1; }
    fsync(sumfd); close(sumfd);

    sha_hex(&all, hex);
    inf = open(cat3(path, dir, "/", cat3((char[64]){0}, name, ".info", 0)), O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (inf >= 0) {
        wr(inf, "quelle="); wr(inf, src); wr(inf, "\n");
        wr(inf, "groesse_geraet="); wr(inf, u64s(total, b)); wr(inf, "\n");
        wr(inf, "groesse_gelesen="); wr(inf, u64s(done, b)); wr(inf, "\n");
        wr(inf, "teile="); wr(inf, u64s((uint64_t)idx, b)); wr(inf, "\n");
        wr(inf, "teilgroesse_mib="); wr(inf, u64s(part_mib, b)); wr(inf, "\n");
        wr(inf, "sha256_gesamt="); wr(inf, hex); wr(inf, "\n");
        wr(inf, "status="); wr(inf, rc ? "UNVOLLSTAENDIG" : "OK"); wr(inf, "\n");
        fsync(inf); close(inf);
    }
    put_status(sf, name, done, total, t0, rc ? "FEHLER" : "FERTIG");
    out(rc ? "UNVOLLSTAENDIG " : "OK "); out(name); out(": "); outu(done); out(" Byte in "); outu((uint64_t)idx);
    out(" Teil(en), SHA-256 gesamt "); out(hex); out("\n");
    return rc;
}

/* ---------------- verify ---------------- */
static int hexval(char c) { return (c >= '0' && c <= '9') ? c - '0' : (c >= 'a' && c <= 'f') ? c - 'a' + 10 : -1; }
static int do_verify(const char *dir, const char *name)
{
    char path[600], line[200], hex[65]; uint8_t *buf; int fd, n, ok = 0, bad = 0; unsigned li = 0;
    static char sums[64 * 1024]; int sl;
    if (bad_name(name)) return 2;
    fd = open(cat3(path, dir, "/", cat3((char[64]){0}, name, ".sha256", 0)), O_RDONLY);
    if (fd < 0) { err("FEHLER: "); err(path); err(" fehlt\n"); return 1; }
    sl = rd_full(fd, (uint8_t *)sums, sizeof sums - 1); close(fd);
    if (sl <= 0) { err("FEHLER: Pruefsummendatei leer\n"); return 1; }
    sums[sl] = 0;
    buf = malloc(BUF); if (!buf) return 1;
    for (n = 0; n <= sl; n++) {
        char c = sums[n];
        if (c != '\n' && c != 0) { if (li < sizeof line - 1) line[li++] = c; continue; }
        line[li] = 0;
        if (li > 66) {
            sha_t s; int f, r, k; const char *fn = line + 66;
            for (k = 0; k < 64; k++) if (hexval(line[k]) < 0) break;
            for (r = 0; fn[r]; r++) if (fn[r] == '/') k = 0;
            if (k == 64) {
                f = open64(cat3(path, dir, "/", fn), O_RDONLY | O_LARGEFILE);
                if (f < 0) { out("FEHLT  "); out(fn); out("\n"); bad++; }
                else {
                    sha_init(&s);
                    while ((r = rd_full(f, buf, BUF)) > 0) sha_add(&s, buf, (unsigned)r);
                    close(f);
                    sha_hex(&s, hex);
                    if (r == 0 && !strncmp(hex, line, 64)) { out("OK     "); ok++; }
                    else { out("FALSCH "); bad++; }
                    out(fn); out("\n");
                }
            }
        }
        li = 0;
    }
    out(name); out(": "); outu((uint64_t)ok); out(" Teil(e) ok, "); outu((uint64_t)bad); out(" fehlerhaft\n");
    return (bad || !ok) ? 1 : 0;
}

static int do_hash(const char *file)
{
    sha_t s; char hex[65]; uint8_t *buf = malloc(BUF); int f, r;
    if (!buf) return 1;
    f = open64(file, O_RDONLY | O_LARGEFILE);
    if (f < 0) { err("FEHLER: nicht lesbar\n"); return 1; }
    sha_init(&s);
    while ((r = rd_full(f, buf, BUF)) > 0) sha_add(&s, buf, (unsigned)r);
    close(f);
    if (r < 0) { err("FEHLER: Lesefehler\n"); return 1; }
    sha_hex(&s, hex); out(hex); out("  "); out(file); out("\n");
    return 0;
}

int main(int argc, char **argv)
{
    if (argc >= 3 && !strcmp(argv[1], "size")) {
        uint64_t s = dev_size(argv[2]);
        if (!s) { err("FEHLER: Groesse unbekannt\n"); return 1; }
        outu(s); out("\n"); return 0;
    }
    if (argc >= 3 && !strcmp(argv[1], "free")) {
        /* struct statvfs64 (QNX 6.5): 2x ulong, dann 6x uint64 (blocks, bfree, bavail, ...) */
        uint32_t v[64]; uint64_t bavail, frsize;
        memset(v, 0, sizeof v);
        if (statvfs64(argv[2], v) != 0) { err("FEHLER: statvfs64\n"); return 1; }
        frsize = v[1] ? v[1] : v[0];
        bavail = (uint64_t)v[6] | ((uint64_t)v[7] << 32);
        outu(bavail * frsize); out("\n"); return 0;
    }
    if (argc >= 5 && !strcmp(argv[1], "dump"))
        return do_dump(argv[2], argv[3], argv[4], argc >= 6 ? (unsigned)atoi(argv[5]) : 1024u, argc >= 7 ? argv[6] : 0);
    if (argc >= 4 && !strcmp(argv[1], "verify")) return do_verify(argv[2], argv[3]);
    if (argc >= 3 && !strcmp(argv[1], "hash")) return do_hash(argv[2]);
    err("Aufruf: mibdump size <quelle> | free <verz> | dump <quelle> <zielverz> <name> [teil_MiB] [status]\n"
        "        | verify <zielverz> <name> | hash <datei>\n");
    return 2;
}

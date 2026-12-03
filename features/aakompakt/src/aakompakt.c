/*
 * aakompakt: Kompaktanzeige mit Fahrzeugwerten ueber der Coolwalk-Wetterkachel (QNX 6.5, Delphi MIB2 STD2, P0879D).
 *
 * Ziel (Daniel 03.12.2026): AA geteilt, Navi gross, unten links statt Wetter eine Kachel mit Werten aus dem
 * Auto, unten rechts Spotify. Eine Handy-App kann keine Kachel in Coolwalk belegen, deshalb zeichnet das Radio
 * selbst: ein eigenes screen-Fenster (RGBA8888) liegt an der Stelle der Wetterkachel ueber dem AA-Bild.
 *
 * Warum das ueber dem AA-Bild liegt (Befund graphics.conf, extbin/apps/usr/lib/graphics/jacinto6):
 *   gfx = Pipeline 4, Hardware-ZOrder 3 (oberste DSS-Ebene); video1..3 = Pipeline 1..3, ZOrder 2..0.
 *   Fenster ohne eigene Pipeline werden in die gfx-Ebene komponiert (class framebuffer, pipeline 4).
 *   OEM AndroidAuto (FUN_0011ca74) setzt fuer sein Fenster NV12, USAGE 0x40c, eine Pipeline aus der
 *   Konfiguration und eine ZOrder, die die HMI ueber FUN_00112e18 -> FUN_0011d678 vorgibt. Liegt AA auf
 *   einer Video-Pipeline, ist die gfx-Ebene ohnehin darueber; liegt es in gfx, entscheidet die ZOrder (255).
 *   Gleicher Weg wie rvcdyn (Rueckfahrlinien), Stufe-1-Test: iv-Fenster z=255 sichtbar ueber der Kamera.
 *
 * Sichtbarkeit: nur wenn AA wirklich auf dem Display liegt. Quelle /ramdisk/sdmods/aa_vis aus dem
 * AndroidAuto-Blob ab RC48-AA6S (Hook am OEM-Handler FUN_00112e18): "vis=0|1\nz=<zorder>\nt_ms=<ms>\n".
 * Die Datei wird per O_TRUNC + ein write() geschrieben: ein Lesevorgang ohne t_ms-Zeile ist ein halber
 * Stand und wird verworfen (alter Zustand bleibt). Ohne Datei (aelteres RC) bleibt das Fenster aus,
 * ausser im GEM-Test (/ramdisk/aakompakt/force, Inhalt "<sekunden> [cal]").
 *
 * Werte: /ramdisk/sdmods/aaapp/values.txt (HMI-Komponente aaapp, jede Sekunde, Schluessel v.<name>,
 * "--" = kein Wert), Rueckfall /ramdisk/sdmods/aa_car (temp_c10, range_km, rpm).
 *
 * Bildschirmfoto (GEM): /ramdisk/aakompakt/capture -> screen_read_display in eine BMP-Datei im Logordner.
 * Zweck: Lage der Kachel genau ausmessen und klaeren, ob das AA-Bild in der komponierten Ebene liegt
 * (dann ist spaeter eine automatische Kachelerkennung moeglich).
 *
 * Aufruf: aakompakt <karte>/mods/config/aakompakt.cfg [logdatei]
 * Bau:    ntoarmv7-gcc -marm -O2 -o aakompakt aakompakt.c   (Host-Test: cc -DHOST_TEST ... -> BMP)
 * libscreen per dlopen (kein Link gegen proprietaere Bibliotheken). Property-Nummern wie rvcdyn
 * (QNX 6.5 SP1 screen.h, durch die OEM-Aufrufe in AndroidAuto bestaetigt).
 */
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>
#ifndef HOST_TEST
#include <dlfcn.h>
#endif
#include "font.h"

/* screen.h (QNX 6.5 SP1) */
#define SP_BUFFER_SIZE 5
#define SP_FORMAT 14
#define SP_PIPELINE 17
#define SP_ID_STRING 20
#define SP_POINTER 34
#define SP_POSITION 35
#define SP_RENDER_BUFFERS 37
#define SP_SIZE 40
#define SP_STRIDE 44
#define SP_TRANSPARENCY 46
#define SP_USAGE 48
#define SP_VISIBLE 51
#define SP_ZORDER 54
#define SP_SENSITIVITY 57
#define SP_DISPLAY_COUNT 59
#define SP_DISPLAYS 60
#define SP_ID 87
#define SF_RGBA8888 8
#define SU_READ 2
#define SU_WRITE 4
#define SU_NATIVE 8

#define MAXF 6

typedef struct { char key[16], label[32], unit[16]; } field_t;

typedef struct {
    int enable, gate;               /* gate: 0 aus, 1 aa_vis (Standard), 2 immer (nur Test) */
    int x, y, w, h, radius, pad, cols;
    unsigned bg, fg, fg2, accent;   /* 0xAARRGGBB */
    int zorder, pipeline, sens, transp;
    int poll_ms, mode;              /* mode 0 nativ (libscreen), 1 OEM-iv mit BMP (Rueckfall) */
    char win_name[64], values_file[128], car_file[128], vis_file[128], force_file[128], capture_file[128], title[48];
    char fields_raw[256];
    field_t f[MAXF];
    int nf;
} cfg_t;

static FILE *g_log;
static char g_logdir[160] = ".";
static volatile int g_quit;

static void lg(const char *fmt, ...)
{
    va_list ap;
    time_t t;
    struct tm tm;
    char ts[16];
    if (!g_log) return;
    t = time(NULL);
    localtime_r(&t, &tm);
    strftime(ts, sizeof ts, "%H:%M:%S", &tm);
    fprintf(g_log, "%s ", ts);
    va_start(ap, fmt);
    vfprintf(g_log, fmt, ap);
    va_end(ap);
    fputc('\n', g_log);
    fflush(g_log);
}

static void on_sig(int s) { (void)s; g_quit = 1; }

static long now_ms(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1000L + ts.tv_nsec / 1000000L;
}

/* ---------- Konfiguration ---------- */
static void parse_fields(cfg_t *c)
{
    char buf[256], *p, *save = NULL;
    c->nf = 0;
    snprintf(buf, sizeof buf, "%s", c->fields_raw);
    for (p = strtok_r(buf, ";", &save); p && c->nf < MAXF; p = strtok_r(NULL, ";", &save)) {
        field_t *f = &c->f[c->nf];
        char *a = strchr(p, '|'), *b;
        memset(f, 0, sizeof *f);
        while (*p == ' ') p++;
        if (!*p) continue;
        if (a) *a++ = 0;
        b = a ? strchr(a, '|') : NULL;
        if (b) *b++ = 0;
        snprintf(f->key, sizeof f->key, "%s", p);
        snprintf(f->label, sizeof f->label, "%s", a ? a : p);
        snprintf(f->unit, sizeof f->unit, "%s", b ? b : "");
        c->nf++;
    }
}

static void cfg_defaults(cfg_t *c)
{
    memset(c, 0, sizeof *c);
    c->enable = 0; c->gate = 1;
    /* Lage unten links (Schaetzung fuer 800x480 Coolwalk geteilt, mit GEM "Rahmen anzeigen" einstellen) */
    c->x = 88; c->y = 300; c->w = 340; c->h = 168; c->radius = 18; c->pad = 12; c->cols = 2;
    c->bg = 0xFF202124u; c->fg = 0xFFFFFFFFu; c->fg2 = 0xFFB4B8BEu; c->accent = 0xFF8AB4F8u;
    c->zorder = -1; c->pipeline = -1;
    strcpy(c->win_name, "DPY_PUBLIC_SPLASHSCREEN_TOPMOST"); c->sens = 2; c->transp = -1;
    c->poll_ms = 500; c->mode = 0;
    strcpy(c->values_file, "/ramdisk/sdmods/aaapp/values.txt");
    strcpy(c->car_file, "/ramdisk/sdmods/aa_car");
    strcpy(c->vis_file, "/ramdisk/sdmods/aa_vis");
    strcpy(c->force_file, "/ramdisk/aakompakt/force");
    strcpy(c->capture_file, "/ramdisk/aakompakt/capture");
    strcpy(c->fields_raw, "oil|Öl|°C;gbx|Getriebe|°C;volt|Batterie|V;out|Außen|°C");
}

static void cfg_load(cfg_t *c, const char *path)
{
    FILE *f = fopen(path, "r");
    char l[320];
    if (!f) { lg("cfg %s fehlt, Standardwerte", path); parse_fields(c); return; }
    while (fgets(l, sizeof l, f)) {
        char *e, *k = l, *v;
        while (*k == ' ' || *k == '\t') k++;
        if (*k == '#' || !(e = strchr(k, '='))) continue;
        *e = 0; v = e + 1;
        for (e = k + strlen(k); e > k && (e[-1] == ' ' || e[-1] == '\t'); ) *--e = 0;
        for (e = v + strlen(v); e > v && (e[-1] == '\n' || e[-1] == '\r' || e[-1] == ' '); ) *--e = 0;
#define I(n) else if (!strcmp(k, #n)) c->n = atoi(v)
#define X(n) else if (!strcmp(k, #n)) c->n = (unsigned)strtoul(v, NULL, 16)
#define S(n) else if (!strcmp(k, #n)) snprintf(c->n, sizeof c->n, "%s", v)
        if (0) ;
        I(enable); I(gate); I(x); I(y); I(w); I(h); I(radius); I(pad); I(cols);
        I(zorder); I(pipeline); I(sens); I(transp); I(poll_ms); I(mode);
        X(bg); X(fg); X(fg2); X(accent);
        S(win_name); S(values_file); S(car_file); S(vis_file); S(force_file); S(capture_file); S(title);
        else if (!strcmp(k, "fields")) snprintf(c->fields_raw, sizeof c->fields_raw, "%s", v);
#undef I
#undef X
#undef S
    }
    fclose(f);
    if (c->w < 60) c->w = 60;
    if (c->h < 40) c->h = 40;
    if (c->w > 800) c->w = 800;
    if (c->h > 480) c->h = 480;
    if (c->x < 0) c->x = 0;
    if (c->y < 0) c->y = 0;
    if (c->x + c->w > 800) c->x = 800 - c->w;
    if (c->y + c->h > 480) c->y = 480 - c->h;
    if (c->radius < 0) c->radius = 0;
    if (c->radius * 2 > c->h) c->radius = c->h / 2;
    if (c->pad < 0 || c->pad > 40) c->pad = 12;
    if (c->poll_ms < 100) c->poll_ms = 100;
    parse_fields(c);
    if (c->cols < 1) c->cols = 1;
    if (c->cols > c->nf && c->nf > 0) c->cols = c->nf;
}

/* ---------- Werte ---------- */
typedef struct { char v[MAXF][24]; } vals_t;

static int read_kv(const char *file, const char *key, char *out, int outsz)
{
    FILE *f = fopen(file, "r");
    char l[256];
    int kl = (int)strlen(key), found = 0;
    if (!f) return 0;
    while (fgets(l, sizeof l, f)) {
        if (!strncmp(l, key, kl) && l[kl] == '=') {
            char *v = l + kl + 1, *e = v + strlen(v);
            while (e > v && (e[-1] == '\n' || e[-1] == '\r' || e[-1] == ' ')) *--e = 0;
            snprintf(out, outsz, "%s", v);
            found = 1;
            break;
        }
    }
    fclose(f);
    return found;
}

static void read_values(const cfg_t *c, vals_t *vv)
{
    int i;
    for (i = 0; i < c->nf; i++) {
        char key[24], tmp[24];
        char *o = vv->v[i];
        snprintf(key, sizeof key, "v.%s", c->f[i].key);
        o[0] = 0;
        if (read_kv(c->values_file, key, o, sizeof vv->v[i]) && strcmp(o, "--") && o[0]) continue;
        o[0] = 0;
        /* Rueckfall aa_car (CarFeed): nur gueltige Werte stehen dort */
        if (!strcmp(c->f[i].key, "out") && read_kv(c->car_file, "temp_c10", tmp, sizeof tmp)) {
            int t = atoi(tmp);
            snprintf(o, sizeof vv->v[i], "%s%d", t < 0 && t > -10 ? "-" : "", t / 10);
        } else if (!strcmp(c->f[i].key, "range") && read_kv(c->car_file, "range_km", tmp, sizeof tmp)) {
            snprintf(o, sizeof vv->v[i], "%s", tmp);
        } else if (!strcmp(c->f[i].key, "rpm") && read_kv(c->car_file, "rpm", tmp, sizeof tmp)) {
            snprintf(o, sizeof vv->v[i], "%s", tmp);
        }
        if (!o[0]) strcpy(o, "--");
    }
}

/* aa_vis: 1/0 gueltig gelesen, -1 Datei fehlt, -2 halber Stand (verwerfen) */
static long g_vis_t = -1; /* t_ms des zuletzt gelesenen vollstaendigen Stands (jeder Schreibvorgang wird geloggt) */

static int read_vis(const cfg_t *c, int *z)
{
    FILE *f = fopen(c->vis_file, "r");
    char l[64];
    int vis = -2, have_t = 0;
    long t = -1;
    if (!f) return -1;
    while (fgets(l, sizeof l, f)) {
        if (!strncmp(l, "vis=", 4)) vis = atoi(l + 4) ? 1 : 0;
        else if (!strncmp(l, "z=", 2) && z) *z = atoi(l + 2);
        else if (!strncmp(l, "t_ms=", 5)) { have_t = 1; t = atol(l + 5); }
    }
    fclose(f);
    if (have_t && vis >= 0 && t != g_vis_t) {
        lg("aa_vis geschrieben: vis=%d z=%d t_ms=%ld", vis, z ? *z : -1, t);
        g_vis_t = t;
    }
    return have_t && vis >= 0 ? vis : -2;
}

/* force: "<sekunden> [cal]" -> sichtbar bis mtime+sekunden; cal = Rahmen und Koordinaten */
static int forced(const cfg_t *c, int *cal)
{
    struct stat st;
    FILE *f;
    int sec = 0;
    char w[16] = "";
    *cal = 0;
    if (stat(c->force_file, &st)) return 0;
    if ((f = fopen(c->force_file, "r"))) { if (fscanf(f, "%d %15s", &sec, w) < 1) sec = 0; fclose(f); }
    if (sec <= 0) sec = 60;
    *cal = !strcmp(w, "cal");
    return time(NULL) < st.st_mtime + sec;
}

/* ---------- Zeichnen (RGBA8888 im Speicher B,G,R,A, nicht vormultipliziert, wie rvcdyn) ---------- */
typedef struct { unsigned char *p; int stride, w, h; } canvas_t;

static void px_blend(canvas_t *cv, int x, int y, unsigned col, unsigned cov)
{
    unsigned char *q;
    unsigned a, ia, ca;
    if (x < 0 || y < 0 || x >= cv->w || y >= cv->h || !cov) return;
    q = cv->p + y * cv->stride + x * 4;
    ca = ((col >> 24) & 0xff) * cov / 255;
    if (q[3] == 0) { /* leerer Hintergrund: Farbe mit Deckung uebernehmen */
        q[0] = col & 0xff; q[1] = (col >> 8) & 0xff; q[2] = (col >> 16) & 0xff; q[3] = (unsigned char)ca;
        return;
    }
    a = ca; ia = 255 - a;
    q[0] = (unsigned char)(((col & 0xff) * a + q[0] * ia) / 255);
    q[1] = (unsigned char)((((col >> 8) & 0xff) * a + q[1] * ia) / 255);
    q[2] = (unsigned char)((((col >> 16) & 0xff) * a + q[2] * ia) / 255);
    if (ca > q[3]) q[3] = (unsigned char)ca;
}

/* abgerundetes Rechteck, Ecken kantengeglaettet (Deckung aus dem Abstand zum Eckkreis, 4x4 Abtastung) */
static void round_rect(canvas_t *cv, int x0, int y0, int w, int h, int r, unsigned col)
{
    int x, y;
    for (y = 0; y < h; y++) for (x = 0; x < w; x++) {
        int cx = -1, cy = -1;
        unsigned cov = 255;
        if (x < r && y < r) { cx = r; cy = r; }
        else if (x >= w - r && y < r) { cx = w - r; cy = r; }
        else if (x < r && y >= h - r) { cx = r; cy = h - r; }
        else if (x >= w - r && y >= h - r) { cx = w - r; cy = h - r; }
        if (cx >= 0) {
            int sx, sy, in = 0;
            for (sy = 0; sy < 4; sy++) for (sx = 0; sx < 4; sx++) {
                int dx2 = (x * 4 + sx) * 2 + 1 - cx * 8, dy2 = (y * 4 + sy) * 2 + 1 - cy * 8; /* in 1/8 px */
                if (dx2 * dx2 + dy2 * dy2 <= r * 8 * r * 8) in++;
            }
            cov = in * 255 / 16;
        }
        if (cov) {
            unsigned char *q = cv->p + (y0 + y) * cv->stride + (x0 + x) * 4;
            if (x0 + x < 0 || y0 + y < 0 || x0 + x >= cv->w || y0 + y >= cv->h) continue;
            q[0] = col & 0xff; q[1] = (col >> 8) & 0xff; q[2] = (col >> 16) & 0xff;
            q[3] = (unsigned char)(((col >> 24) & 0xff) * cov / 255);
        }
    }
}

static void frame(canvas_t *cv, int t, unsigned col)
{
    int x, y;
    for (y = 0; y < cv->h; y++) for (x = 0; x < cv->w; x++)
        if (x < t || y < t || x >= cv->w - t || y >= cv->h - t) {
            unsigned char *q = cv->p + y * cv->stride + x * 4;
            q[0] = col & 0xff; q[1] = (col >> 8) & 0xff; q[2] = (col >> 16) & 0xff; q[3] = 255;
        }
}

/* UTF-8 -> Codepunkt, Zeiger weiter */
static unsigned utf8(const char **s)
{
    const unsigned char *p = (const unsigned char *)*s;
    unsigned c = *p++;
    if (c >= 0xc0 && c < 0xe0 && (*p & 0xc0) == 0x80) c = ((c & 0x1f) << 6) | (*p++ & 0x3f);
    else if (c >= 0xe0 && c < 0xf0 && (p[0] & 0xc0) == 0x80 && (p[1] & 0xc0) == 0x80) {
        c = ((c & 0x0f) << 12) | ((p[0] & 0x3f) << 6) | (p[1] & 0x3f); p += 2;
    }
    *s = (const char *)p;
    return c;
}

static const glyph_t *glyph(const font_t *f, unsigned cp)
{
    int i;
    for (i = 0; i < f->n; i++) if (f->g[i].cp == cp) return &f->g[i];
    for (i = 0; i < f->n; i++) if (f->g[i].cp == '?') return &f->g[i];
    return NULL;
}

/* Schrift mit groesster Groesse <= px; Werte-Schrift ('b') ohne Kleinbuchstaben -> Zeichen fehlen -> 'r' */
static const font_t *font_pick(char style, int px)
{
    const font_t *best = NULL, *small = NULL;
    int i;
    for (i = 0; i < N_FONTS; i++) {
        const font_t *f = &g_fonts[i];
        if (f->style != style) continue;
        if (!small || f->size < small->size) small = f;
        if (f->size <= px && (!best || f->size > best->size)) best = f;
    }
    return best ? best : small;
}

static int font_has_all(const font_t *f, const char *s)
{
    while (*s) {
        unsigned cp = utf8(&s);
        int i, ok = 0;
        for (i = 0; i < f->n && !ok; i++) ok = f->g[i].cp == cp;
        if (!ok) return 0;
    }
    return 1;
}

static int text_w(const font_t *f, const char *s)
{
    int w = 0;
    while (*s) { const glyph_t *g = glyph(f, utf8(&s)); if (g) w += g->adv; }
    return w;
}

static void text(canvas_t *cv, const font_t *f, int x, int base, const char *s, unsigned col)
{
    while (*s) {
        const glyph_t *g = glyph(f, utf8(&s));
        int gx, gy;
        if (!g) continue;
        for (gy = 0; gy < g->h; gy++) for (gx = 0; gx < g->w; gx++)
            px_blend(cv, x + g->bx + gx, base + g->by + gy, col, g_bits[g->off + gy * g->w + gx]);
        x += g->adv;
    }
}

/* Groesste Werte-Schrift, bei der Wert + Einheit in die Breite passen */
static void fit_value(const char *val, const char *unit, int maxw, int maxpx, const font_t **fv, const font_t **fu)
{
    int px;
    for (px = maxpx; px >= 12; px -= 2) {
        const font_t *a = font_pick('b', px), *b;
        if (!font_has_all(a, val)) a = font_pick('r', px);
        b = font_pick('r', a->size * 50 / 100 < 12 ? 12 : a->size * 50 / 100);
        if (text_w(a, val) + (unit[0] ? 3 + text_w(b, unit) : 0) <= maxw || px <= 12) { *fv = a; *fu = b; return; }
    }
}

static void render(canvas_t *cv, const cfg_t *c, const vals_t *vv, int cal)
{
    int i, rows, top = 0;
    memset(cv->p, 0, (size_t)cv->stride * cv->h);
    round_rect(cv, 0, 0, cv->w, cv->h, c->radius, c->bg);
    if (c->title[0]) {
        const font_t *ft = font_pick('r', c->h / 9);
        text(cv, ft, c->pad + 4, c->pad + ft->asc, c->title, c->accent);
        top = ft->asc + ft->desc + c->pad / 2;
    }
    rows = c->nf ? (c->nf + c->cols - 1) / c->cols : 1;
    for (i = 0; i < c->nf; i++) {
        int col = i % c->cols, row = i / c->cols;
        int cw = (cv->w - 2 * c->pad) / c->cols, ch = (cv->h - 2 * c->pad - top) / rows;
        int cx = c->pad + col * cw + 4, cy = c->pad + top + row * ch;
        const font_t *fl = font_pick('r', ch * 26 / 100), *fv = NULL, *fu = NULL;
        int vbase, isna = !strcmp(vv->v[i], "--");
        fit_value(vv->v[i], isna ? "" : c->f[i].unit, cw - 8, (ch - fl->asc - fl->desc) * 92 / 100, &fv, &fu);
        text(cv, fl, cx, cy + fl->asc, c->f[i].label, c->fg2);
        vbase = cy + fl->asc + fl->desc + fv->asc * 86 / 100 + (ch - fl->asc - fl->desc - fv->asc) / 4;
        if (vbase > cy + ch - 2) vbase = cy + ch - 2;
        text(cv, fv, cx, vbase, vv->v[i], isna ? c->fg2 : c->fg);
        if (!isna && c->f[i].unit[0]) text(cv, fu, cx + text_w(fv, vv->v[i]) + 3, vbase, c->f[i].unit, c->fg2);
    }
    if (cal) {
        char s[48];
        const font_t *fs = font_pick('r', 16);
        frame(cv, 3, 0xFFFF3030u);
        snprintf(s, sizeof s, "x=%d y=%d w=%d h=%d", c->x, c->y, c->w, c->h);
        round_rect(cv, (cv->w - text_w(fs, s)) / 2 - 6, cv->h / 2 - fs->asc, text_w(fs, s) + 12, fs->asc + fs->desc + 8, 6, 0xFFFF3030u);
        text(cv, fs, (cv->w - text_w(fs, s)) / 2, cv->h / 2 + 4, s, 0xFFFFFFFFu);
    }
}

/* ---------- BMP (32 bit BGRA, von unten nach oben) ---------- */
static void le32(unsigned char *p, unsigned v) { p[0] = v; p[1] = v >> 8; p[2] = v >> 16; p[3] = v >> 24; }

static int write_bmp(const char *path, const unsigned char *pix, int stride, int w, int h)
{
    unsigned char hd[54];
    FILE *f = fopen(path, "wb");
    int y;
    if (!f) return -1;
    memset(hd, 0, sizeof hd);
    hd[0] = 'B'; hd[1] = 'M'; le32(hd + 2, 54 + w * h * 4); le32(hd + 10, 54);
    le32(hd + 14, 40); le32(hd + 18, w); le32(hd + 22, h); hd[26] = 1; hd[28] = 32; le32(hd + 34, w * h * 4);
    fwrite(hd, 1, 54, f);
    for (y = h - 1; y >= 0; y--) fwrite(pix + y * stride, 1, (size_t)w * 4, f);
    fclose(f);
    return 0;
}

#ifndef HOST_TEST
/* ---------- libscreen per dlopen ---------- */
typedef struct {
    void *lib;
    int (*create_context)(void **, int);
    int (*create_window)(void **, void *);
    int (*set_win_iv)(void *, int, const int *);
    int (*set_win_cv)(void *, int, int, const char *);
    int (*get_win_pv)(void *, int, void **);
    int (*create_buffers)(void *, int);
    int (*get_buf_pv)(void *, int, void **);
    int (*get_buf_iv)(void *, int, int *);
    int (*post)(void *, void *, int, const int *, int);
    int (*flush)(void *, int);
    int (*destroy_window)(void *);
    int (*destroy_context)(void *);
    /* nur fuer das Bildschirmfoto */
    int (*get_ctx_iv)(void *, int, int *);
    int (*get_ctx_pv)(void *, int, void **);
    int (*get_disp_iv)(void *, int, int *);
    int (*create_pixmap)(void **, void *);
    int (*set_pix_iv)(void *, int, const int *);
    int (*create_pixmap_buffer)(void *);
    int (*get_pix_pv)(void *, int, void **);
    int (*read_display)(void *, void *, int, const int *, int);
    int (*destroy_pixmap)(void *);
    void *ctx, *win, *buf[2];
    unsigned char *ptr[2];
    int stride[2];
} scr_t;

static int scr_load(scr_t *s)
{
    static const char *names[] = { "libscreen.so.1", "/extbin/apps/usr/lib/graphics/libscreen.so.1", NULL };
    int i;
    for (i = 0; names[i] && !s->lib; i++) s->lib = dlopen(names[i], RTLD_NOW);
    if (!s->lib) { lg("dlopen libscreen: %s", dlerror()); return -1; }
#define S(f, n) if (!(*(void **)&s->f = dlsym(s->lib, n))) { lg("dlsym %s fehlt", n); return -1; }
    S(create_context, "screen_create_context"); S(create_window, "screen_create_window");
    S(set_win_iv, "screen_set_window_property_iv"); S(set_win_cv, "screen_set_window_property_cv");
    S(get_win_pv, "screen_get_window_property_pv"); S(create_buffers, "screen_create_window_buffers");
    S(get_buf_pv, "screen_get_buffer_property_pv"); S(get_buf_iv, "screen_get_buffer_property_iv");
    S(post, "screen_post_window"); S(flush, "screen_flush_context");
    S(destroy_window, "screen_destroy_window"); S(destroy_context, "screen_destroy_context");
#undef S
    /* optional (Bildschirmfoto); alle in libscreen.so.1 von P0879D exportiert */
    *(void **)&s->get_ctx_iv = dlsym(s->lib, "screen_get_context_property_iv");
    *(void **)&s->get_ctx_pv = dlsym(s->lib, "screen_get_context_property_pv");
    *(void **)&s->get_disp_iv = dlsym(s->lib, "screen_get_display_property_iv");
    *(void **)&s->create_pixmap = dlsym(s->lib, "screen_create_pixmap");
    *(void **)&s->set_pix_iv = dlsym(s->lib, "screen_set_pixmap_property_iv");
    *(void **)&s->create_pixmap_buffer = dlsym(s->lib, "screen_create_pixmap_buffer");
    *(void **)&s->get_pix_pv = dlsym(s->lib, "screen_get_pixmap_property_pv");
    *(void **)&s->read_display = dlsym(s->lib, "screen_read_display");
    *(void **)&s->destroy_pixmap = dlsym(s->lib, "screen_destroy_pixmap");
    return 0;
}

static void scr_close_win(scr_t *s)
{
    if (s->win) s->destroy_window(s->win);
    s->win = NULL;
    if (s->ctx) s->flush(s->ctx, 0);
}

static int scr_open_win(scr_t *s, const cfg_t *c)
{
    int v, sz[2], i, rc;
    /* screen-cda ordnet Fenster ueber ID_STRING Ebenen zu. OEM iv setzt bei -z=255 "<wname>_TOPMOST"
     * (Standard DPY_PUBLIC_SPLASHSCREEN) und KEIN ZORDER; ein eigener Name ("aakompakt", "rvcdyn") landete
     * unsichtbar unter dem Bild (Befund rvcdyn, Testlog 03.12., ACP b2dyn7 97916d9). */
    const char *id = c->win_name;
    void *bufs[2] = { 0, 0 };
    if (!s->ctx && s->create_context(&s->ctx, 0)) { lg("screen_create_context errno %d", errno); s->ctx = NULL; return -1; }
    if (s->create_window(&s->win, s->ctx)) { lg("screen_create_window errno %d", errno); s->win = NULL; return -1; }
    s->set_win_cv(s->win, SP_ID_STRING, (int)strlen(id), id);
    v = SF_RGBA8888; s->set_win_iv(s->win, SP_FORMAT, &v);
    v = SU_WRITE | SU_NATIVE; s->set_win_iv(s->win, SP_USAGE, &v);
    if (c->pipeline >= 0) { v = c->pipeline; s->set_win_iv(s->win, SP_PIPELINE, &v); }
    if (c->transp >= 0) { v = c->transp; s->set_win_iv(s->win, SP_TRANSPARENCY, &v); }
    sz[0] = c->x; sz[1] = c->y; s->set_win_iv(s->win, SP_POSITION, sz);
    sz[0] = c->w; sz[1] = c->h; s->set_win_iv(s->win, SP_SIZE, sz);
    s->set_win_iv(s->win, SP_BUFFER_SIZE, sz);
    /* KEIN SCREEN_PROPERTY_VISIBLE: das darf nur der Window-Manager (HMI). sloginfo 03.12.: "win_perm: unauthorized
     * window request ... unauthorized set property pname 51/54". Sichtbarkeit = Fenster anlegen bzw. zerstoeren. */
    if (c->sens >= 0) { /* Beruehrungen an AA durchreichen (2 = SCREEN_SENSITIVITY_NEVER) */
        v = c->sens; rc = s->set_win_iv(s->win, SP_SENSITIVITY, &v);
        if (rc) lg("SENSITIVITY %d rc %d errno %d (Beruehrung wird ggf. vom Overlay geschluckt)", c->sens, rc, errno);
    }
    if (s->create_buffers(s->win, 2)) { lg("screen_create_window_buffers errno %d", errno); scr_close_win(s); return -1; }
    if (c->zorder >= 0 && c->zorder < 256) { v = c->zorder; s->set_win_iv(s->win, SP_ZORDER, &v); }
    if (s->get_win_pv(s->win, SP_RENDER_BUFFERS, bufs)) { lg("RENDER_BUFFERS errno %d", errno); scr_close_win(s); return -1; }
    for (i = 0; i < 2; i++) {
        s->buf[i] = bufs[i];
        if (!bufs[i] || s->get_buf_pv(bufs[i], SP_POINTER, (void **)&s->ptr[i]) || s->get_buf_iv(bufs[i], SP_STRIDE, &s->stride[i])) {
            lg("Puffer %d: POINTER/STRIDE fehlt", i); scr_close_win(s); return -1;
        }
        memset(s->ptr[i], 0, (size_t)s->stride[i] * c->h);
    }
    lg("Fenster %s %dx%d+%d+%d, stride %d, zorder %d, pipeline %d, sens %d", c->win_name, c->w, c->h, c->x, c->y, s->stride[0], c->zorder, c->pipeline, c->sens);
    return 0;
}

/* Bildschirmfoto: komponierte Anzeige lesen. flags 0 = normaler Kontext, sonst eigener Kontext mit diesen
 * Flags (8 = SCREEN_DISPLAY_MANAGER_CONTEXT). Nie WINDOW_MANAGER (1): den belegt die HMI (sloginfo "flags 0x9"). */
static int capture(scr_t *s, const cfg_t *c, int flags, int n)
{
    void *ctx = s->ctx, *disp = NULL, **dl = NULL, *pm = NULL, *pbuf[1] = { 0 };
    unsigned char *ptr = NULL;
    int cnt = 0, i, sz[2] = { 800, 480 }, v, stride = 0, rc = -1, nz = 0, x, y;
    char path[200];
    if (!s->get_ctx_iv || !s->get_ctx_pv || !s->read_display || !s->create_pixmap || !s->create_pixmap_buffer || !s->get_pix_pv) {
        lg("capture: Funktionen fehlen in libscreen"); return -1;
    }
    if (flags && s->create_context(&ctx, flags)) { lg("capture: Kontext flags %d errno %d", flags, errno); return -1; }
    if (s->get_ctx_iv(ctx, SP_DISPLAY_COUNT, &cnt) || cnt <= 0 || cnt > 8) { lg("capture: DISPLAY_COUNT %d errno %d", cnt, errno); goto out; }
    dl = calloc(cnt, sizeof *dl);
    if (!dl || s->get_ctx_pv(ctx, SP_DISPLAYS, dl)) { lg("capture: DISPLAYS errno %d", errno); goto out; }
    for (i = 0; i < cnt; i++) {
        int id = -1, ds[2] = { 0, 0 };
        if (s->get_disp_iv) { s->get_disp_iv(dl[i], SP_ID, &id); s->get_disp_iv(dl[i], SP_SIZE, ds); }
        lg("capture: Anzeige %d id %d %dx%d", i, id, ds[0], ds[1]);
        if (!disp || (ds[0] == 800 && ds[1] == 480)) { disp = dl[i]; if (ds[0] > 0) { sz[0] = ds[0]; sz[1] = ds[1]; } }
    }
    if (s->create_pixmap(&pm, ctx)) { lg("capture: create_pixmap errno %d", errno); pm = NULL; goto out; }
    v = SF_RGBA8888; s->set_pix_iv(pm, SP_FORMAT, &v);
    v = SU_READ | SU_WRITE | SU_NATIVE; s->set_pix_iv(pm, SP_USAGE, &v);
    s->set_pix_iv(pm, SP_BUFFER_SIZE, sz);
    if (s->create_pixmap_buffer(pm)) { lg("capture: create_pixmap_buffer errno %d", errno); goto out; }
    if (s->get_pix_pv(pm, SP_RENDER_BUFFERS, pbuf) || !pbuf[0] || s->get_buf_pv(pbuf[0], SP_POINTER, (void **)&ptr) || s->get_buf_iv(pbuf[0], SP_STRIDE, &stride)) {
        lg("capture: Pixmap-Puffer errno %d", errno); goto out;
    }
    memset(ptr, 0, (size_t)stride * sz[1]);
    rc = s->read_display(disp, pbuf[0], 0, NULL, 0);
    if (rc) { lg("capture: screen_read_display rc %d errno %d (flags %d)", rc, errno, flags); goto out; }
    for (y = 0; y < sz[1]; y += 4) for (x = 0; x < sz[0]; x += 4) {
        unsigned char *q = ptr + y * stride + x * 4;
        if (q[0] | q[1] | q[2]) nz++;
    }
    snprintf(path, sizeof path, "%s/aakompakt-bild-%d.bmp", g_logdir, n);
    rc = write_bmp(path, ptr, stride, sz[0], sz[1]);
    lg("capture: %s %dx%d flags %d, nicht-schwarze Stichproben %d von %d%s", rc ? "SCHREIBFEHLER" : path, sz[0], sz[1], flags,
       nz, (sz[0] / 4) * (sz[1] / 4), nz < 50 ? " (fast schwarz: AA liegt vermutlich auf einer Video-Pipeline)" : "");
out:
    if (pm && s->destroy_pixmap) s->destroy_pixmap(pm);
    free(dl);
    if (flags && ctx) s->destroy_context(ctx);
    return rc;
}
#endif

/* ---------- Rueckfall mode=1: OEM-iv zeigt eine BMP (bewaehrt in rvcdyn Stufe 1) ---------- */
static pid_t g_iv;
static int g_ivn;

static void iv_kill(void)
{
    if (g_iv > 0) { kill(g_iv, SIGTERM); waitpid(g_iv, NULL, 0); }
    g_iv = 0;
}

static void iv_show(const cfg_t *c, canvas_t *cv)
{
    char f[64], a1[80], a2[32];
    pid_t old = g_iv, p;
    snprintf(f, sizeof f, "/ramdisk/aakompakt/card%d.bmp", g_ivn ^= 1);
    if (write_bmp(f, cv->p, cv->stride, cv->w, cv->h)) { lg("iv: BMP %s nicht schreibbar", f); return; }
    snprintf(a1, sizeof a1, "-f=%s", f);
    snprintf(a2, sizeof a2, "-pos=%d,%d", c->x, c->y);
    p = fork();
    if (p == 0) {
        execl("/ramdisk/aakompakt/aakview", "aakview", a1, a2, "-z=255", (char *)NULL);
        execl("/extbin/apps/bin/iv", "iv", a1, a2, "-z=255", (char *)NULL);
        _exit(127);
    }
    g_iv = p > 0 ? p : 0;
    if (old > 0) { usleep(250000); kill(old, SIGTERM); waitpid(old, NULL, 0); } /* neues Fenster zuerst, kein Flackern */
}

/* ---------- Hauptschleife ---------- */
int main(int argc, char **argv)
{
    cfg_t c;
    vals_t vv, last;
    const char *cfgpath = argc > 1 ? argv[1] : "aakompakt.cfg";
    struct stat st;
    time_t cfg_mtime = 0;
    long t_vals = 0, t_cfg = 0;
    int vis = 0, shown = -1, cal = 0, last_cal = -1, z = -1, last_aavis = -3, cur = 0, dirty = 1, frames = 0, ncap = 0;
#ifndef HOST_TEST
    scr_t scr;
    memset(&scr, 0, sizeof scr);
#endif
    if (argc > 2) {
        char *e;
        g_log = fopen(argv[2], "a");
        snprintf(g_logdir, sizeof g_logdir, "%s", argv[2]);
        if ((e = strrchr(g_logdir, '/'))) *e = 0; else strcpy(g_logdir, ".");
    }
    signal(SIGTERM, on_sig); signal(SIGINT, on_sig); signal(SIGHUP, on_sig);
    cfg_defaults(&c);
    cfg_load(&c, cfgpath);
    if (!stat(cfgpath, &st)) cfg_mtime = st.st_mtime;
    lg("aakompakt start, cfg %s, %d Felder, %dx%d+%d+%d, gate %d, mode %d", cfgpath, c.nf, c.w, c.h, c.x, c.y, c.gate, c.mode);
#ifdef HOST_TEST
    {   /* Host: Kachel in BMP rendern; argv[3] = Ausgabe, argv[4] = "cal" fuer Rahmen */
        static unsigned char img[480 * 800 * 4];
        canvas_t cv = { img, c.w * 4, c.w, c.h };
        read_values(&c, &vv);
        render(&cv, &c, &vv, argc > 4 && !strcmp(argv[4], "cal"));
        if (argc > 3) write_bmp(argv[3], img, cv.stride, cv.w, cv.h);
        printf("felder=%d", c.nf);
        { int i; for (i = 0; i < c.nf; i++) printf(" %s=%s", c.f[i].key, vv.v[i]); }
        printf(" vis=%d\n", read_vis(&c, &z));
        (void)vis; (void)shown; (void)cal; (void)last_cal; (void)last_aavis; (void)cur; (void)dirty; (void)frames;
        (void)ncap; (void)t_vals; (void)t_cfg; (void)last; (void)iv_show; (void)iv_kill;
        return c.nf > 0 ? 0 : 1;
    }
#else
    if (!c.enable) { lg("enable=0, Ende"); return 0; }
    mkdir("/ramdisk/aakompakt", 0777);
    if (c.mode == 0 && (scr_load(&scr) || scr_open_win(&scr, &c))) {
        lg("libscreen-Fenster nicht moeglich -> Rueckfall mode=1 (OEM-iv)");
        c.mode = 1;
    }
    if (scr.win) scr_close_win(&scr);   /* Probe ok; das Fenster existiert nur, solange es sichtbar sein soll */
    memset(&last, 0, sizeof last);
    while (!g_quit) {
        long now = now_ms();
        int aavis, f, want;
        static unsigned char ivbuf[480 * 800 * 4];
        /* Konfiguration live nachladen (GEM aendert Lage/Felder): Fenster neu anlegen */
        if (now - t_cfg >= 500) {
            t_cfg = now;
            /* FAT-mtime hat 2 s Raster: das Skript legt nach jedem "set" zusaetzlich die reload-Datei an */
            int rl = !access("/ramdisk/aakompakt/reload", F_OK);
            if (rl) unlink("/ramdisk/aakompakt/reload");
            if (!stat(cfgpath, &st) && (st.st_mtime != cfg_mtime || rl)) {
                int oldmode = c.mode;
                cfg_mtime = st.st_mtime;
                cfg_defaults(&c);
                cfg_load(&c, cfgpath);
                lg("cfg neu: %d Felder, %dx%d+%d+%d, gate %d", c.nf, c.w, c.h, c.x, c.y, c.gate);
                if (!c.enable) { lg("enable=0, Ende"); break; }
                if (oldmode == 1 && c.mode == 0) c.mode = 1; /* einmal gescheitert: bleibt beim Rueckfall */
                if (c.mode == 0) scr_close_win(&scr);   /* wird beim naechsten Zeichnen mit neuer Lage angelegt */
                else iv_kill();
                shown = -1; dirty = 1; memset(&last, 0, sizeof last);
            }
        }
        /* Sichtbarkeit */
        aavis = read_vis(&c, &z);
        if (aavis == -2) aavis = last_aavis < 0 ? -1 : last_aavis; /* halber Schreibstand: alten Zustand behalten */
        if (aavis != last_aavis) { lg("aa_vis=%d z=%d", aavis, z); last_aavis = aavis; }
        f = forced(&c, &cal);
        want = f || (c.gate == 1 && aavis == 1) || c.gate == 2;
        vis = want;
        /* Werte */
        if (vis && (now - t_vals >= c.poll_ms || dirty || cal != last_cal)) {
            t_vals = now;
            read_values(&c, &vv);
            if (memcmp(&vv, &last, sizeof vv) || cal != last_cal) dirty = 1;
        }
        if (c.mode == 0 && vis && !scr.win) {
            if (scr_open_win(&scr, &c)) { lg("Fenster anlegen fehlgeschlagen -> mode=1"); c.mode = 1; }
            cur = 0; dirty = 1;
        }
        if (c.mode == 0 && !vis && scr.win) scr_close_win(&scr);
        if (vis && dirty) {
            canvas_t cv;
            if (c.mode == 0) {
                int nb = cur ^ 1, r[4] = { 0, 0, c.w, c.h };
                cv.p = scr.ptr[nb]; cv.stride = scr.stride[nb]; cv.w = c.w; cv.h = c.h;
                render(&cv, &c, &vv, cal);
                scr.post(scr.win, scr.buf[nb], 1, r, 0);
                cur = nb;
            } else {
                cv.p = ivbuf; cv.stride = c.w * 4; cv.w = c.w; cv.h = c.h;
                render(&cv, &c, &vv, cal);
                iv_show(&c, &cv);
            }
            last = vv; last_cal = cal; dirty = 0; frames++;
        }
        if (vis != shown) {
            if (c.mode == 1 && !vis) iv_kill();
            lg("sichtbar=%d (aa_vis=%d z=%d force=%d cal=%d gate=%d) frames=%d", vis, aavis, z, f, cal, c.gate, frames);
            if (!vis) dirty = 1; /* beim naechsten Einblenden frisch zeichnen */
            shown = vis;
        }
        /* Bildschirmfoto auf Anforderung (GEM) */
        if (!access(c.capture_file, F_OK)) {
            unlink(c.capture_file);
            if (c.mode == 0 && scr.lib) {
                if (scr.win) { scr_close_win(&scr); usleep(150000); dirty = 1; }   /* eigene Kachel nicht mitfotografieren */
                ncap++;
                if (capture(&scr, &c, 0, ncap) && capture(&scr, &c, 8, ncap)) lg("capture: kein Bildschirmfoto moeglich");
            } else lg("capture: nur im nativen Modus");
        }
        usleep(100000);
    }
    lg("Ende, frames=%d", frames);
    iv_kill();
    if (scr.win) scr.destroy_window(scr.win);
    if (scr.ctx) scr.destroy_context(scr.ctx);
    return 0;
#endif
}

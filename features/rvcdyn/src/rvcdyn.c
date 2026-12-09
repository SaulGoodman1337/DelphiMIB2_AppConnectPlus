/*
 * rvcdyn Stufe 2: dynamische Rueckfahrlinien als natives Overlay (QNX 6.5, Delphi MIB2 STD2, P0879D).
 *
 * Die Low-Kamera brennt ihre statischen Linien ins FBAS-Video ein; das Radio zeichnet keine Linien
 * (Befund: privat docs/analysis/rueckfahrkamera-dynamische-linien.md). Dieser Dienst legt ein eigenes,
 * transparentes screen-Fenster ueber das Display und zeichnet gelbe Fahrspurlinien nach Lenkwinkel.
 * Test Stufe 1 (03.12.2026): ein normales Fenster liegt sichtbar ueber DPY_REAR_VIEW_CAM.
 *
 * Eingaben (Textdateien in /ramdisk, Zeilen "name=wert"):
 *   steer   (Standard /ramdisk/sdmods/rvc, sonst /ramdisk/sdmods/aa_car): steer_deg10 = Lenkradwinkel*10
 *   sichtbar: vis=1 in derselben Datei (HMI-Erweiterung meldet die Kameraansicht), oder Datei
 *            /ramdisk/rvcdyn/force (GEM-Test, enthaelt Sekunden bis zum Ende) -> Overlay an.
 * Ohne vis=1 und ohne force gibt es kein Fenster (VISIBLE/ZORDER darf nur der Fenstermanager setzen).
 *
 * Geometrie: Einspurmodell, Radwinkel = Lenkradwinkel / ratio (Test: Anschlag +-490 Grad, ~15:1),
 * Drehpunkt auf der Hinterachse; Projektion Boden -> Bild per Homographie aus 4 Kalibrierpunkten
 * (die eingebrannten gruenen Linien: Fahrzeugbreite, y_near/y_far hinter dem Stossfaenger).
 *
 * libscreen wird per dlopen geladen (kein Link gegen proprietaere Bibliotheken). Property-Nummern aus der
 * Firmware belegt: OEM AndroidAuto (Ghidra) setzt 0x14 ID_STRING, 0x33 VISIBLE, 0x36 ZORDER (0..255),
 * 0x30 USAGE (0x40c), 0x0e FORMAT, 0x11 PIPELINE, 0x05 BUFFER_SIZE, liest 0x25 RENDER_BUFFERS,
 * 0x22 POINTER, 0x2c STRIDE; OEM iv setzt FORMAT=8 (RGBA8888 mit Alpha, so in Stufe 1 sichtbar).
 *
 * Aufruf: rvcdyn <karte>/mods/config/rvcdyn.cfg [logdatei]
 * Bau:    ntoarmv7-gcc -marm -O2 -o rvcdyn rvcdyn.c -lm   (Host-Test: cc -DHOST_TEST ...)
 */
#include <errno.h>
#include <math.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>
#ifndef HOST_TEST
#include <dlfcn.h>
#endif

#define W_DEF 800
#define H_DEF 480

/* screen.h (QNX 6.5 SP1 Nummerierung, siehe Kopfkommentar) */
#define SP_BUFFER_SIZE 5
#define SP_FORMAT 14
#define SP_PIPELINE 17
#define SP_POSITION 35
#define SP_SIZE 40
#define SP_ID_STRING 20
#define SP_POINTER 34
#define SP_RENDER_BUFFERS 37
#define SP_STRIDE 44
#define SP_SWAP_INTERVAL 45
#define SP_USAGE 48
#define SP_VISIBLE 51
#define SP_ZORDER 54
#define SF_RGBA8888 8
#define SU_WRITE 4
#define SU_NATIVE 8

typedef struct {
    char steer_file[128], force_file[128], win_name[64];
    double ratio, sign, wheelbase, overhang, half_w, y_near, y_far, path_len, max_road_deg;
    double cal[8];          /* Bildpunkte: l_near x,y  l_far x,y  r_near x,y  r_far x,y */
    int win_x, win_y, win_w, win_h; /* Fensterausschnitt: X oben rechts und Symbol unten rechts frei lassen */
    int width, height, line_w, zorder, pipeline, poll_ms, ticks, log_ms, smooth_ms;
    unsigned color;         /* 0xAARRGGBB */
    int enable;
} cfg_t;

typedef struct { double h[9]; } hom_t;

static FILE *g_log;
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
static void cfg_defaults(cfg_t *c)
{
    static const double cal[8] = { 47, 403, 244, 235, 719, 366, 515, 227 }; /* aus Foto 03.12. geschaetzt */
    memset(c, 0, sizeof *c);
    strcpy(c->steer_file, "/ramdisk/sdmods/rvc");
    strcpy(c->force_file, "/ramdisk/rvcdyn/force");
    c->ratio = 15.0; c->sign = 1; c->wheelbase = 2.637; c->overhang = 0.77;
    c->half_w = 0.90; c->y_near = 0.30; c->y_far = 2.00; c->path_len = 2.5; c->max_road_deg = 40;
    memcpy(c->cal, cal, sizeof cal);
    c->width = W_DEF; c->height = H_DEF; c->win_x = 0; c->win_y = 170; c->win_w = 740; c->win_h = 262; c->line_w = 5; c->zorder = -1; c->pipeline = -1;
    snprintf(c->win_name, sizeof c->win_name, "%s", "DPY_PUBLIC_SPLASHSCREEN_TOPMOST");
    c->poll_ms = 33; c->smooth_ms = 150; c->ticks = 1; c->log_ms = 5000; c->color = 0xE6FFD200u; c->enable = 1;
}

static void cfg_load(cfg_t *c, const char *path)
{
    FILE *f = fopen(path, "r");
    char l[256];
    if (!f) { lg("cfg %s fehlt, Standardwerte", path); return; }
    while (fgets(l, sizeof l, f)) {
        char *e, *k = l, *v;
        while (*k == ' ' || *k == '\t') k++;
        if (*k == '#' || !(e = strchr(k, '='))) continue;
        *e = 0; v = e + 1;
        for (e = v + strlen(v); e > v && (e[-1] == '\n' || e[-1] == '\r' || e[-1] == ' '); ) *--e = 0;
#define D(n) else if (!strcmp(k, #n)) c->n = atof(v)
#define I(n) else if (!strcmp(k, #n)) c->n = atoi(v)
        if (!strcmp(k, "steer_file")) snprintf(c->steer_file, sizeof c->steer_file, "%s", v);
        else if (!strcmp(k, "win_name")) snprintf(c->win_name, sizeof c->win_name, "%s", v);
        else if (!strcmp(k, "force_file")) snprintf(c->force_file, sizeof c->force_file, "%s", v);
        else if (!strcmp(k, "color")) c->color = (unsigned)strtoul(v, NULL, 16);
        else if (!strcmp(k, "cal")) {
            double t[8];
            if (sscanf(v, "%lf,%lf,%lf,%lf,%lf,%lf,%lf,%lf", &t[0], &t[1], &t[2], &t[3], &t[4], &t[5], &t[6], &t[7]) == 8)
                memcpy(c->cal, t, sizeof t);
        }
        D(ratio); D(sign); D(wheelbase); D(overhang); D(half_w); D(y_near); D(y_far); D(path_len); D(max_road_deg);
        I(win_x); I(win_y); I(win_w); I(win_h); I(line_w); I(zorder); I(pipeline); I(poll_ms); I(smooth_ms); I(ticks); I(log_ms); I(enable);
#undef D
#undef I
    }
    fclose(f);
    if (c->ratio < 5) c->ratio = 5;
    if (c->poll_ms < 10) c->poll_ms = 10;
    if (c->line_w < 1 || c->line_w > 20) c->line_w = 5;
    if (c->win_x < 0 || c->win_x >= c->width) c->win_x = 0;
    if (c->win_y < 0 || c->win_y >= c->height) c->win_y = 0;
    if (c->win_w <= 0 || c->win_x + c->win_w > c->width) c->win_w = c->width - c->win_x;
    if (c->win_h <= 0 || c->win_y + c->win_h > c->height) c->win_h = c->height - c->win_y;
}

/* ---------- Geometrie ---------- */
static int solve8(double a[8][9])
{
    int c, r, k, p;
    for (c = 0; c < 8; c++) {
        p = c;
        for (r = c + 1; r < 8; r++) if (fabs(a[r][c]) > fabs(a[p][c])) p = r;
        if (fabs(a[p][c]) < 1e-12) return -1;
        if (p != c) for (k = 0; k < 9; k++) { double t = a[c][k]; a[c][k] = a[p][k]; a[p][k] = t; }
        for (r = 0; r < 8; r++) if (r != c) {
            double f = a[r][c] / a[c][c];
            for (k = c; k < 9; k++) a[r][k] -= f * a[c][k];
        }
    }
    return 0;
}

static int hom_make(hom_t *h, const double src[8], const double dst[8])
{
    double a[8][9];
    int i;
    for (i = 0; i < 4; i++) {
        double x = src[2 * i], y = src[2 * i + 1], u = dst[2 * i], v = dst[2 * i + 1];
        double r0[9] = { x, y, 1, 0, 0, 0, -u * x, -u * y, u };
        double r1[9] = { 0, 0, 0, x, y, 1, -v * x, -v * y, v };
        memcpy(a[2 * i], r0, sizeof r0);
        memcpy(a[2 * i + 1], r1, sizeof r1);
    }
    if (solve8(a)) return -1;
    for (i = 0; i < 8; i++) h->h[i] = a[i][8] / a[i][i];
    h->h[8] = 1;
    return 0;
}

static int hom_apply(const hom_t *h, double x, double y, double *u, double *v)
{
    double w = h->h[6] * x + h->h[7] * y + h->h[8];
    if (w <= 1e-6) return -1;
    *u = (h->h[0] * x + h->h[1] * y + h->h[2]) / w;
    *v = (h->h[3] * x + h->h[4] * y + h->h[5]) / w;
    return 0;
}

#define NPTS 48
/* Bodenpunkte der Spur der Fahrzeugkante x0 beim Rueckwaertsfahren; Rueckgabe Anzahl */
static int side_path(const cfg_t *c, double sw_deg, double x0, double *px, double *py)
{
    double d = sw_deg * c->sign / c->ratio, r, cx, cy, rad, a0, sg;
    int i, n = 0;
    if (d > c->max_road_deg) d = c->max_road_deg;
    if (d < -c->max_road_deg) d = -c->max_road_deg;
    d = d * M_PI / 180.0;
    if (fabs(d) < 1e-3) {
        for (i = 0; i < NPTS; i++) { px[n] = x0; py[n] = c->y_near + c->path_len * i / (NPTS - 1); n++; }
        return n;
    }
    r = c->wheelbase / tan(d);
    cx = r; cy = -c->overhang;
    rad = hypot(x0 - cx, c->y_near - cy);
    a0 = atan2(c->y_near - cy, x0 - cx);
    sg = r > 0 ? -1.0 : 1.0;
    for (i = 0; i < NPTS; i++) {
        double a = a0 + sg * (c->path_len / rad) * i / (NPTS - 1);
        double x = cx + rad * cos(a), y = cy + rad * sin(a);
        if (y < 0) break;
        px[n] = x; py[n] = y; n++;
    }
    return n;
}

/* ---------- Zeichnen (RGBA8888, Bytefolge im Speicher B,G,R,A wie bei QNX RGBA8888 little endian) ---------- */
typedef struct { unsigned char *p; int stride, w, h; int x0, y0, x1, y1; int ox, oy; } canvas_t; /* x0..: Schmutzrechteck; ox/oy: Fensterursprung */

static void dirty(canvas_t *cv, int x, int y)
{
    if (x < cv->x0) cv->x0 = x; if (y < cv->y0) cv->y0 = y;
    if (x > cv->x1) cv->x1 = x; if (y > cv->y1) cv->y1 = y;
}

static void plot(canvas_t *cv, int x, int y, unsigned col, double cov)
{
    unsigned a;
    unsigned char *q;
    x -= cv->ox; y -= cv->oy;
    if (x < 0 || y < 0 || x >= cv->w || y >= cv->h || cov <= 0) return;
    if (cov > 1) cov = 1;
    a = (unsigned)(((col >> 24) & 0xff) * cov + 0.5);
    q = cv->p + y * cv->stride + x * 4;
    if (a <= q[3]) return;          /* Linien ueberdecken sich: staerkere Deckung behalten */
    q[0] = col & 0xff; q[1] = (col >> 8) & 0xff; q[2] = (col >> 16) & 0xff; q[3] = (unsigned char)a;
    dirty(cv, x, y);
}

/* dicke, kantengeglaettete Strecke ueber Abstandsfeld */
static void seg(canvas_t *cv, double ax, double ay, double bx, double by, double wdt, unsigned col)
{
    double hw = wdt / 2.0, dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
    int x, y, xa = (int)floor((ax < bx ? ax : bx) - hw - 1), xb = (int)ceil((ax > bx ? ax : bx) + hw + 1);
    int ya = (int)floor((ay < by ? ay : by) - hw - 1), yb = (int)ceil((ay > by ? ay : by) + hw + 1);
    if (xa < cv->ox) xa = cv->ox; if (ya < cv->oy) ya = cv->oy;
    if (xb >= cv->ox + cv->w) xb = cv->ox + cv->w - 1; if (yb >= cv->oy + cv->h) yb = cv->oy + cv->h - 1;
    for (y = ya; y <= yb; y++) for (x = xa; x <= xb; x++) {
        double t = l2 > 0 ? ((x + .5 - ax) * dx + (y + .5 - ay) * dy) / l2 : 0, qx, qy, dd;
        if (t < 0) t = 0; if (t > 1) t = 1;
        qx = ax + t * dx - (x + .5); qy = ay + t * dy - (y + .5);
        dd = sqrt(qx * qx + qy * qy);
        plot(cv, x, y, col, hw + 0.5 - dd);
    }
}

static void clear_rect(canvas_t *cv, int x0, int y0, int x1, int y1)
{
    int y;
    if (x0 < 0) x0 = 0; if (y0 < 0) y0 = 0; if (x1 >= cv->w) x1 = cv->w - 1; if (y1 >= cv->h) y1 = cv->h - 1;
    if (x1 < x0 || y1 < y0) return;
    for (y = y0; y <= y1; y++) memset(cv->p + y * cv->stride + x0 * 4, 0, (size_t)(x1 - x0 + 1) * 4);
}

/* zeichnet beide Spuren; Rueckgabe Anzahl gezeichneter Segmente */
static int draw_paths(canvas_t *cv, const cfg_t *c, const hom_t *h, double sw)
{
    double gx[2][NPTS], gy[2][NPTS], sx[2][NPTS], sy[2][NPTS];
    int s, i, n[2], m[2], segs = 0;
    for (s = 0; s < 2; s++) {
        n[s] = side_path(c, sw, s ? c->half_w : -c->half_w, gx[s], gy[s]);
        m[s] = 0;
        for (i = 0; i < n[s]; i++) {
            double u, v;
            /* nur Bodennaehe: abbrechen, wenn die Spur im Bild wieder nach unten laeuft oder es verlaesst */
            if (hom_apply(h, gx[s][i], gy[s][i], &u, &v) || u < -50 || u > c->width + 50 || v < 0 || v > c->height
                || (m[s] && v > sy[s][m[s] - 1])) break;
            sx[s][m[s]] = u; sy[s][m[s]] = v; m[s]++;
        }
        for (i = 1; i < m[s]; i++, segs++) seg(cv, sx[s][i - 1], sy[s][i - 1], sx[s][i], sy[s][i], c->line_w, c->color);
    }
    if (c->ticks) { /* Querstriche nach 1 m und 2 m Spurlaenge */
        int k;
        for (k = 1; k <= 2; k++) {
            int idx = (int)((NPTS - 1) * k / c->path_len + 0.5);
            if (idx < m[0] && idx < m[1]) {
                double ax = sx[0][idx], ay = sy[0][idx], bx = sx[1][idx], by = sy[1][idx];
                seg(cv, ax, ay, ax + (bx - ax) * .15, ay + (by - ay) * .15, c->line_w - 1, c->color);
                seg(cv, bx, by, bx + (ax - bx) * .15, by + (ay - by) * .15, c->line_w - 1, c->color);
            }
        }
    }
    return segs;
}

/* ---------- Eingaben ---------- */
typedef struct { int have_steer, steer10, vis; } input_t;

static void read_input(const cfg_t *c, input_t *in)
{
    static const char *fallback = "/ramdisk/sdmods/aa_car";
    FILE *f = fopen(c->steer_file, "r");
    char l[128];
    in->have_steer = 0; in->vis = 0; in->steer10 = 0;
    if (!f) f = fopen(fallback, "r");
    if (!f) return;
    while (fgets(l, sizeof l, f)) {
        if (!strncmp(l, "steer_deg10=", 12)) { in->steer10 = atoi(l + 12); in->have_steer = 1; }
        else if (!strncmp(l, "vis=", 4)) in->vis = atoi(l + 4) == 1;
    }
    fclose(f);
}

/* force-Datei: "Sekunden" -> sichtbar bis mtime+Sekunden (GEM-Test ohne HMI-Signal) */
static int forced(const cfg_t *c)
{
    struct stat st;
    FILE *f;
    int sec = 0;
    if (stat(c->force_file, &st)) return 0;
    if ((f = fopen(c->force_file, "r"))) { if (fscanf(f, "%d", &sec) != 1) sec = 0; fclose(f); }
    if (sec <= 0) sec = 60;
    return time(NULL) < st.st_mtime + sec;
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
    return 0;
}

static int scr_open(scr_t *s, const cfg_t *c)
{
    int v, sz[2], i;
    /* screen-cda ordnet Fenster ueber den Namen (ID_STRING) Ebenen zu. OEM iv setzt bei -z=255
     * "<wname>_TOPMOST" (Default-wname DPY_PUBLIC_SPLASHSCREEN) und KEIN ZORDER. Ein unbekannter
     * Name ("rvcdyn", Karte ae25e525) landete unter dem Kamerabild: unsichtbar trotz VISIBLE=1. */
    const char *id = c->win_name;
    void *bufs[2] = { 0, 0 };
    /* VISIBLE (51) und ZORDER (54) darf nur der Fenstermanager setzen: slog 03.12. "screen: win_perm:
     * unauthorized set property ... pname 51/54". Daher kein VISIBLE: das Fenster existiert nur,
     * solange die Linien sichtbar sein sollen (anlegen beim Einblenden, zerstoeren beim Ausblenden). */
    if (!s->ctx && s->create_context(&s->ctx, 0)) { s->ctx = 0; lg("screen_create_context errno %d", errno); return -1; }
    if (s->create_window(&s->win, s->ctx)) { lg("screen_create_window errno %d", errno); return -1; }
    s->set_win_cv(s->win, SP_ID_STRING, (int)strlen(id), id);
    v = SF_RGBA8888; s->set_win_iv(s->win, SP_FORMAT, &v);
    v = SU_WRITE | SU_NATIVE; s->set_win_iv(s->win, SP_USAGE, &v);
    if (c->pipeline >= 0) { v = c->pipeline; s->set_win_iv(s->win, SP_PIPELINE, &v); }
    sz[0] = c->win_x; sz[1] = c->win_y; s->set_win_iv(s->win, SP_POSITION, sz);
    sz[0] = c->win_w; sz[1] = c->win_h; s->set_win_iv(s->win, SP_SIZE, sz);
    s->set_win_iv(s->win, SP_BUFFER_SIZE, sz);
    if (s->create_buffers(s->win, 2)) { lg("screen_create_window_buffers errno %d", errno); return -1; }
    if (c->zorder >= 0 && c->zorder < 256) { v = c->zorder; s->set_win_iv(s->win, SP_ZORDER, &v); }
    if (s->get_win_pv(s->win, SP_RENDER_BUFFERS, bufs)) { lg("RENDER_BUFFERS errno %d", errno); return -1; }
    for (i = 0; i < 2; i++) {
        s->buf[i] = bufs[i];
        if (!bufs[i] || s->get_buf_pv(bufs[i], SP_POINTER, (void **)&s->ptr[i]) || s->get_buf_iv(bufs[i], SP_STRIDE, &s->stride[i])) {
            lg("Puffer %d: POINTER/STRIDE fehlt", i); return -1;
        }
        memset(s->ptr[i], 0, (size_t)s->stride[i] * c->win_h);
    }
    lg("Fenster %s %dx%d+%d+%d, stride %d/%d, zorder %d, pipeline %d", c->win_name, c->win_w, c->win_h, c->win_x, c->win_y, s->stride[0], s->stride[1], c->zorder, c->pipeline);
    return 0;
}

static void scr_close(scr_t *s)
{
    if (s->win) { s->destroy_window(s->win); s->win = 0; }
    if (s->ctx) s->flush(s->ctx, 0);
}
#endif

/* ---------- Hauptschleife ---------- */
int rvcdyn_main(int argc, char **argv)
{
    cfg_t c;
    hom_t h;
    input_t in = {0, 0, 0};
    double ground[8];
    int smooth_steer10 = 0, last_steer = 99999, last_vis = -1, frames = 0, cur = 0, prev_box[2][4];
    long t_log = 0, t_sm = 0;
    double sm = 0;   /* geglaetteter Lenkwinkel in Grad */
    const char *cfgpath = argc > 1 ? argv[1] : "rvcdyn.cfg";
#ifndef HOST_TEST
    scr_t scr;
    memset(&scr, 0, sizeof scr);
#endif
    if (argc > 2) g_log = fopen(argv[2], "a");
    signal(SIGTERM, on_sig); signal(SIGINT, on_sig); signal(SIGHUP, on_sig);
    cfg_defaults(&c);
    cfg_load(&c, cfgpath);
    lg("rvcdyn start, cfg %s, ratio %.1f sign %.0f steer_file %s", cfgpath, c.ratio, c.sign, c.steer_file);
    if (!c.enable) { lg("enable=0, Ende"); return 0; }
    ground[0] = -c.half_w; ground[1] = c.y_near; ground[2] = -c.half_w; ground[3] = c.y_far;
    ground[4] = c.half_w; ground[5] = c.y_near; ground[6] = c.half_w; ground[7] = c.y_far;
    if (hom_make(&h, ground, c.cal)) { lg("Kalibrierung ungueltig (cal=)"); return 1; }
#ifdef HOST_TEST
    {   /* Host: in eine PPM-Datei rendern, Lenkwinkel aus argv[3] */
        static unsigned char img[H_DEF][W_DEF * 4];
        canvas_t cv = { &img[0][0], W_DEF * 4, W_DEF, H_DEF, W_DEF, H_DEF, -1, -1, 0, 0 };
        FILE *o;
        int x, y, sw = argc > 3 ? atoi(argv[3]) : 0;
        int segs = draw_paths(&cv, &c, &h, sw);
        printf("segs=%d box=%d,%d-%d,%d\n", segs, cv.x0, cv.y0, cv.x1, cv.y1);
        if (argc > 4 && (o = fopen(argv[4], "wb"))) {
            fprintf(o, "P6 %d %d 255\n", W_DEF, H_DEF);
            for (y = 0; y < H_DEF; y++) for (x = 0; x < W_DEF; x++) {
                unsigned char *q = &img[y][x * 4];
                fputc(q[2] * q[3] / 255, o); fputc(q[1] * q[3] / 255, o); fputc(q[0] * q[3] / 255, o);
            }
            fclose(o);
        }
        (void)in; (void)last_steer; (void)last_vis; (void)frames; (void)cur; (void)prev_box; (void)t_log;
        return segs > 0 ? 0 : 1;
    }
#else
    if (scr_load(&scr)) { lg("screen nicht verfuegbar, Ende"); return 1; }
    while (!g_quit) {
        int vis;
        read_input(&c, &in);
        vis = (in.vis || forced(&c)) ? 1 : 0;
        if (vis != last_vis) {
            if (vis) {
                if (scr_open(&scr, &c)) { scr_close(&scr); vis = 0; lg("Fenster anlegen fehlgeschlagen"); }
                memset(prev_box, 0, sizeof prev_box);
                prev_box[0][2] = prev_box[1][2] = -1;
                cur = 0;
            } else scr_close(&scr);
            lg("sichtbar=%d (vis=%d force=%d) steer_deg10=%d", vis, in.vis, vis && !in.vis, in.have_steer ? in.steer10 : -1);
            last_vis = vis;
            last_steer = 99999;   /* neues Fenster: sofort zeichnen */
        }
        if (vis && scr.win && in.have_steer) {
            /* Glaettung: Die Quelle liefert nur ca. 8-9 Werte/s. Der gezeichnete Winkel folgt dem Messwert
               exponentiell (Zeitkonstante smooth_ms, 0 = aus), damit die Linien weich laufen. */
            long tn = now_ms();
            double tgt = in.steer10 / 10.0;
            if (c.smooth_ms <= 0 || last_steer == 99999) sm = tgt;
            else {
                double dt = (double)(tn - t_sm);
                if (dt < 0) dt = 0;
                sm += (tgt - sm) * dt / (c.smooth_ms + dt);
                if ((sm - tgt) < 0.05 && (tgt - sm) < 0.05) sm = tgt;
            }
            t_sm = tn;
            smooth_steer10 = (int)(sm * 10 + (sm < 0 ? -0.5 : 0.5));
        }
        if (vis && scr.win && in.have_steer && smooth_steer10 != last_steer) {
            /* in den hinteren Puffer zeichnen: alte Linien dieses Puffers loeschen, neue zeichnen, posten */
            canvas_t cv;
            int dirtyr[4], nb = cur ^ 1;
            cv.p = scr.ptr[nb]; cv.stride = scr.stride[nb]; cv.w = c.win_w; cv.h = c.win_h; cv.ox = c.win_x; cv.oy = c.win_y;
            clear_rect(&cv, prev_box[nb][0], prev_box[nb][1], prev_box[nb][2], prev_box[nb][3]);
            cv.x0 = c.win_w; cv.y0 = c.win_h; cv.x1 = -1; cv.y1 = -1;
            draw_paths(&cv, &c, &h, smooth_steer10 / 10.0);
            prev_box[nb][0] = cv.x0; prev_box[nb][1] = cv.y0; prev_box[nb][2] = cv.x1; prev_box[nb][3] = cv.y1;
            /* ganzer Puffer als Schmutzbereich: der Compositor uebernimmt den Puffer komplett */
            dirtyr[0] = 0; dirtyr[1] = 0; dirtyr[2] = c.win_w; dirtyr[3] = c.win_h;
            scr.post(scr.win, scr.buf[nb], 1, dirtyr, 0);
            cur = nb;
            last_steer = smooth_steer10;
            frames++;
        }
        if (vis && now_ms() - t_log >= c.log_ms) {
            lg("steer_deg10=%d frames=%d", in.steer10, frames);
            t_log = now_ms();
        }
        usleep((useconds_t)(vis ? c.poll_ms : 200) * 1000);
    }
    lg("Ende (Signal), frames=%d", frames);
    scr_close(&scr);
    if (scr.ctx) scr.destroy_context(scr.ctx);
    return 0;
#endif
}

int main(int argc, char **argv) { return rvcdyn_main(argc, argv); }

/* Attrappe von libscreen.so.1 fuer den Host-Test von aakompakt (protokolliert Aufrufe nach stderr) */
#include <stdio.h>
#include <string.h>
static unsigned char pix[3][800 * 480 * 4];
static int bufs[3], disp = 7;
int screen_create_context(void **c, int f) { fprintf(stderr, "CTX %d\n", f); *c = (void *)1; return 0; }
int screen_create_window(void **w, void *c) { (void)c; *w = (void *)2; return 0; }
int screen_set_window_property_iv(void *w, int p, const int *v) { (void)w; fprintf(stderr, "SET %d %d\n", p, v[0]); return 0; }
int screen_set_window_property_cv(void *w, int p, int l, const char *v) { (void)w; fprintf(stderr, "SETCV %d %.*s\n", p, l, v); return 0; }
int screen_get_window_property_pv(void *w, int p, void **v) { (void)w; (void)p; v[0] = &bufs[0]; v[1] = &bufs[1]; return 0; }
int screen_create_window_buffers(void *w, int n) { (void)w; fprintf(stderr, "BUFFERS %d\n", n); return 0; }
int screen_get_buffer_property_pv(void *b, int p, void **v) { (void)p; *v = pix[(int *)b - bufs]; return 0; }
int screen_get_buffer_property_iv(void *b, int p, int *v) { (void)b; (void)p; *v = 800 * 4; return 0; }
int screen_post_window(void *w, void *b, int n, const int *r, int f) {
    int i, cnt = 0; unsigned char *q = pix[(int *)b - bufs]; (void)w; (void)n; (void)f;
    for (i = 0; i < r[2] * r[3]; i++) if (q[i * 4 + 3]) cnt++;
    fprintf(stderr, "POST buf=%d pixels=%d\n", (int)((int *)b - bufs), cnt); return 0; }
int screen_flush_context(void *c, int f) { (void)c; (void)f; return 0; }
int screen_destroy_window(void *w) { (void)w; fprintf(stderr, "DESTROYWIN\n"); return 0; }
int screen_destroy_context(void *c) { (void)c; return 0; }
int screen_get_context_property_iv(void *c, int p, int *v) { (void)c; fprintf(stderr, "CTXIV %d\n", p); *v = 1; return 0; }
int screen_get_context_property_pv(void *c, int p, void **v) { (void)c; fprintf(stderr, "CTXPV %d\n", p); v[0] = &disp; return 0; }
int screen_get_display_property_iv(void *d, int p, int *v) { (void)d; if (p == 40) { v[0] = 800; v[1] = 480; } else v[0] = 2; return 0; }
int screen_create_pixmap(void **pm, void *c) { (void)c; *pm = (void *)3; return 0; }
int screen_set_pixmap_property_iv(void *pm, int p, const int *v) { (void)pm; fprintf(stderr, "PIXSET %d %d\n", p, v[0]); return 0; }
int screen_create_pixmap_buffer(void *pm) { (void)pm; return 0; }
int screen_get_pixmap_property_pv(void *pm, int p, void **v) { (void)pm; (void)p; v[0] = &bufs[2]; return 0; }
int screen_read_display(void *d, void *b, int n, const int *r, int f) {
    (void)d; (void)n; (void)r; (void)f; memset(pix[2], 0x40, sizeof pix[2]); fprintf(stderr, "READDISPLAY\n"); return 0; }
int screen_destroy_pixmap(void *pm) { (void)pm; return 0; }

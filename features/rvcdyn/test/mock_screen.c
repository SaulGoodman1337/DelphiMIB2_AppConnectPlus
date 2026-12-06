/* Attrappe von libscreen.so.1 fuer den Host-Test von rvcdyn (zaehlt Aufrufe, schreibt sie nach stderr) */
#include <stdio.h>
#include <stdlib.h>
static unsigned char pix[2][800 * 480 * 4];
static int bufs[2];
int screen_create_context(void **c, int f) { (void)f; *c = (void *)1; return 0; }
int screen_create_window(void **w, void *c) { (void)c; *w = (void *)2; fprintf(stderr, "CREATEWIN\n"); return 0; }
int screen_set_window_property_iv(void *w, int p, const int *v) { (void)w; fprintf(stderr, "SET %d %d\n", p, v[0]); return 0; }
int screen_set_window_property_cv(void *w, int p, int l, const char *v) { (void)w; fprintf(stderr, "SETCV %d %.*s\n", p, l, v); return 0; }
int screen_get_window_property_pv(void *w, int p, void **v) { (void)w; (void)p; v[0] = &bufs[0]; v[1] = &bufs[1]; return 0; }
int screen_create_window_buffers(void *w, int n) { (void)w; fprintf(stderr, "BUFFERS %d\n", n); return 0; }
int screen_get_buffer_property_pv(void *b, int p, void **v) { (void)p; *v = pix[(int *)b - bufs]; return 0; }
int screen_get_buffer_property_iv(void *b, int p, int *v) { (void)b; (void)p; *v = 800 * 4; return 0; }
int screen_post_window(void *w, void *b, int n, const int *r, int f) {
    int i, cnt = 0; unsigned char *q = pix[(int *)b - bufs]; (void)w; (void)n; (void)r; (void)f;
    for (i = 0; i < 800 * 480; i++) if (q[i * 4 + 3]) cnt++;
    fprintf(stderr, "POST buf=%d pixels=%d\n", (int)((int *)b - bufs), cnt); return 0; }
int screen_flush_context(void *c, int f) { (void)c; (void)f; return 0; }
int screen_destroy_window(void *w) { (void)w; fprintf(stderr, "DESTROYWIN\n"); return 0; }
int screen_destroy_context(void *c) { (void)c; return 0; }

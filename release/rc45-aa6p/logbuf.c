/* RC45 logbuf=1: no card I/O in the protocol threads.
 *
 * Until RC44 every logger (trace, nav, gps, aa6, media, phone, radio, cmedia,
 * bt, link, carsens, profile) called write() on its file on the SD card from
 * the thread that produced the line: the library's receive/route thread (which
 * also carries the phone's audio to the sinks), the sensor thread, the decode
 * thread. The card is a FAT file system behind devb-sd ("blk noatime,
 * cache=512K", no commit option): an appending write updates FAT and directory
 * entry on the card before it returns. On a slow card each of these writes
 * blocks its thread, and a session start or a navigation start produces a
 * burst of lines (trace=1 writes every message of every channel). Symptom
 * 2026-12-02: sound stutters badly at AA start and at navigation start.
 *
 * Now oem_write() on a registered log fd (log_open registers) only copies the
 * line into a ring in RAM (128 KiB, many producers: space is reserved with a
 * compare-and-swap on head, the record header is stored last and marks it
 * ready). One writer thread takes the records in order, joins neighbours of
 * the same file up to 4 KiB and does the real write(). A full ring drops the
 * line and counts it; nothing ever blocks a producer. File descriptors that
 * are not log files (link.c file transfer, config files) are written directly
 * as before. lb_close() waits until the ring is empty before a log fd is
 * closed. The fault handler (crash.c) writes what is still in the ring before
 * its own report, so no line before a crash is lost.
 *
 * Measurement, <card>/mods/log/logio.log, one line per 10 s with activity:
 *   <s> W n=<writes> B=<bytes> sum_us=<time inside write()> max_us=<slowest
 *   write> hi=<ring high water, bytes> drop=<lines dropped, total>
 * max_us is what one protocol thread had to wait per line before RC45.
 * With logbuf=0 everything is written directly as in RC44 (no logio.log).
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define LB_SIZE 0x20000u
#define LB_MASK (LB_SIZE - 1)
#define LB_READY 0x80000000u
#define LB_JOIN 4096u
#define LB_MAXREC 8192u

typedef struct {
    volatile u32 head, tail;       /* byte counters, always multiples of 4 */
    volatile u32 fds[8];           /* registered log fds, bit per fd < 256 */
    volatile u32 drop;
    volatile int stop;             /* fault handler took over */
    u32 tid;
    int stat_fd;
    u32 sec0, last_sec;
    u32 n, bytes, sum_us, max_us, hi;
    char line[112];
    char join[LB_JOIN];
    unsigned char ring[LB_SIZE];
} lb_state;

_Static_assert(sizeof(lb_state) % 4 == 0, "word-wise clear");

static const char lb_default_log[] = "logio.log";
static const char lb_head[] =
    "# aa-logio v1 (RC45): s W n=writes B=bytes sum_us=time in write() max_us=slowest write hi=ring high water (B of 131072) drop=lines dropped | B start\n";
static const char f_lbw[] = "%u W n=%u B=%u sum_us=%u max_us=%u hi=%u drop=%u\n";
static const char f_lbb[] = "%u B ring=%u thread=%d\n";

static lb_state *lb_get(void) { return (lb_state *)cfg_state.logbuf; }

static int lb_is(lb_state *b, int fd)
{
    return fd >= 0 && fd < 256 && ((b->fds[fd >> 5] >> (fd & 31)) & 1);
}

/* one ready record at byte counter t: returns its total size, 0 = none/not ready */
static u32 lb_rec(lb_state *b, u32 t, int *fd, u32 *len)
{
    u32 h = __atomic_load_n((volatile u32 *)(b->ring + (t & LB_MASK)), __ATOMIC_ACQUIRE);
    if (!(h & LB_READY)) return 0;
    *fd = (int)((h >> 20) & 0xff);
    *len = h & 0xfffffu;
    return 4 + ((*len + 3) & ~3u);
}

static void lb_copy_out(lb_state *b, u32 t, char *d, u32 len)
{
    u32 i;
    for (i = 0; i < len; ++i) d[i] = (char)b->ring[(t + i) & LB_MASK];
}

static void lb_zero(lb_state *b, u32 t, u32 size)
{
    u32 i;
    for (i = 0; i < size; i += 4) *(volatile u32 *)(b->ring + ((t + i) & LB_MASK)) = 0;
}

/* Writer side: takes records from tail while ready, same fd joined up to
 * LB_JOIN bytes. Returns the number of bytes handed to wr (0 = nothing). */
__attribute__((used, noinline)) static u32 lb_drain_once(lb_state *b, int (*wr)(int, const void *, u32), int timed)
{
    u32 t = b->tail, size, len, used = 0, t0, dt;
    int fd, cur = -1;
    while (t != __atomic_load_n(&b->head, __ATOMIC_ACQUIRE)) {
        size = lb_rec(b, t, &fd, &len);
        if (!size) break;
        if (cur >= 0 && (fd != cur || used + len > LB_JOIN)) break;
        if (len > LB_JOIN) len = LB_JOIN;          /* cannot happen: producers write longer records directly */
        cur = fd;
        lb_copy_out(b, t + 4, b->join + used, len);
        used += len;
        lb_zero(b, t, size);
        t += size;
    }
    if (cur < 0) return 0;
    t0 = timed ? now_us() : 0;
    wr(cur, b->join, used);
    if (timed) {
        dt = now_us() - t0;
        ++b->n; b->bytes += used; b->sum_us += dt;
        if (dt > b->max_us) b->max_us = dt;
    }
    __atomic_store_n(&b->tail, t, __ATOMIC_RELEASE);   /* after the write: lb_close waits for this */
    return used;
}

static void lb_stats(lb_state *b)
{
    qnx_timespec ts;
    u32 sec;
    int n;
    if (b->stat_fd < 0 || oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) != 0) return;
    sec = ts.sec - b->sec0;
    if (sec - b->last_sec < 10 || !b->n) return;
    b->last_sec = sec;
    n = oem_snprintf(b->line, sizeof b->line, f_lbw, sec, b->n, b->bytes, b->sum_us, b->max_us, b->hi, b->drop);
    b->n = b->bytes = b->sum_us = b->max_us = b->hi = 0;
    if (n > 0 && n < (int)sizeof b->line) oem_write_raw(b->stat_fd, b->line, (u32)n);
}

THREAD_ENTRY static void *lb_main(void *arg)
{
    lb_state *b = (lb_state *)arg;
    for (;;) {
        while (!b->stop && lb_drain_once(b, oem_write_raw, 1)) { }
        if (!b->stop) lb_stats(b);
        oem_delay(20);
    }
    return 0;
}

/* Called by log_open for every log fd. The ring is created with the first one. */
static void lb_reg(int fd)
{
    lb_state *b = lb_get(), *exp = 0;
    qnx_timespec ts;
    u32 i;
    int n, rc;
    if (fd < 0 || fd >= 256 || !cfg_get()->num[K_LOGBUF]) return;
    if (!b) {
        b = (lb_state *)CFG_NEW(sizeof(lb_state));
        if (!b) return;
        for (i = 0; i < sizeof(lb_state); i += 4) *(u32 *)((char *)b + i) = 0;   /* operator new: 8 byte aligned */
        b->stat_fd = -1;
        if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) b->sec0 = ts.sec;
        if (!__atomic_compare_exchange_n(&cfg_state.logbuf, (void **)&exp, b, 0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST)) {
            b = exp;                               /* another thread was first (its block stays) */
        } else {
            b->stat_fd = log_open_raw(0, lb_default_log);
            rc = oem_pthread_create(&b->tid, 0, lb_main, b);
            if (rc != 0) { b->stop = 2; return; }  /* no writer: nothing gets registered, direct writes */
            if (b->stat_fd >= 0) {
                oem_write_raw(b->stat_fd, lb_head, sizeof lb_head - 1);
                n = oem_snprintf(b->line, sizeof b->line, f_lbb, 0, LB_SIZE, rc == 0);
                if (n > 0 && n < (int)sizeof b->line) oem_write_raw(b->stat_fd, b->line, (u32)n);
            }
        }
    }
    if (b->stop == 2) return;
    __atomic_or_fetch(&b->fds[fd >> 5], 1u << (fd & 31), __ATOMIC_SEQ_CST);
}

/* oem_write everywhere in the blob. */
__attribute__((used, noinline)) static int lb_write(int fd, const void *buf, u32 n)
{
    lb_state *b = lb_get();
    u32 need, h, used, i;
    const unsigned char *s = (const unsigned char *)buf;
    if (!b || b->stop || !n || n > LB_JOIN || !lb_is(b, fd)) return oem_write_raw(fd, buf, n);
    need = 4 + ((n + 3) & ~3u);
    h = __atomic_load_n(&b->head, __ATOMIC_RELAXED);
    do {
        used = h - __atomic_load_n(&b->tail, __ATOMIC_ACQUIRE);
        if (used + need > LB_SIZE) {
            __atomic_add_fetch(&b->drop, 1, __ATOMIC_RELAXED);
            return (int)n;
        }
    } while (!__atomic_compare_exchange_n(&b->head, &h, h + need, 1, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED));
    if (used + need > b->hi) b->hi = used + need;
    for (i = 0; i < n; ++i) b->ring[(h + 4 + i) & LB_MASK] = s[i];
    __atomic_store_n((volatile u32 *)(b->ring + (h & LB_MASK)), LB_READY | ((u32)fd << 20) | n, __ATOMIC_RELEASE);
    return (int)n;
}

/* OEM_CLOSE everywhere in the blob. A log fd is closed only after its lines are on the card. */
__attribute__((used, noinline)) static int lb_close(int fd)
{
    lb_state *b = lb_get();
    int i;
    if (b && lb_is(b, fd)) {
        for (i = 0; i < 400 && !b->stop && b->tail != b->head; ++i) oem_delay(5);
        __atomic_and_fetch(&b->fds[fd >> 5], ~(1u << (fd & 31)), __ATOMIC_SEQ_CST);
    }
    return OEM_CLOSE_RAW(fd);
}

/* Fault handler: stop the writer and put the rest of the ring on the card. */
static void lb_crash_flush(int (*wr)(int, const void *, u32))
{
    lb_state *b = lb_get();
    int i;
    if (!b || b->stop) return;
    b->stop = 1;
    for (i = 0; i < 64 && lb_drain_once(b, wr, 0); ++i) { }
}
#else
static int lb_close(int fd) { return OEM_CLOSE_RAW(fd); }
#endif

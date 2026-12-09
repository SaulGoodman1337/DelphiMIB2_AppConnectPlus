/* RC47 jitter=1: where does video stutter come from? -> <card>/mods/log/jitter.log
 *
 * profile.log only has the largest arrival gap per second. This log has, for
 * every video packet handed to the decoder (pipeline_decode, one call per
 * picture), the phone's own media timestamp next to the arrival time:
 *
 *   F <arr_us> <ts_hi> <ts_lo> <len>
 *       arr_us  arrival, CLOCK_MONOTONIC in us (32 bit, wraps after 71 min)
 *       ts_hi/ts_lo  the 64 bit timestamp of the AA media message, hex, raw
 *                    (unit decided in the evaluation from the ratio to arr)
 *       len     packet length in bytes
 *   S <arr_us> n=<pictures> a25=<..> a50=<..> a100=<..> amax=<us>
 *       once per second with pictures: arrival gaps above 25/50/100 ms and
 *       the largest gap, for reading on the card without a tool.
 *
 * Evaluation (tools/jitter_eval.py): gap already in the timestamps = the
 * phone did not produce the picture; even timestamps, uneven arrival = the
 * way phone -> WLAN -> dongle -> USB -> receive thread.
 *
 * Decode thread only. State on the heap (no RW tail left), pointer in
 * cfg_state.jitter. Lines go through the log ring (logbuf.c), so writing
 * costs no card I/O in this thread. */
typedef struct {
    int fd;
    u32 last, win0, n, a25, a50, a100, amax, any;
} jit_state;

static const char jit_name[] = "jitter.log";
static const char jit_head[] =
    "# aa-jitter v1 (RC47): F arr_us ts_hi ts_lo len (per video packet, ts = phone media timestamp, hex) | S arr_us n a25 a50 a100 = arrival gaps over 25/50/100 ms, amax us\n";
static const char jit_f[] = "F %u %x %x %u\n";
static const char jit_s[] = "S %u n=%u a25=%u a50=%u a100=%u amax=%u\n";

static void jit_frame(unsigned long long ts, u32 len)
{
    jit_state *j;
    char line[96];
    u32 t;
    int n;
    if (!cfg_get()->num[K_JITTER]) return;
    j = (jit_state *)cfg_state.jitter;
    if (!j) {
        j = (jit_state *)CFG_NEW(sizeof(jit_state));
        if (!j) return;
        j->last = 0; j->win0 = 0; j->n = 0; j->a25 = 0; j->a50 = 0; j->a100 = 0; j->amax = 0; j->any = 0;
        j->fd = log_open(0, jit_name);
        cfg_state.jitter = j;
        if (j->fd >= 0) oem_write(j->fd, jit_head, sizeof jit_head - 1);
    }
    if (j->fd < 0) return;
    t = now_us();
    if (j->any && t - j->win0 >= 1000000u) {
        n = oem_snprintf(line, sizeof line, jit_s, t, j->n, j->a25, j->a50, j->a100, j->amax);
        if (n > 0) oem_write(j->fd, line, (u32)n < sizeof line ? (u32)n : sizeof line - 1);
        j->win0 = t; j->n = 0; j->a25 = 0; j->a50 = 0; j->a100 = 0; j->amax = 0;
    }
    if (j->any) {
        u32 d = t - j->last;
        if (j->n) {                      /* gaps inside the window only: idle time is no stutter */
            if (d > 25000u) ++j->a25;
            if (d > 50000u) ++j->a50;
            if (d > 100000u) ++j->a100;
            if (d > j->amax) j->amax = d;
        }
    } else {
        j->any = 1;
        j->win0 = t;
    }
    j->last = t;
    ++j->n;
    n = oem_snprintf(line, sizeof line, jit_f, t, (u32)(ts >> 32), (u32)ts, len);
    if (n > 0) oem_write(j->fd, line, (u32)n < sizeof line ? (u32)n : sizeof line - 1);
}

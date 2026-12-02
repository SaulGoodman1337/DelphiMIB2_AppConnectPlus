/* Standalone clock/trace smoke test. No OEM processes or hardware interfaces. */
#include "ap_trace.h"
#include <stdlib.h>

#define SAMPLES 10000U
static ap_frame storage[SAMPLES];

int main(void) {
    struct timespec res;
    uint64_t start, prev, now, min = UINT64_MAX, end, frame_start, frame_end;
    unsigned i, equal = 0;
    ap_trace t;
    ap_frame frame;
    if (clock_getres(CLOCK_MONOTONIC, &res) != 0) {
        perror("clock_getres"); return 1;
    }
    start = prev = ap_now();
    if (start == AP_MISSING) return 1;
    for (i = 0; i < SAMPLES; ++i) {
        now = ap_now();
        if (now == AP_MISSING || now < prev) return 1;
        if (now == prev) ++equal;
        else if (now - prev < min) min = now - prev;
        prev = now;
    }
    end = prev;
    if (ap_init(&t, storage, SAMPLES, AP_AA, "clock-probe")) return 1;
    frame_start = ap_now();
    if (frame_start == AP_MISSING) return 1;
    for (i = 0; i < SAMPLES; ++i) {
        if (ap_begin(&t, &frame, 0) ||
            ap_mark(&frame, AP_DECODE_START) || ap_mark(&frame, AP_DECODE_END) ||
            ap_mark(&frame, AP_COPY_START) || ap_mark(&frame, AP_COPY_END) ||
            ap_mark(&frame, AP_POST_START) || ap_mark(&frame, AP_POST_END) ||
            ap_mark(&frame, AP_ACK) || ap_finish(&t, &frame, AP_OK)) return 1;
    }
    frame_end = ap_now();
    if (frame_end == AP_MISSING || frame_end < frame_start || t.count != SAMPLES ||
        t.overwritten || t.rejected) return 1;
    printf("samples=%u\nclock_getres_ns=%" PRIu64 "\n", SAMPLES,
           (uint64_t)((uint64_t)res.tv_sec * 1000000000ULL + (uint64_t)res.tv_nsec));
    printf("equal_clock_reads=%u\n", equal);
    if (min == UINT64_MAX) puts("min_positive_observed_delta_ns=unresolved");
    else printf("min_positive_observed_delta_ns=%" PRIu64 "\n", min);
    printf("clock_loop_mean_ns=%.2f\nsynthetic_trace_loop_mean_ns=%.2f\n",
           (double)(end - start)/SAMPLES, (double)(frame_end - frame_start)/SAMPLES);
    printf("frame_struct_bytes=%zu\ntrace_struct_bytes=%zu\n", sizeof(ap_frame), sizeof(ap_trace));
    return fflush(stdout) == 0 ? 0 : 1;
}

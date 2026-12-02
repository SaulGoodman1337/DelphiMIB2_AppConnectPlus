#ifndef AP_TRACE_H
#define AP_TRACE_H
/* C99, POSIX CLOCK_MONOTONIC. One producer per ring; export after quiescence. */
#include <stdint.h>
#include <inttypes.h>
#include <stddef.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

#define AP_MISSING UINT64_MAX
enum ap_stage { AP_RX, AP_DECODE_START, AP_DECODE_END, AP_COPY_START,
    AP_COPY_END, AP_POST_START, AP_POST_END, AP_ACK, AP_PRESENT, AP_STAGES };
enum ap_status { AP_UNKNOWN, AP_OK, AP_ERROR, AP_NO_OUTPUT };
enum ap_protocol { AP_AA, AP_CP };
typedef struct {
    uint64_t id, bytes, ns[AP_STAGES];
    unsigned status;
} ap_frame;
typedef struct {
    ap_frame *slots;
    size_t capacity, next, count;
    uint64_t sequence, overwritten, rejected;
    enum ap_protocol protocol;
    char session[64];
} ap_trace;

static inline int ap_init(ap_trace *t, ap_frame *storage, size_t capacity,
                         enum ap_protocol protocol, const char *session) {
    size_t n;
    if (!t || !storage || !capacity || !session ||
        (protocol != AP_AA && protocol != AP_CP)) return -1;
    n = strlen(session);
    if (!n || n >= sizeof(t->session) ||
        strspn(session, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_.-") != n) return -1;
    memset(t, 0, sizeof(*t));
    t->slots = storage; t->capacity = capacity; t->protocol = protocol;
    memcpy(t->session, session, n+1);
    return 0;
}

static inline uint64_t ap_now(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) || ts.tv_sec < 0 ||
        ts.tv_nsec < 0 || ts.tv_nsec >= 1000000000L ||
        (uint64_t)ts.tv_sec > (UINT64_MAX-1000000000ULL)/1000000000ULL) return AP_MISSING;
    return (uint64_t)ts.tv_sec*1000000000ULL+(uint64_t)ts.tv_nsec;
}

/* Start once per verified complete access unit; finish once, in receive order. */
static inline int ap_begin_at(ap_trace *t, ap_frame *f, uint64_t bytes, uint64_t ns) {
    unsigned i;
    if (t->sequence == UINT64_MAX) return -1;
    f->id = t->sequence++; f->bytes = bytes; f->status = AP_UNKNOWN;
    for (i=0; i<AP_STAGES; ++i) f->ns[i] = AP_MISSING;
    f->ns[AP_RX] = ns;
    return 0;
}
static inline int ap_begin(ap_trace *t, ap_frame *f, uint64_t bytes) {
    return ap_begin_at(t, f, bytes, ap_now());
}
/* AP_PRESENT is reserved: this module cannot observe scanout. */
static inline int ap_mark_at(ap_frame *f, enum ap_stage stage, uint64_t ns) {
    if (stage <= AP_RX || stage >= AP_PRESENT || f->ns[stage] != AP_MISSING || ns == AP_MISSING) return -1;
    f->ns[stage] = ns;
    return 0;
}
static inline int ap_mark(ap_frame *f, enum ap_stage stage) {
    return ap_mark_at(f, stage, ap_now());
}
static inline int ap_finish(ap_trace *t, ap_frame *f, enum ap_status status) {
    unsigned i;
    uint64_t last = f->ns[AP_RX];
    if (last == AP_MISSING || status < AP_UNKNOWN || status > AP_NO_OUTPUT ||
        f->ns[AP_PRESENT] != AP_MISSING || (t->protocol == AP_CP && f->ns[AP_ACK] != AP_MISSING) ||
        ((status == AP_OK || status == AP_ERROR) && f->ns[AP_POST_END] == AP_MISSING) ||
        (status == AP_NO_OUTPUT && (f->ns[AP_POST_START] != AP_MISSING || f->ns[AP_POST_END] != AP_MISSING))) goto reject;
    for (i=AP_DECODE_START; i<=AP_ACK; ++i) {
        if (f->ns[i] == AP_MISSING) continue;
        if (f->ns[i] < last) goto reject;
        last = f->ns[i];
    }
    if (t->count) {
        size_t prev = t->next ? t->next-1 : t->capacity-1;
        if (f->id <= t->slots[prev].id || f->ns[AP_RX] < t->slots[prev].ns[AP_RX]) goto reject;
    }
    f->status = (unsigned)status;
    t->slots[t->next] = *f;
    if (++t->next == t->capacity) t->next = 0;
    if (t->count < t->capacity) ++t->count;
    else ++t->overwritten;
    return 0;
reject:
    ++t->rejected;
    return -1;
}
/* Export only after producer stops; no I/O anywhere on the hot path. */
static inline int ap_export_csv(const ap_trace *t, FILE *out) {
    static const char *const names[] = {"unknown", "ok", "error", "no_output"};
    size_t i, idx = t->count == t->capacity ? t->next : 0;
    if (fputs("session,protocol,frame_id,payload_bytes,rx_ns,decode_start_ns,decode_end_ns,copy_start_ns,copy_end_ns,post_start_ns,post_end_ns,ack_ns,present_ns,post_status\n", out) == EOF) return -1;
    for (i=0; i<t->count; ++i) {
        const ap_frame *f = &t->slots[idx];
        unsigned j;
        if (fprintf(out, "%s,%s,%" PRIu64 ",%" PRIu64, t->session,
                    t->protocol == AP_AA ? "aa" : "cp", f->id, f->bytes) < 0) return -1;
        for (j=0; j<AP_STAGES; ++j) {
            if (fputc(',',out)==EOF) return -1;
            if (f->ns[j]!=AP_MISSING && fprintf(out,"%" PRIu64,f->ns[j])<0) return -1;
        }
        if (fprintf(out, ",%s\n", names[f->status]) < 0) return -1;
        if (++idx == t->capacity) idx=0;
    }
    return ferror(out) ? -1 : 0;
}
static inline int ap_export_meta(const ap_trace *t, FILE *out) {
    return fprintf(out,"{\"session\":\"%s\",\"attempted\":%" PRIu64 ",\"retained\":%zu,\"overwritten\":%" PRIu64 ",\"rejected\":%" PRIu64 "}\n",
                   t->session,t->sequence,t->count,t->overwritten,t->rejected)<0 ? -1 : 0;
}
#endif

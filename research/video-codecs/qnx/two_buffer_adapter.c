/* Two-buffer adapter prototype, see two_buffer_adapter.h. C99 + POSIX threads. */
#define _POSIX_C_SOURCE 200112L
#include "two_buffer_adapter.h"
#include "../host/buffer_model.c"

#include <stdlib.h>
#include <time.h>

typedef struct {
    uint32_t bytes, width, height, tag;
} slot_meta;

struct tba_adapter {
    pthread_mutex_t lock;
    pool p;
    tba_ops ops;
    void *dest[2];
    uint32_t cap[2];
    slot_meta meta[2];
    uint32_t decode_timeout_ms, read_timeout_ms;
    /* outstanding decode and reader, mirrored from the model */
    int dec_active, rd_active;
    ticket dec, rd;
    uint64_t dec_deadline, rd_deadline;
    uint32_t first_tag;   /* tags of this pool start here; 0 = none yet */
    tba_stats st;
};

uint64_t tba_now_ms(void)
{
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    /* time_t is unsigned 32 bit on QNX 6.5.0 ARM; widen before multiplying. */
    return (uint64_t)ts.tv_sec * 1000u + (uint64_t)ts.tv_nsec / 1000000u;
}

tba_adapter *tba_create(const tba_ops *ops, void *dest[2], const uint32_t cap[2],
                        uint32_t decode_timeout_ms, uint32_t read_timeout_ms)
{
    tba_adapter *a;
    if (!ops || !ops->submit || !dest || !cap || !dest[0] || !dest[1] ||
        dest[0] == dest[1] || !cap[0] || !cap[1] ||
        !decode_timeout_ms || !read_timeout_ms) return NULL;
    a = calloc(1, sizeof *a);
    if (!a) return NULL;
    if (pthread_mutex_init(&a->lock, NULL) != 0) { free(a); return NULL; }
    a->ops = *ops;
    a->dest[0] = dest[0]; a->dest[1] = dest[1];
    a->cap[0] = cap[0]; a->cap[1] = cap[1];
    a->decode_timeout_ms = decode_timeout_ms;
    a->read_timeout_ms = read_timeout_ms;
    return a;
}

void tba_destroy(tba_adapter *a)
{
    if (!a) return;
    pthread_mutex_destroy(&a->lock);
    free(a);
}

tba_status tba_start(tba_adapter *a)
{
    tba_status s;
    pthread_mutex_lock(&a->lock);
    s = start(&a->p) ? TBA_OK : TBA_STOPPED;
    /* Tags from an earlier run must never be accepted as reordered output. */
    if (s == TBA_OK) a->first_tag = 0;
    pthread_mutex_unlock(&a->lock);
    return s;
}

tba_status tba_decode(tba_adapter *a, const void *in, uint32_t len, uint64_t now_ms)
{
    ticket t;
    unsigned slot;
    int rc;
    if (!in || !len) return TBA_ERROR;
    pthread_mutex_lock(&a->lock);
    if (!a->p.running || a->p.fault) { pthread_mutex_unlock(&a->lock); return TBA_STOPPED; }
    /* Tags are the low 32 bits of the ticket serial: fail closed before wrap. */
    if (a->p.last >= UINT32_MAX) { pthread_mutex_unlock(&a->lock); return TBA_STOPPED; }
    if (!submit(&a->p, &t)) { pthread_mutex_unlock(&a->lock); return TBA_BUSY; }
    slot = t.slot;
    a->dec = t;
    a->dec_active = 1;
    a->dec_deadline = now_ms + a->decode_timeout_ms;
    if (!a->first_tag) a->first_tag = (uint32_t)t.serial;
    ++a->st.submitted;
    pthread_mutex_unlock(&a->lock);

    /* Not under the lock: the OEM proxy waits for a command response that may
     * be delivered by the same thread that later calls tba_output_ready(). */
    rc = a->ops.submit(a->ops.ctx, a->dest[slot], a->cap[slot], in, len,
                       (uint32_t)t.serial);

    if (rc == 0) return TBA_OK;
    pthread_mutex_lock(&a->lock);
    /* Request never reached the decoder: no callback will come, slot is ours. */
    if (a->dec_active && a->dec.serial == t.serial && complete(&a->p, t, false)) {
        a->dec_active = 0;
        --a->st.submitted;
    }
    pthread_mutex_unlock(&a->lock);
    return TBA_ERROR;
}

static tba_status fault_decode(tba_adapter *a)
{
    if (decode_timeout(&a->p, a->dec)) { a->dec_active = 0; return TBA_FAULT; }
    return TBA_REJECTED;
}

tba_status tba_output_ready(tba_adapter *a, uint32_t tag, uint32_t bytes,
                            uint32_t width, uint32_t height)
{
    tba_status s = TBA_OK;
    uint32_t cur;
    unsigned slot;
    pthread_mutex_lock(&a->lock);
    if (!a->dec_active) {
        /* After a decode timeout or a duplicate notification. */
        ++a->st.late;
        pthread_mutex_unlock(&a->lock);
        return TBA_REJECTED;
    }
    cur = (uint32_t)a->dec.serial;
    slot = a->dec.slot;
    if (tag == 0 || tag > cur || tag < a->first_tag || (bytes == 0 && tag != cur) ||
        bytes > a->cap[slot]) {
        /* Not a tag we issued for this pool, or impossible size: ownership of
         * the destination is unknown, quarantine it. */
        ++a->st.unknown_tag;
        s = fault_decode(a);
        pthread_mutex_unlock(&a->lock);
        return s;
    }
    if (!complete(&a->p, a->dec, bytes != 0)) {
        ++a->st.late;
        pthread_mutex_unlock(&a->lock);
        return TBA_REJECTED;
    }
    a->dec_active = 0;
    ++a->st.completed;
    if (!bytes) ++a->st.no_picture;
    else if (tag != cur) ++a->st.reordered; /* older input's picture, same slot */
    a->meta[slot].bytes = bytes;
    a->meta[slot].width = width;
    a->meta[slot].height = height;
    a->meta[slot].tag = tag;
    pthread_mutex_unlock(&a->lock);
    return s;
}

tba_status tba_acquire(tba_adapter *a, tba_frame *f, uint64_t now_ms)
{
    ticket t;
    if (!f) return TBA_ERROR;
    pthread_mutex_lock(&a->lock);
    if (!a->p.running || a->p.fault) { pthread_mutex_unlock(&a->lock); return TBA_STOPPED; }
    if (!acquire(&a->p, &t)) { pthread_mutex_unlock(&a->lock); return TBA_EMPTY; }
    a->rd = t;
    a->rd_active = 1;
    a->rd_deadline = now_ms + a->read_timeout_ms;
    f->pixels = a->dest[t.slot];
    f->bytes = a->meta[t.slot].bytes;
    f->width = a->meta[t.slot].width;
    f->height = a->meta[t.slot].height;
    f->tag = a->meta[t.slot].tag;
    f->serial = t.serial;
    f->slot = t.slot;
    pthread_mutex_unlock(&a->lock);
    return TBA_OK;
}

tba_status tba_release(tba_adapter *a, const tba_frame *f)
{
    ticket t;
    tba_status s;
    if (!f) return TBA_ERROR;
    t.slot = f->slot;
    t.serial = f->serial;
    pthread_mutex_lock(&a->lock);
    if (a->rd_active && a->rd.serial == t.serial && release(&a->p, t)) {
        a->rd_active = 0;
        s = TBA_OK;
    } else {
        ++a->st.late;
        s = TBA_REJECTED;
    }
    pthread_mutex_unlock(&a->lock);
    return s;
}

tba_status tba_poll(tba_adapter *a, uint64_t now_ms)
{
    tba_status s = TBA_OK;
    pthread_mutex_lock(&a->lock);
    if (a->dec_active && now_ms >= a->dec_deadline && decode_timeout(&a->p, a->dec)) {
        a->dec_active = 0;
        ++a->st.decode_timeouts;
        s = TBA_FAULT;
    }
    if (a->rd_active && now_ms >= a->rd_deadline && read_timeout(&a->p, a->rd)) {
        a->rd_active = 0;
        ++a->st.read_timeouts;
        s = TBA_FAULT;
    }
    pthread_mutex_unlock(&a->lock);
    return s;
}

void tba_stop(tba_adapter *a)
{
    pthread_mutex_lock(&a->lock);
    stop(&a->p);
    pthread_mutex_unlock(&a->lock);
}

int tba_drained(tba_adapter *a)
{
    int d;
    pthread_mutex_lock(&a->lock);
    d = drained(&a->p) && !a->dec_active && !a->rd_active;
    pthread_mutex_unlock(&a->lock);
    return d;
}

int tba_faulted(tba_adapter *a)
{
    int f;
    pthread_mutex_lock(&a->lock);
    f = a->p.fault;
    pthread_mutex_unlock(&a->lock);
    return f;
}

tba_stats tba_get_stats(tba_adapter *a)
{
    tba_stats s;
    pthread_mutex_lock(&a->lock);
    s = a->st;
    pthread_mutex_unlock(&a->lock);
    return s;
}

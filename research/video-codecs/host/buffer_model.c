/* Host-only C99 ownership model; not a QNX/MCP adapter.
 * All calls must be serialized by one owner or an external mutex.
 * Initialize once per adapter lifetime, never reset while callbacks can arrive.
 * Tickets are local identities, not the OEM callback token.
 */
#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>

typedef enum { FREE, DECODING, READY, READING, UNCERTAIN } state;
typedef struct { unsigned slot; uint64_t serial; } ticket;
typedef struct { state s; uint64_t serial; } buffer;
typedef struct {
    buffer b[2];
    uint64_t last;
    bool running, fault;
    unsigned next;
} pool;

static bool matches(const pool *p, ticket t, state s)
{
    return t.slot < 2 && t.serial != 0 &&
        p->b[t.slot].serial == t.serial && p->b[t.slot].s == s;
}

static bool drained(const pool *p)
{
    return !p->running && !p->fault &&
        p->b[0].s == FREE && p->b[1].s == FREE;
}

static bool start(pool *p)
{
    if (!drained(p) || p->last == UINT64_MAX) return false;
    p->running = true;
    return true;
}

static bool submit(pool *p, ticket *t)
{
    unsigned i, j;
    if (!p->running || p->fault || !t || p->last == UINT64_MAX)
        return false;
    /* The OEM has one input mapping and one request context. */
    if (p->b[0].s == DECODING || p->b[1].s == DECODING)
        return false;
    for (i = 0; i < 2; ++i) {
        j = (p->next + i) % 2;
        if (p->b[j].s != FREE) continue;
        p->b[j].s = DECODING;
        p->b[j].serial = ++p->last;
        *t = (ticket){j, p->last};
        p->next = (j + 1) % 2;
        return true;
    }
    return false;
}

/* Call ONLY on correlated completion with a proven DMA completion contract.
 * has_picture=false represents successful consumption without output.
 */
static bool complete(pool *p, ticket t, bool has_picture)
{
    if (!matches(p, t, DECODING)) return false;
    p->b[t.slot].s = p->running && !p->fault && has_picture ? READY : FREE;
    return true;
}

static bool acquire(pool *p, ticket *t)
{
    unsigned i, best = 2;
    if (!p->running || p->fault || !t) return false;
    /* A single consumer; retain FIFO among ready frames. */
    if (p->b[0].s == READING || p->b[1].s == READING) return false;
    for (i = 0; i < 2; ++i)
        if (p->b[i].s == READY &&
            (best == 2 || p->b[i].serial < p->b[best].serial)) best = i;
    if (best == 2) return false;
    p->b[best].s = READING;
    *t = (ticket){best, p->b[best].serial};
    return true;
}

/* Copy path: source no longer read. Import path: actual display release. */
static bool release(pool *p, ticket t)
{
    if (!matches(p, t, READING)) return false;
    p->b[t.slot].s = FREE;
    return true;
}

static void stop(pool *p)
{
    unsigned i;
    p->running = false;
    for (i = 0; i < 2; ++i)
        if (p->b[i].s == READY) p->b[i].s = FREE;
}

/* Timeout/error is not a fence. Quarantine until external recovery.
 * Intentionally no recovery/reset API: requires a proven adapter contract.
 * A ticket names a frame, not an operation, so each timer must say which
 * phase it guarded. A timer is accepted only while its own phase is still
 * active; a stale decoder timer arriving during READING is rejected without
 * any state change. Serials are never reused, so a slot cannot re-enter the
 * same phase under the same ticket.
 */
static bool timeout_in(pool *p, ticket t, state phase)
{
    if (!matches(p, t, phase)) return false;
    p->b[t.slot].s = UNCERTAIN;
    p->fault = true;
    stop(p);
    return true;
}

/* Decoder deadline for a ticket returned by submit(). */
static bool decode_timeout(pool *p, ticket t)
{
    return timeout_in(p, t, DECODING);
}

/* Reader/display deadline for a ticket returned by acquire(). */
static bool read_timeout(pool *p, ticket t)
{
    return timeout_in(p, t, READING);
}

#ifdef BUFFER_MODEL_TEST
#include <assert.h>
#include <stdio.h>

int main(void)
{
    pool p = {0}, q = {0}, r = {0}, z = {0};
    ticket a, b, c, d, bad = {2, 1};
    assert(drained(&p) && start(&p) && !start(&p));
    assert(submit(&p, &a) && !submit(&p, &b));
    assert(!complete(&p, bad, true) && !release(&p, a));
    assert(complete(&p, a, true) && !complete(&p, a, true));
    assert(acquire(&p, &c) && c.serial == a.serial);
    assert(submit(&p, &b) && a.slot != b.slot);
    assert(complete(&p, b, true) && !submit(&p, &d) && !acquire(&p, &d));
    assert(release(&p, c) && !release(&p, c));
    assert(acquire(&p, &d) && d.serial == b.serial);
    assert(submit(&p, &a) && !complete(&p, c, true));
    stop(&p);
    assert(!drained(&p) && !start(&p) && !submit(&p, &b));
    assert(complete(&p, a, true) && !drained(&p));
    assert(release(&p, d) && drained(&p));
    assert(start(&p) && submit(&p, &b) && !complete(&p, a, true));
    assert(complete(&p, b, false) && !acquire(&p, &c));
    stop(&p); assert(drained(&p));
    assert(start(&p) && submit(&p, &a) && complete(&p, a, true));
    assert(submit(&p, &b) && complete(&p, b, true));
    assert(acquire(&p, &c) && c.serial == a.serial);
    assert(release(&p, c)); stop(&p); assert(drained(&p));
    puts("PASS overlap, backpressure, FIFO, drain, stale/duplicate events, no picture");
    assert(start(&q) && submit(&q, &a) && complete(&q, a, true));
    assert(acquire(&q, &c) && submit(&q, &b) && !read_timeout(&q, b));
    assert(decode_timeout(&q, b));
    assert(!complete(&q, b, true) && !submit(&q, &a));
    assert(release(&q, c) && !drained(&q) && !start(&q));
    assert(start(&r) && submit(&r, &a) && complete(&r, a, true));
    assert(acquire(&r, &c) && submit(&r, &b) && !decode_timeout(&r, c));
    assert(read_timeout(&r, c));
    assert(complete(&r, b, true) && !release(&r, c) && !drained(&r));
    puts("PASS decoder and consumer timeout quarantine");
    {
        pool s = {0};
        ticket dt, rt;
        buffer before;
        assert(start(&s) && submit(&s, &dt) && complete(&s, dt, true));
        assert(acquire(&s, &rt) && dt.slot == rt.slot && dt.serial == rt.serial);
        before = s.b[rt.slot];
        assert(!decode_timeout(&s, dt)); /* stale decoder timer */
        assert(s.b[rt.slot].s == before.s && s.b[rt.slot].serial == before.serial);
        assert(!s.fault && s.running);
        assert(release(&s, rt));
        stop(&s); assert(drained(&s));
    }
    puts("PASS stale decoder timeout during READING rejected");
    z.last = UINT64_MAX - 1;
    assert(start(&z) && submit(&z, &a) && a.serial == UINT64_MAX);
    assert(complete(&z, a, false) && !submit(&z, &b));
    stop(&z); assert(drained(&z) && !start(&z));
    puts("PASS ticket exhaustion fails closed");
    return 0;
}
#endif

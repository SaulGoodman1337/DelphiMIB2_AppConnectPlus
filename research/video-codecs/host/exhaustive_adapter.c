/* Bounded serialized event exploration; no hardware or real threads. */
#include "buffer_model.c"
#include <assert.h>
#include <stdio.h>
#include <inttypes.h>

#define DEPTH 12u
static uint64_t visits, accepted, rejected, unchanged, overlap, quarantine;

static bool equal(const pool *a, const pool *b)
{
    unsigned i;
    if (a->last != b->last || a->running != b->running ||
        a->fault != b->fault || a->next != b->next) return false;
    for (i=0; i<2; ++i)
        if (a->b[i].s != b->b[i].s || a->b[i].serial != b->b[i].serial)
            return false;
    return true;
}

static void invariant(const pool *p)
{
    unsigned i, d=0, r=0, u=0;
    assert(p->next < 2);
    for (i=0; i<2; ++i) {
        state s=p->b[i].s;
        assert(s >= FREE && s <= UNCERTAIN);
        assert(p->b[i].serial <= p->last);
        if (s != FREE) assert(p->b[i].serial != 0);
        d += s==DECODING; r += s==READING; u += s==UNCERTAIN;
        if (!p->running) assert(s != READY);
    }
    assert(d<=1 && r<=1);
    assert(!p->b[0].serial || p->b[0].serial != p->b[1].serial);
    assert(p->fault == (u!=0));
    if (p->fault) assert(!p->running);
    assert(drained(p) == (!p->running && !p->fault && !d && !r));
    overlap += d && r; quarantine += u!=0;
}

static void explore(pool p, unsigned depth);

static void edge(const pool *before, pool after, bool ok, unsigned depth)
{
    unsigned i;
    if (!ok) { ++rejected; assert(equal(before,&after)); return; }
    ++accepted;
    assert(after.last >= before->last);
    if (before->fault) assert(after.fault);
    for (i=0; i<2; ++i)
        if (before->b[i].s==UNCERTAIN) {
            assert(after.b[i].s==UNCERTAIN);
            assert(after.b[i].serial==before->b[i].serial);
        }
    if (equal(before,&after)) { ++unchanged; return; }
    explore(after,depth+1);
}

static void explore(pool p, unsigned depth)
{
    pool q;
    ticket t;
    unsigned slot, op, i, oldest=2;
    uint64_t serial;
    bool ok, expected;
    ++visits; invariant(&p);
    if (depth==DEPTH) return;
    q=p; ok=start(&q); assert(ok==drained(&p)); edge(&p,q,ok,depth);
    q=p; stop(&q); edge(&p,q,true,depth);
    q=p; ok=submit(&q,&t);
    expected=p.running && !p.fault && p.b[0].s!=DECODING &&
        p.b[1].s!=DECODING && (p.b[0].s==FREE || p.b[1].s==FREE);
    assert(ok==expected);
    if (ok) { assert(t.slot<2 && p.b[t.slot].s==FREE && t.serial==p.last+1); }
    edge(&p,q,ok,depth);
    for (i=0; i<2; ++i)
        if (p.b[i].s==READY && (oldest==2 || p.b[i].serial<p.b[oldest].serial)) oldest=i;
    q=p; ok=acquire(&q,&t);
    expected=p.running && !p.fault && oldest<2 && p.b[0].s!=READING && p.b[1].s!=READING;
    assert(ok==expected);
    if (ok) assert(t.slot==oldest && t.serial==p.b[oldest].serial);
    edge(&p,q,ok,depth);
    /* All historical ticket serials, zero, one future serial, invalid slot. */
    for (slot=0; slot<3; ++slot) for (serial=0; serial<=p.last+1; ++serial)
        for (op=0; op<5; ++op) {
            bool valid=slot<2 && serial!=0 && p.b[slot].serial==serial;
            state s=valid ? p.b[slot].s : FREE;
            t=(ticket){slot,serial}; q=p;
            if (op<2) { ok=complete(&q,t,op==1); expected=valid && s==DECODING; }
            else if (op==2) { ok=release(&q,t); expected=valid && s==READING; }
            else if (op==3) { ok=decode_timeout(&q,t); expected=valid && s==DECODING; }
            else { ok=read_timeout(&q,t); expected=valid && s==READING; }
            assert(ok==expected); edge(&p,q,ok,depth);
        }
}

static void deadlines(void)
{
    pool a={0}, b={0}; ticket t,u;
    assert(start(&a) && submit(&a,&t));
    stop(&a); assert(!drained(&a) && !start(&a)); /* missing callback */
    assert(!read_timeout(&a,t) && decode_timeout(&a,t));
    assert(!complete(&a,t,true) && !drained(&a));
    assert(start(&b) && submit(&b,&t));
    assert(complete(&b,t,true) && !decode_timeout(&b,t)); /* completion first */
    assert(acquire(&b,&u)); stop(&b); assert(!drained(&b));
    assert(release(&b,u) && !read_timeout(&b,u) && drained(&b));
    assert(start(&b) && submit(&b,&t) && complete(&b,t,true) && acquire(&b,&u));
    assert(!decode_timeout(&b,t) && read_timeout(&b,u)); /* timeout first */
    assert(!release(&b,u) && !drained(&b));
}

/* Regression for the former phase ambiguity: a ticket identifies a frame,
 * not an operation. A stale decoder timer delivered during READING must be
 * rejected without any state change; only the reader deadline may quarantine.
 */
static void stale_decoder_timer_regression(void)
{
    pool p={0}, before; ticket d,r;
    assert(start(&p) && submit(&p,&d) && complete(&p,d,true));
    assert(acquire(&p,&r) && d.serial==r.serial && d.slot==r.slot);
    before=p;
    assert(!decode_timeout(&p,d) && equal(&before,&p));
    assert(release(&p,r)); stop(&p); assert(drained(&p));
    assert(start(&p) && submit(&p,&d) && complete(&p,d,true) && acquire(&p,&r));
    assert(!decode_timeout(&p,d) && read_timeout(&p,r));
    assert(p.b[r.slot].s==UNCERTAIN && !drained(&p));
    puts("PASS stale decoder timeout during READING rejected without state change");
}

int main(void)
{
    pool p={0};
    deadlines(); explore(p,0); stale_decoder_timer_regression();
    assert(overlap && quarantine && rejected && unchanged);
    printf("PASS depth=%u visits=%" PRIu64 " accepted=%" PRIu64 " rejected=%" PRIu64 " unchanged=%" PRIu64 " overlap=%" PRIu64 " quarantine=%" PRIu64 "\n",DEPTH,visits,accepted,rejected,unchanged,overlap,quarantine);
    puts("PASS missing callback and deadline ordering");
    return 0;
}

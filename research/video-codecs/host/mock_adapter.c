/* Host-only virtual-clock simulation. No OEM interfaces or real threads. */
#include "buffer_model.c"
#include <assert.h>
#include <stdio.h>
#include <inttypes.h>

#define RUNS 10000u
#define TICKS 300u
#define DEADLINE 20u

typedef struct {
    bool active, timed_out;
    ticket t;
    unsigned due, deadline;
} job;
typedef struct {
    uint64_t overlap, frames, no_picture, blocked, stops, restarts;
    uint64_t decoder_timeout, reader_timeout, late, duplicate;
} counts;

static uint32_t rnd(uint32_t *s)
{
    *s ^= *s << 13; *s ^= *s >> 17; *s ^= *s << 5;
    return *s;
}

static void check(const pool *p, const job *d, const job *r)
{
    unsigned i, nd = 0, nr = 0;
    for (i = 0; i < 2; ++i) {
        state s = p->b[i].s;
        nd += s == DECODING;
        nr += s == READING;
        if (s == DECODING) assert(d->active && !d->timed_out && matches(p,d->t,s));
        if (s == READING) assert(r->active && !r->timed_out && matches(p,r->t,s));
        if (s == UNCERTAIN) assert(p->fault && !p->running);
    }
    assert(nd <= 1 && nr <= 1);
    if (d->active) assert(matches(p,d->t,d->timed_out ? UNCERTAIN : DECODING));
    if (r->active) assert(matches(p,r->t,r->timed_out ? UNCERTAIN : READING));
    if (d->active && r->active) assert(d->t.slot != r->t.slot);
    if (p->fault) assert(!p->running && !drained(p));
    if (drained(p)) assert(!d->active && !r->active);
}

static void launch(job *j, ticket t, unsigned now, uint32_t *rng)
{
    unsigned delay = 1u + rnd(rng) % 12u;
    if (rnd(rng) % 500u == 0) delay = 35u;
    *j = (job){true,false,t,now+delay,now+DEADLINE};
}

static void event(pool *p, job *j, bool decode, unsigned now,
                  uint32_t *rng, counts *c)
{
    bool picture, ok;
    if (!j->active) return;
    if (now >= j->due) {
        picture = rnd(rng) % 10u != 0;
        ok = decode ? complete(p,j->t,picture) : release(p,j->t);
        assert(ok == !j->timed_out);
        if (j->timed_out) ++c->late;
        else if (decode && !picture) ++c->no_picture;
        else if (!decode) ++c->frames;
        assert(!(decode ? complete(p,j->t,picture) : release(p,j->t)));
        ++c->duplicate;
        j->active = false;
    } else if (!j->timed_out && now >= j->deadline) {
        assert(decode ? decode_timeout(p,j->t) : read_timeout(p,j->t));
        assert(!(decode ? read_timeout(p,j->t) : decode_timeout(p,j->t)));
        j->timed_out = true;
        if (decode) ++c->decoder_timeout; else ++c->reader_timeout;
    }
}

static void run(uint32_t seed, counts *c)
{
    pool p = {0};
    job d = {0}, r = {0};
    ticket t, previous = {0,0};
    unsigned now;
    assert(start(&p));
    for (now = 0; now < TICKS+40u; ++now) {
        if (now == TICKS || (p.running && rnd(&seed)%97u == 0)) {
            stop(&p); ++c->stops;
        }
        if (rnd(&seed)&1u) {
            event(&p,&d,true,now,&seed,c); event(&p,&r,false,now,&seed,c);
        } else {
            event(&p,&r,false,now,&seed,c); event(&p,&d,true,now,&seed,c);
        }
        if (previous.serial) {
            assert(!complete(&p,previous,true));
        }
        if (now < TICKS && drained(&p) && rnd(&seed)%3u == 0) {
            assert(start(&p)); ++c->restarts;
        }
        if (!d.active && now < TICKS && p.running) {
            if (submit(&p,&t)) launch(&d,t,now,&seed);
            else ++c->blocked;
        }
        if (!r.active && acquire(&p,&t)) launch(&r,t,now,&seed);
        if (!d.active && d.t.serial) previous = d.t;
        if (d.active && r.active) ++c->overlap;
        check(&p,&d,&r);
    }
    assert(!d.active && !r.active);
    assert(p.fault ? !drained(&p) : drained(&p));
}

int main(void)
{
    counts c = {0};
    uint32_t i;
    for (i=1; i<=RUNS; ++i) run(i,&c);
    assert(c.overlap && c.frames && c.no_picture && c.blocked && c.restarts);
    assert(c.decoder_timeout && c.reader_timeout && c.late && c.duplicate);
    printf("PASS %u seeds, %u virtual ticks each\n", RUNS,TICKS+40u);
    printf("overlap=%" PRIu64 " rendered=%" PRIu64 " no_picture=%" PRIu64 " blocked=%" PRIu64 "\n",c.overlap,c.frames,c.no_picture,c.blocked);
    printf("stops=%" PRIu64 " restarts=%" PRIu64 " decoder_timeout=%" PRIu64 " reader_timeout=%" PRIu64 " late=%" PRIu64 " duplicate=%" PRIu64 "\n",c.stops,c.restarts,c.decoder_timeout,c.reader_timeout,c.late,c.duplicate);
    return 0;
}

#!/usr/bin/env python3
"""Decode AA protocol 1.7 navigation messages from nav.log ("U type=8006/8007 ... hex=").
Usage: navdec.py nav.log [--all]   (default: print only changes)

Field layout (matches the device log of 2026-11-30, names after the public AA
protocol descriptions; enum values beyond what the log shows are unconfirmed):
0x8006 NavigationState     1 step* {1 maneuver{1 type, 2 roundabout_exit, 3 angle},
                                    2 road{1 name}, 3 lane*, 4 cue{1 text*}}
                           2 destination* {1 address}
0x8007 CurrentPosition     1 step_distance {1 distance, 2 time_s}
                           2 destination_distance* {1 distance, 2 eta "HH:MM", 3 time_s}
                           3 current_road {1 name}
       distance            {1 meters, 2 display "7,0", 3 unit}
"""
import sys


def varint(b, i):
    r = s = 0
    while True:
        c = b[i]; i += 1; r |= (c & 0x7f) << s; s += 7
        if c < 0x80:
            return r, i


def parse(b):
    i, d = 0, {}
    while i < len(b):
        k, i = varint(b, i); f, t = k >> 3, k & 7
        if t == 0:
            v, i = varint(b, i)
        elif t == 2:
            n, i = varint(b, i); v = b[i:i + n]; i += n
        elif t == 5:
            v = b[i:i + 4]; i += 4
        elif t == 1:
            v = b[i:i + 8]; i += 8
        else:
            raise ValueError('wire type %d' % t)
        d.setdefault(f, []).append(v)
    return d


def one(d, f, default=None):
    return d.get(f, [default])[0]


def txt(b):
    return b.decode('utf-8', 'replace') if isinstance(b, bytes) else ''


def dist(b):
    d = parse(b or b'')
    return '%sm "%s" u%s' % (one(d, 1, 0), txt(one(d, 2, b'')), one(d, 3, 0))


def state(b):
    m, out = parse(b), []
    for s in m.get(1, []):
        sd = parse(s); man = parse(one(sd, 1, b''))
        out.append('type=%s exit=%s ang=%s road="%s" lanes=%d cue=%s' % (
            one(man, 1, '-'), one(man, 2, '-'), one(man, 3, '-'),
            txt(one(parse(one(sd, 2, b'')), 1, b'')), len(sd.get(3, [])),
            [txt(c) for x in sd.get(4, []) for c in parse(x).get(1, [])]))
    dest = [txt(one(parse(x), 1, b'')) for x in m.get(2, [])]
    return 'STATE steps=[%s] dest=%s' % ('; '.join(out), dest)


def position(b):
    m = parse(b)
    sd = parse(one(m, 1, b''))
    dd = []
    for x in m.get(2, []):
        q = parse(x)
        dd.append('%s eta=%s t=%ss' % (dist(one(q, 1)), txt(one(q, 2, b'')), one(q, 3, '-')))
    road = txt(one(parse(one(m, 3, b'')), 1, b''))
    return 'POS step=%s t=%ss dest=%s road="%s"' % (dist(one(sd, 1)), one(sd, 2, '-'), dd, road)


def main():
    show_all = '--all' in sys.argv
    last = {}
    for line in open(sys.argv[1], encoding='utf-8', errors='replace'):
        p = line.split()
        if len(p) < 5 or p[1] != 'U' or not p[4].startswith('hex='):
            continue
        t, b = p[2][5:], bytes.fromhex(p[4][4:])
        s = state(b) if t == '8006' else position(b) if t == '8007' else 'raw ' + b.hex()
        if show_all or last.get(t) != s:
            print(p[0], t, s)
        last[t] = s


if __name__ == '__main__':
    main()

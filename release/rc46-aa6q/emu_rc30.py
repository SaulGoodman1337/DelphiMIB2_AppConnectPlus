#!/usr/bin/env python3
"""Emulates the RC21 nav routeMessage wrapper (nav.c nav_route) inside the real
RC21 binary with the real libautoreceiver.so.1 mapped next to it (unicorn).

Usage: emu_rc21.py AndroidAuto.RC21-NavRoute libautoreceiver.so.1

Checks: the endpoint's vtable slot 7 is the ARM wrapper, the OEM slot is
unchanged in the library; 0x8003..0x8005 are passed to lib+0x805f4 with all
four arguments and its return value; unknown types (0x8006, 0x8007, 0x0001,
0xffff) return 0 without touching the library and produce one
"U type=.. len=.. hex=.." line with at most 96 bytes; empty, oversized and
inconsistent buffers and a null shared_ptr do not crash. Host-only.
"""
import re
import struct
import sys
import emu_base as B

ROUTE = 0x805f4
check = B.check


class Emu(B.Emu):
    def __init__(self, *a, **kw):
        super().__init__(*a, **kw)
        self.routed = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.lib_route, begin=B.LIB + ROUTE, end=B.LIB + ROUTE)

    def lib_route(self, uc, addr, size, _):
        self.routed.append(tuple(self.reg(i) for i in range(4)))
        self.ret(0x55)


def iobuf(e, at, payload, off=4, bogus=None):
    """shared_ptr<IoBuffer> at `at`: {ctrl, IoBuffer*}; IoBuffer {data, ?, start, end}."""
    data = at + 0x100
    raw = b'\xaa' * off + b'\x80\x07' + payload
    e.uc.mem_write(data, raw)
    e.uc.mem_write(at + 0x40, struct.pack('<4I', data, 0, off, off + 2 + len(payload) if bogus is None else bogus))
    e.uc.mem_write(at, struct.pack('<2I', 0, at + 0x40))
    return at


def lines(e):
    return [l.split(' ', 1)[1] for l in e.log.decode().splitlines() if not l.startswith('#')]


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()
    e = Emu(aa, lib, 'navtrace=1\nmedia=0\nphonetrace=0\n')
    check(e.site() == 0x77, 'return value passed through')
    regs = [c for c in e.calls if c[0] == 'register']
    ep = [c[2] for c in regs if c[3] == 10][0]
    vt = e.word(ep)
    mine = [e.word(vt - 8 + 4 * i) for i in range(10)]
    ov = [e.word(B.LIB + B.L_VT + 4 * i) for i in range(10)]
    check(ov[7] == B.LIB + ROUTE, 'OEM vtable slot 7 untouched in the library')
    check(mine[7] != ov[7] and mine[7] >> 20 == 2 and not mine[7] & 1, 'slot 7 = ARM RC21 wrapper')
    check(all(mine[i] == ov[i] for i in (0, 1, 2, 3, 5, 8, 9)), 'other slots copied')
    thread = [c for c in e.calls if c[0] == 'thread'][0]
    D = B.DATA

    for t in (0x8003, 0x8004, 0x8005):
        sp = iobuf(e, D, b'\x08\x01')
        r = e.call(mine[7], [ep, 10, t, sp])
        check(r == 0x55 and e.routed[-1] == (ep, 10, t, sp), f'known type {t:#x} passed through')
    check(len(e.routed) == 3, 'three library calls')

    cases = [
        (0x8006, bytes(range(10)), 10),
        (0x8007, bytes(range(200)), 200),
        (0x0001, b'', 0),
        (0xffff, b'\x01\x02', 2),
    ]
    for t, pl, n in cases:
        sp = iobuf(e, D + 0x400, pl)
        r = e.call(mine[7], [ep, 10, t, sp])
        check(r == 0, f'unknown type {t:#x} acknowledged with 0')
    sp = iobuf(e, D + 0x400, b'\x01', bogus=1)   # end < start + 2
    check(e.call(mine[7], [ep, 10, 0x8008, sp]) == 0, 'inconsistent buffer')
    check(e.call(mine[7], [ep, 10, 0x8009, 0]) == 0, 'null shared_ptr')
    check(len(e.routed) == 3, 'unknown types never reach the library')

    e.max_delays = 2
    e.call(thread[1], [thread[2]])
    u = [l for l in lines(e) if l.startswith('U ')]
    want = [
        'U type=8006 len=10 hex=' + bytes(range(10)).hex(),
        'U type=8007 len=200 hex=' + bytes(range(96)).hex(),
        'U type=1 len=0 hex=',
        'U type=ffff len=2 hex=0102',
        'U type=8008 len=0 hex=',
        'U type=8009 len=0 hex=',
    ]
    check(u == want, 'U lines:\n' + '\n'.join(u))
    L = [l for l in lines(e) if l.startswith('L ')]
    check(L == ['L type=%x len=2 hex=0801' % t for t in (0x8003, 0x8004, 0x8005)], 'RC30 L lines:\n' + '\n'.join(L))
    check(all(re.match(r'\d+\.\d{3} ', l) for l in e.log.decode().splitlines() if not l.startswith('#')), 'timestamps')
    print(f'emu_rc30: {B.checks} checks OK')


if __name__ == '__main__':
    main()

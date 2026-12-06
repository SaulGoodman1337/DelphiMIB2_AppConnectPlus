#!/usr/bin/env python3
"""RC24: the OEM blank call in the video deinit (bl 0x11d124 at 0x127040)
goes to video_blank. After a zero copy teardown (zc.state 0, step ZC_TORN)
only the window cleanup 0x11cfb8 runs and the marker is cleared; in every
other state the OEM blank 0x11d124 runs unchanged. Host-only.

Usage: emu_rc24.py AndroidAuto.RC24-FocusFix libautoreceiver.so.1
"""
import struct
import sys
import emu_base as B
check = B.check

ZC, ZC_TORN = 0x176fd8, 9
BLANK, CLEANUP, SITE = 0x11d124, 0x11cfb8, 0x127040


def syms(path):
    return {n: int(a, 16) for n, a in (l.split() for l in open(path) if l.strip())}


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = syms('aa.sym')
    w = struct.unpack_from('<I', aa, SITE - 0x100000)[0]
    off = w & 0xffffff
    off -= (off & 0x800000) << 1
    check(w >> 24 == 0xeb and SITE + 8 + off * 4 == S['video_blank'], 'bl at 0x127040 -> video_blank')
    e = B.Emu(aa, lib, 'navtrace=0\nmedia=0\nphonetrace=0\n')
    e.site()
    hits = []

    def hook(uc, addr, size, _):
        hits.append((addr, e.reg(0), e.reg(1)))
        e.ret(0)
    e.uc.hook_add(B.UC_HOOK_CODE, hook, begin=BLANK, end=BLANK)
    e.uc.hook_add(B.UC_HOOK_CODE, hook, begin=CLEANUP, end=CLEANUP)

    for state, step, want in ((0, ZC_TORN, CLEANUP), (0, 0, BLANK), (1, 0, BLANK), (-1, 3, BLANK), (1, ZC_TORN, BLANK)):
        hits.clear()
        e.uc.mem_write(ZC, struct.pack('<ii', state, step))
        e.call(S['video_blank'], [800, 480])
        check([h[0] for h in hits] == [want], f'state={state} step={step}: {hits}')
        if want == BLANK:
            check(hits[0][1:] == (800, 480), 'blank gets w, h')
        st = struct.unpack('<ii', bytes(e.uc.mem_read(ZC, 8)))
        check(st == ((0, 0) if want == CLEANUP else (state, step)), f'zc after: {st}')
    hits.clear()
    e.call(S['video_blank'], [800, 480])
    check([h[0] for h in hits] == [BLANK], 'marker is one-shot')
    print(f'emu_rc24: {B.checks} checks OK')


if __name__ == '__main__':
    main()

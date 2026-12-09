#!/usr/bin/env python3
"""RC49: /ramdisk/sdmods/aa_vis (vis.c) inside the real RC49 binary.

Usage: emu_rc49.py AndroidAuto.RC49-AA6T aa.sym
Runs six_vfocus (video focus), the z order call site, the decode call site
and the uninit call site: file content after each step, the
OEM functions still get their arguments. Host-only.
"""
import struct
import sys
import emu_rc19 as E19
from unicorn import UC_HOOK_CODE
r9 = E19.r9
OPEN, CLOSE = 0x1048c0, 0x104d64
n_ok = 0


def check(cond, what):
    global n_ok
    assert cond, 'FAILED: ' + what
    n_ok += 1


class Emu(E19.Emu):
    def __init__(self, path, files):
        super().__init__(path, files)
        self.vis, self.fdv, self.oem = [], None, []
        for a in (0x11d678, 0x11d590):
            self.uc.hook_add(UC_HOOK_CODE, self.oemf, begin=a, end=a)

    def oemf(self, uc, addr, size, user):
        self.oem.append((addr, self.reg(0)))
        self.ret(0x40 if addr == 0x11d678 else 0x41)

    def mock(self, uc, addr, size, user):
        r = self.reg
        if addr == OPEN and self.cstr(r(0)) == '/ramdisk/sdmods/aa_vis':
            assert r(1) == 0x301, hex(r(1))
            self.vis.append(b'')
            return self.ret(77)
        if addr == r9.WRITE and r(0) == 77:
            self.vis[-1] += bytes(uc.mem_read(r(1), r(2)))
            return self.ret(r(2))
        if addr == CLOSE and r(0) == 77:
            return self.ret(0)
        if addr == r9.CLOCK:
            self.clock += 1000
            uc.mem_write(r(1), struct.pack('<II', self.clock // 1000000, (self.clock % 1000000) * 1000))
            return self.ret(0)
        return super().mock(uc, addr, size, user)


def last(e):
    t = e.vis[-1].decode().split('\n')
    return t[0], t[1], int(t[2][5:]), t[3]


def main():
    path, sym = sys.argv[1], dict(l.split() for l in open(sys.argv[2]))
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'copy=2\n'})
    r9.video_obj(e)
    dec = lambda: e.site(0x1252dc, [r9.OBJ, 0, 0, 0], [r9.DATA, 64])
    tramp = r9.STOP + 0x100                                  # bl six_vfocus
    off = (int(sym['six_vfocus'], 16) - (tramp + 8)) >> 2
    e.uc.mem_write(tramp, struct.pack('<I', 0xeb000000 | off & 0xffffff))
    focus = lambda mode: e.site(tramp, [0x7000, mode, 1])
    e.clock = 12_345_678_000
    check(e.site(0x112eb0, [3]) == 0x40 and e.oem[-1] == (0x11d678, 3) and not e.vis, 'z order call passes through, no file yet')
    k = len(e.oem)
    e.site(0x112ed8, [1])
    check(e.oem[k:] == [(0x11d590, 1)] and not e.vis, 'RC49: OEM visible call is no longer hooked')
    dec()
    check(last(e)[:2] == ('vis=0', 'z=3') and last(e)[3] == '', f'video without projected focus: vis=0 {e.vis[-1]!r}')
    check(12_345_678 < last(e)[2] <= 12_345_700, f't_ms {last(e)[2]}')
    n = len(e.vis)
    focus(1)
    check(len(e.vis) == n + 1 and last(e)[:2] == ('vis=1', 'z=3'), f'focus projected while video runs: vis=1 {e.vis[-1]!r}')
    focus(1); dec(); dec()
    check(len(e.vis) == n + 1, 'same focus and further pictures do not rewrite the file')
    focus(2)
    check(last(e)[0] == 'vis=0', 'focus native: vis=0')
    dec()
    check(last(e)[0] == 'vis=0' and len(e.vis) == n + 2, 'pictures while native: stays 0, no write')
    focus(1)
    check(last(e)[0] == 'vis=1', 'projected again: vis=1')
    e.site(0x1267b0, [7])
    check(last(e)[0] == 'vis=0' and ('uninit', 7) in e.calls, 'decoder teardown: vis=0')
    n = len(e.vis)
    e.site(0x1267b0, [7])
    check(len(e.vis) == n, 'second teardown writes nothing')
    dec()
    check(last(e)[0] == 'vis=1', 'video back while focus is still projected: vis=1')
    focus(3)
    check(last(e)[0] == 'vis=0', 'any other focus mode: vis=0')
    e2 = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'copy=2\n'})
    r9.video_obj(e2)
    e2.site(tramp, [0, 0, 0]) if False else None
    e2.uc.mem_write(tramp, struct.pack('<I', 0xeb000000 | off & 0xffffff))
    e2.site(tramp, [0x7000, 1, 1])
    check(last(e2)[0] == 'vis=0', 'projected focus before the first picture: vis=0')
    e2.site(0x1252dc, [r9.OBJ, 0, 0, 0], [r9.DATA, 64])
    check(last(e2)[0] == 'vis=1', 'first picture: vis=1')
    check(all(v.endswith(b'\n') and v.count(b'\n') == 3 and len(v) < 64 for v in e.vis + e2.vis), 'every write is one complete record')
    print(f'emu_rc49: {n_ok} checks OK')


if __name__ == '__main__':
    main()

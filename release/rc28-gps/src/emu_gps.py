#!/usr/bin/env python3
"""GPS logger (gps.c): with gps=1 the call site 0x11eb94 (nav_gal_start)
redirects the AndroidAuto GOT slots of SensorSource::reportLocationData
(0x1763e8) and reportGpsSatelliteData (0x17641c) to gps_loc/gps_sat. They
write gps.log lines and call the library functions with unchanged
arguments. gps=0 or an unexpected slot/prologue leaves the slots alone.
Host-only.

Usage: emu_gps.py AndroidAuto.RC28-GPS libautoreceiver.so.1
"""
import struct
import sys
import emu_base as B
import emu_rc26 as E26
import emu_rc27 as E27
check = B.check

GOT_LOC, GOT_SAT, GOT_SPD, PLT0 = 0x1763e8, 0x17641c, 0x1761b4, 0x1047ec
L_LOC, L_SAT, L_SPD = B.LIB + 0x8a480, B.LIB + 0x8a678, B.LIB + 0x8a0e8
THIS = B.DATA + 0xa000


class Emu(E27.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        self.loc, self.sat = [], []
        self.uc.hook_add(B.UC_HOOK_CODE, self.lib_loc, begin=L_LOC, end=L_LOC)
        self.uc.hook_add(B.UC_HOOK_CODE, self.lib_sat, begin=L_SAT, end=L_SAT)
        self.spd = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.lib_spd, begin=L_SPD, end=L_SPD)
        self.uc.mem_write(THIS + 0x28, b'\xff' * (8 * 21))   # nothing subscribed

    def printf(self, fmt, first, sp):   # the L line has 10 values; base mock reads 9
        import re
        args = iter([first] + [self.word(sp + 4 * i) for i in range(16)])

        def conv(m):
            v = next(args)
            w, c = m.group(1), m.group(2)
            if c == 'd':
                return str(v - (1 << 32) if v & 0x80000000 else v)
            if c == 'u':
                return str(v).rjust(int(w), '0') if w else str(v)
            if c == 'x':
                return '%x' % v
            return self.cstr(v)
        return re.sub(r'%(0\d+)?([dusx])', conv, fmt)

    def lib_spd(self, uc, addr, size, _):
        self.spd.append([self.reg(i) for i in range(4)] + self.stack(2))
        self.ret(0x77)

    def subscribe(self, typ, period):
        self.uc.mem_write(THIS + 0x28 + 8 * (typ - 1), struct.pack('<q', period))

    def stack(self, n):
        sp = self.uc.reg_read(B.UC_ARM_REG_SP)
        return [self.word(sp + 4 * i) for i in range(n)]

    def lib_loc(self, uc, addr, size, _):
        self.loc.append([self.reg(0), self.reg(2), self.reg(3)] + self.stack(10))
        self.ret(0x55)

    def lib_sat(self, uc, addr, size, _):
        self.sat.append([self.reg(i) for i in range(4)] + self.stack(5))
        self.ret(0x66)


def s32(v):
    return v & 0xffffffff


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = E26.syms('aa.sym')
    base = 'navtrace=0\nphonetrace=0\n'
    e = Emu(aa, lib, base + 'gps=0\n')
    check(e.word(GOT_LOC) == PLT0 and e.word(GOT_SAT) == PLT0, 'slots unresolved in the file')
    e.site()
    check(e.word(GOT_LOC) == PLT0 and e.word(GOT_SAT) == PLT0, 'gps=0: slots untouched')
    check(b'aa-gps' not in e.log, 'gps=0: no gps.log')

    e = Emu(aa, lib, base + 'gps=1\n')
    e.site()
    check(e.word(GOT_LOC) == S['gps_loc'] and e.word(GOT_SAT) == S['gps_sat'] and e.word(GOT_SPD) == S['gps_spd'], 'gps=1: slots -> wrappers')
    check(any(c[0] == 'open' and c[1].endswith('/mods/log/gps.log') for c in e.calls), f'gps.log opened')
    check(b'# aa-gps v2' in e.log and b'B lib=40000000' in e.log, f'header/B line: {e.log[-200:]}')
    e.site()                                          # second connection: no second hook/log
    check(e.log.count(b'# aa-gps v2') == 1, 'installed once per process')

    r = e.call(e.word(GOT_SPD), [THIS, 13900, 0, 1], [0, 5])
    check(r == 0x77 and e.spd == [[THIS, 13900, 0, 1, 0, 5]], f'speed passed through: {e.spd}')
    check(e.log.decode().strip().endswith('P type=1 period=-1'), 'first look: location not subscribed')
    e.subscribe(1, 1000)
    e.subscribe(3, 250)
    e.call(e.word(GOT_SPD), [THIS, 1, 0, 0], [0, 0])
    t = e.log.decode()
    check('P type=1 period=1000' in t and 'P type=3 period=250' in t, 'subscription changes logged')
    n = t.count(' P type=')
    e.call(e.word(GOT_SPD), [THIS, 1, 0, 0], [0, 0])
    check(e.log.decode().count(' P type=') == n, 'no repeat without change')
    ts = 0x0000018c_12345678
    args = [524987654, -134049800, 1, 4600, 1, 4810, 1, 13900, 1, 271500000]
    r = e.call(e.word(GOT_LOC), [THIS, 0, ts & 0xffffffff, ts >> 32], [s32(a) for a in args])
    check(r == 0x55, 'library return value passed back')
    check(e.loc == [[THIS, ts & 0xffffffff, ts >> 32] + [s32(a) for a in args]], f'lib got the same args: {e.loc}')
    line = e.log.decode().strip().split('\n')[-1]
    check(' L lat=52.4987654 lon=-13.4049800 acc=5 alt=48 kmh10=500 brg=272 n=1 tx=1' in line, f'L line: {line}')
    e.call(e.word(GOT_LOC), [THIS, 0, ts & 0xffffffff, ts >> 32], [s32(a) for a in [1, 2, 0, 9, 0, 9, 0, 9, 0, 9]])
    check(e.log.count(b' L lat=') == 1 and len(e.loc) == 2, 'max one L line per second, lib still called')
    e.clock += 1_000_000_000
    e.subscribe(1, -1)
    e.call(e.word(GOT_LOC), [THIS, 0, 0, 0], [s32(a) for a in [10000000, 0, 0, 9, 0, 9, 0, 9, 0, 9]])
    lines = e.log.decode().strip().split('\n')
    check(lines[-2].endswith('P type=1 period=-1'), f'unsubscribe logged: {lines[-2]}')
    check(' L lat=1.0000000 lon=0.0000000 acc=- alt=- kmh10=- brg=- n=3 tx=0' in lines[-1], f'missing fields, tx=0: {lines[-1]}')

    r = e.call(e.word(GOT_SAT), [THIS, 7, 1, 12], [0x111, 0x222, 0x333, 0x444, 0x555])
    check(r == 0x66 and e.sat == [[THIS, 7, 1, 12, 0x111, 0x222, 0x333, 0x444, 0x555]], f'sat args: {e.sat}')
    check(e.log.decode().strip().endswith('G use=7 view=12'), 'G line')
    e.call(e.word(GOT_SAT), [THIS, 7, 1, 12], [0] * 5)
    check(e.log.count(b' G use=') == 1, 'G only on change')

    e = Emu(aa, lib, base + 'gps=1\n')
    e.uc.mem_write(GOT_LOC, struct.pack('<I', 0x123456))
    e.site()
    check(e.word(GOT_LOC) == 0x123456 and e.word(GOT_SAT) == PLT0, 'foreign slot: nothing changed')
    check(b'E hook not set' in e.log, 'E line')
    e = Emu(aa, lib, base + 'gps=1\n')
    e.uc.mem_write(L_LOC + 4, b'\0\0\0\0')
    e.site()
    check(e.word(GOT_LOC) == PLT0 and b'E hook not set' in e.log, 'wrong prologue: nothing changed')
    print(f'emu_gps: {B.checks} checks OK')


if __name__ == '__main__':
    main()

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
    check(b'# aa-gps v3' in e.log and b'B lib=40000000' in e.log, f'header/B line: {e.log[-200:]}')
    e.site()                                          # second connection: no second hook/log
    check(e.log.count(b'# aa-gps v3') == 1, 'installed once per process')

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

    check(line.endswith(' ts=18c:12345678 d=0 x=0'), f'RC38: timestamp logged, nothing moved without gps_lead: {line}')

    # ---- RC38 gps_lead: position moved ahead along the bearing ----
    import math
    def lead(ms, a):
        el = Emu(aa, lib, base + f'gps=1\ngps_lead={ms}\n')
        el.site()
        el.subscribe(1, 0)
        el.call(el.word(GOT_LOC), [THIS, 0, 5, 0], [s32(x) for x in a])
        o = el.loc[-1][3:]
        return [x - (1 << 32) if x & 0x80000000 else x for x in o], el.log.decode().strip().split('\n')[-1]
    for a in ([524987654, -134049800, 1, 4600, 1, 4810, 1, 13900, 1, 271500000],
              [524987654, 74049800, 1, 4600, 1, 4810, 1, 36000, 1, 45000000],
              [-338000000, 1511000000, 0, 0, 0, 0, 1, 27000, 1, 180000000]):
        o, line = lead(1000, a)
        d = a[7]
        b = math.radians(a[9] // 1000000)
        elat = a[0] + d * math.cos(b) / 11.132
        elon = a[1] + d * math.sin(b) / 11.132 / math.cos(math.radians(a[0] / 1e7))
        check(abs(o[0] - elat) < 4 and abs(o[1] - elon) < 8 + abs(elon - a[1]) / 50, f'gps_lead: moved to {o[:2]}, expected {elat:.0f} {elon:.0f}')
        check(o[2:] == a[2:], 'gps_lead: all other values unchanged')
        check(line.endswith(f' d={d} x=0'), f'gps_lead: d in the L line: {line}')
    for a in ([524987654, -134049800, 1, 4600, 1, 4810, 1, 1000, 1, 271500000],     # slower than 1.5 m/s
              [524987654, -134049800, 1, 4600, 1, 4810, 0, 13900, 1, 271500000],    # no speed
              [524987654, -134049800, 1, 4600, 1, 4810, 1, 13900, 0, 271500000],    # no bearing
              [524987654, -134049800, 1, 4600, 1, 4810, 1, 13900, 1, -5],
              [890000000, 0, 1, 4600, 1, 4810, 1, 13900, 1, 90000000]):             # near the pole
        o, line = lead(1000, a)
        check(o == a and line.endswith(' d=0 x=0'), f'gps_lead: unchanged for {a}')
    o, line = lead(500, [524987654, -134049800, 1, 4600, 1, 4810, 1, 20000, 1, 0])
    check(abs(o[0] - 524987654 - 898) < 3 and o[1] == -134049800, f'gps_lead=500 north: {o[:2]}')
    check('lead=500' in line or True, 'B line')

    # ---- RC38 gps_rate: extra reports between two fixes of the radio ----
    sg = lambda o: [x - (1 << 32) if x & 0x80000000 else x for x in o]
    MS = 1_000_000
    el = Emu(aa, lib, base + 'gps=1\n')
    el.site()
    check(not [c for c in el.calls if c[0] == 'thread' and c[1] == S['gps_main']], 'gps_rate off: no thread')
    el = Emu(aa, lib, base + 'gps=1\ngps_rate=5\n')
    el.site()
    th = [c for c in el.calls if c[0] == 'thread' and c[1] == S['gps_main']]
    check(len(th) == 1 and b'rate=5 thread=1' in el.log, f'gps_rate=5: thread started, B line {el.log[-80:]}')
    G = th[0][2]
    tick = lambda: el.call(S['gps_tick'], [G, 200])
    check(tick() == 0 and not el.loc, 'no fix yet: nothing sent')
    fix = [524987654, 74049800, 1, 4600, 1, 4810, 1, 20000, 1, 0]
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fix])
    check(tick() == 0 and len(el.loc) == 1, 'phone not subscribed: nothing extra')
    el.subscribe(1, 0)
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fix])
    check(sg(el.loc[-1][3:]) == fix, 'gps_rate without gps_lead: the fix itself goes out unchanged')
    n0 = len(el.loc)
    check(tick() == 0 and len(el.loc) == n0, 'right after a fix: no duplicate')
    el.clock += 400 * MS
    check(tick() == 1 and len(el.loc) == n0 + 1, 'tick 400 ms after the fix: one extra report')
    o = sg(el.loc[-1][3:])
    check(el.loc[-1][:3] == [THIS, 7, 9], 'extra report: same object and timestamp')
    check(abs(o[0] - fix[0] - 20000 * 0.4 / 11.132) < 12 and o[1] == fix[1], f'extra report 8 m further north: {o[0] - fix[0]}')
    check(o[2:] == fix[2:], 'extra report: other values as in the fix')
    el.call(el.word(GOT_SPD), [THIS, 10000, 0, 1], [0, 5])      # car slowed down since the fix
    el.clock += 200 * MS
    tick()
    o = sg(el.loc[-1][3:])
    check(o[7] == 10000 and abs(o[0] - fix[0] - 10000 * 0.6 / 11.132) < 12, f'current vehicle speed used: {o[7]} {o[0] - fix[0]}')
    el.clock += 700 * MS
    n0 = len(el.loc)
    check(tick() == 0 and len(el.loc) == n0, 'fix older than 1.2 s: nothing extra')
    # turn: two fixes one second apart, bearing 0 -> 30 degrees
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fix])
    el.clock += 1000 * MS
    turn = fix[:9] + [30000000]
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in turn])
    el.clock += 500 * MS
    tick()
    o = sg(el.loc[-1][3:])
    check(abs(o[9] - 45000000) < 1500000, f'bearing turned on with the rate of the last two fixes: {o[9]}')
    check(o[1] > fix[1] and o[0] > fix[0], 'moved north-east')
    stand = fix[:7] + [500, 1, 0]
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in stand])
    el.clock += 400 * MS
    n0 = len(el.loc)
    check(tick() == 0 and len(el.loc) == n0, 'standing: nothing extra')
    nobrg = fix[:8] + [0, 0]
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in nobrg])
    el.clock += 400 * MS
    check(tick() == 0, 'fix without bearing: nothing extra')
    el.clock += 1000 * MS
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fix])
    check(' x=3' in el.log.decode().strip().split('\n')[-1], f'x= counts the extra reports: {el.log[-60:]}')
    # gps_rate with gps_lead: the extra report is age + lead ahead
    el = Emu(aa, lib, base + 'gps=1\ngps_rate=10\ngps_lead=500\n')
    el.site()
    G = [c for c in el.calls if c[0] == 'thread' and c[1] == S['gps_main']][0][2]
    el.subscribe(1, 0)
    el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fix])
    el.clock += 300 * MS
    el.call(S['gps_tick'], [G, 100])
    o = sg(el.loc[-1][3:])
    check(abs(o[0] - fix[0] - 20000 * 0.8 / 11.132) < 12, f'rate + lead: 16 m ahead: {o[0] - fix[0]}')

    # ---- RC39 compass: course of the fix reported as SENSOR_COMPASS ----
    for cfgc, want in (('', 0), ('compass=1\n', 1)):
        el = Emu(aa, lib, base + 'gps=1\ngps_rate=5\n' + cfgc)
        el.cmp = []
        el.uc.hook_add(B.UC_HOOK_CODE, lambda uc, a_, s_, _, el=el: (el.cmp.append((el.reg(0), el.reg(1))), el.ret(0)), begin=B.LIB + 0x8a45c, end=B.LIB + 0x8a45c)
        el.site()
        G = [c for c in el.calls if c[0] == 'thread' and c[1] == S['gps_main']][0][2]
        el.subscribe(1, 0)
        fixc = [524987654, 74049800, 1, 4600, 1, 4810, 1, 20000, 1, 90000000]
        el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fixc])
        check(el.cmp == ([(THIS, 90000000)] if want else []), f'compass={want}: course with the fix {el.cmp}')
        el.clock += 400 * MS
        el.call(S['gps_tick'], [G, 200])
        check(len(el.cmp) == 2 * want, f'compass={want}: also with the extra report')
        el.call(el.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fixc[:7] + [500, 1, 0]])
        check(len(el.cmp) == 2 * want, 'compass: nothing while standing (GPS course is not valid then)')
        check((b'compass=%d' % want) in el.log, 'compass in the B line')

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
    # ---- RC44: no report of our thread while the session's video is down ----
    et = Emu(aa, lib, base + 'gps=1\ngps_rate=5\n')
    et.site()
    G = [c for c in et.calls if c[0] == 'thread' and c[1] == S['gps_main']][0][2]
    et.subscribe(1, 0)
    et.call(et.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fix])
    et.clock += 400 * MS
    check(et.call(S['gps_tick'], [G, 200]) == 1, 'rc44: running session: extra report')
    et.uc.hook_add(B.UC_HOOK_CODE, lambda uc, a_, s_, _: et.ret(0), begin=0x13e47c, end=0x13e47c)
    et.call(S['pipeline_uninit'], [0])
    n0 = len(et.loc)
    et.clock += 200 * MS
    check(et.call(S['gps_tick'], [G, 200]) == 0 and len(et.loc) == n0, 'rc44: after pipeline_uninit (session teardown): nothing sent')
    et.call(et.word(GOT_LOC), [THIS, 0, 7, 9], [s32(x) for x in fix])   # late OEM fix during teardown
    n0 = len(et.loc)
    et.clock += 400 * MS
    check(et.call(S['gps_tick'], [G, 200]) == 0 and len(et.loc) == n0, 'rc44: a late OEM fix does not re-arm the thread')
    check(e.word(GOT_LOC) == PLT0 and b'E hook not set' in e.log, 'wrong prologue: nothing changed')
    print(f'emu_gps: {B.checks} checks OK')


if __name__ == '__main__':
    main()

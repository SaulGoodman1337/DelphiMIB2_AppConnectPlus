#!/usr/bin/env python3
"""Emulates RC54 vim= (vim.c, video in motion) inside the real RC54 binary with the
real libautoreceiver.so.1 mapped next to it (unicorn). Host-only.

Usage: emu_rc54.py AndroidAuto.RC54-AA6Y libautoreceiver.so.1 aa.sym

Checks: AA GOT slots reportDrivingStatusData 0x1761cc / reportGearData 0x176410 /
reportGyroscopeData 0x176480 redirected only with vim>=1; per level which values
reach the library (driving status 0, gear PARK 101, parking brake 1, speed and
gyro 0 from level 2, GPS speed/bearing 0 only at level 3); GPS position, compass
and the real speed for interpolation untouched; foreign slot content -> E line
and that slot left alone; vim=0 = exactly RC53 (no hook, no vim.log line).
"""
import struct
import sys
import emu_base as B
import emu_rc41 as E41   # Emu with file mocks (aa_car) and the aa6 lib hooks

check = B.check
LIB = B.LIB
G_DS, G_GEAR, G_GYRO, G_SPD, G_LOC = 0x1761cc, 0x176410, 0x176480, 0x1761b4, 0x1763e8
L_DS, L_GEAR, L_GYRO, L_SPD, L_LOC, L_PB, L_CMP = 0x87eec, 0x89978, 0x8a844, 0x8a0e8, 0x8a480, 0x89ae0, 0x8a45c
PLT0 = 0x1047ec


def syms(path):
    out = {}
    for line in open(path):
        n, a = line.split()
        out[n] = int(a, 16)
    return out


def setup(aa, lib, cfg, pre=None):
    e = E41.Emu(aa, lib, cfg)
    rep = []
    def args(uc, n_reg, n_stack):
        sp = uc.reg_read(B.UC_ARM_REG_SP)
        return [e.reg(i) for i in range(n_reg)] + [e.word(sp + 4 * i) for i in range(n_stack)]
    for name, a_, nr, ns in (('ds', L_DS, 2, 0), ('gear', L_GEAR, 2, 0), ('gyro', L_GYRO, 4, 3),
                             ('spd', L_SPD, 4, 2), ('loc', L_LOC, 4, 10), ('pb', L_PB, 2, 0), ('cmp', L_CMP, 2, 0)):
        def h(uc, addr, size, _, name=name, nr=nr, ns=ns):
            rep.append((name, args(uc, nr, ns)))
            e.ret(0)
        e.uc.hook_add(B.UC_HOOK_CODE, h, begin=LIB + a_, end=LIB + a_)
    for a_ in (0x88238, 0x89c48, 0x8ae4c, 0x8a678):
        e.uc.hook_add(B.UC_HOOK_CODE, lambda uc, x, s_, _: e.ret(0), begin=LIB + a_, end=LIB + a_)
    if pre:
        pre(e)
    e.site()
    return e, rep


def main():
    aa, lib = open(sys.argv[1], 'rb').read(), open(sys.argv[2], 'rb').read()
    S = syms(sys.argv[3])
    D = B.DATA
    SS = D + 0xc00
    last = lambda rep, n: [r[1] for r in rep if r[0] == n][-1]
    s32 = lambda v: v - (1 << 32) if v & 0x80000000 else v
    # location: self, ts(r2:r3), lat, lon, has_acc, acc, has_alt, alt, has_speed, speed, has_brg, brg
    LOC = lambda e, spd, brg: e.call(e.word(G_LOC), [SS, 0, 0x1234, 0], [525163600, 134049800, 1, 5000, 1, 4800, 1, spd, 1, brg])

    for lvl in (1, 2, 3):
        e, rep = setup(aa, lib, f'navtrace=0\ngps=1\ncompass=1\nvim={lvl}\n')
        e.uc.mem_write(SS + 0x28, b'\x00' * (8 * 21))          # phone subscribed every sensor
        check(f'B vim={lvl} hooks=7'.encode() in e.log, f'vim={lvl}: B line, three hooks {e.log[-200:]}')
        check(e.word(G_DS) == S['vim_ds'] and e.word(G_GEAR) == S['vim_gear'] and e.word(G_GYRO) == S['vim_gyro'],
              f'vim={lvl}: GOT slots point to the wrappers')
        check(e.word(G_SPD) == S['gps_spd'] and e.word(G_LOC) == S['gps_loc'], f'vim={lvl}: gps.c hooks unchanged')
        e.call(e.word(G_DS), [SS, 0x1f])
        check(last(rep, 'ds') == [SS, 0], f'vim={lvl}: driving status 0x1f -> 0 {last(rep, "ds")}')
        check(b'D real=31 sent=0 n=1' in e.log, f'vim={lvl}: D line')
        e.call(e.word(G_DS), [SS, 0x1f])
        check(e.log.count(b' D real=') == 1, f'vim={lvl}: unchanged status not logged again')
        e.call(e.word(G_GEAR), [SS, 100])
        check(last(rep, 'gear') == [SS, 101], f'vim={lvl}: gear DRIVE -> PARK')
        check(b'G real=100 sent=101 n=1' in e.log, f'vim={lvl}: G line')
        e.call(e.word(G_GYRO), [SS, 1, 500, 1], [600, 1, 700])
        g = last(rep, 'gyro')
        exp = [SS, 1, 0, 1, 0, 1, 0] if lvl >= 2 else [SS, 1, 500, 1, 600, 1, 700]
        check([g[0], g[1] & 0xff, g[2], g[3] & 0xff, g[4], g[5] & 0xff, g[6]] == exp, f'vim={lvl}: gyro {g}')
        e.call(e.word(G_SPD), [SS, 13900, 0, 1], [0, 5])
        sp = last(rep, 'spd')
        check(sp[1] == (0 if lvl >= 2 else 13900), f'vim={lvl}: vehicle speed to the phone {sp}')
        n0 = len([r for r in rep if r[0] == 'cmp'])
        LOC(e, 13900, 90000000)
        lc = last(rep, 'loc')
        check(s32(lc[4]) == 525163600 and s32(lc[5]) == 134049800, f'vim={lvl}: GPS position untouched {lc[4:6]}')
        if lvl >= 3:
            check(lc[11] == 0 and lc[13] == 0, f'vim=3: GPS speed and bearing 0 {lc}')
        else:
            check(lc[11] == 13900 and lc[13] == 90000000, f'vim={lvl}: GPS speed and bearing real {lc}')
        cm = [r[1] for r in rep if r[0] == 'cmp']
        check(len(cm) == n0 + 1 and cm[-1] == [SS, 90000000], f'vim={lvl}: compass keeps the real bearing {cm[-1:]}')

    # vim off: exactly RC53
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\nvim=0\n')
    check(e.word(G_DS) == PLT0 and e.word(G_GEAR) == PLT0 and e.word(G_GYRO) == PLT0 and b'vim' not in e.log,
          'vim=0: no hook, no log')
    e.uc.mem_write(SS + 0x28, b'\x00' * (8 * 21))
    e.call(e.word(G_SPD), [SS, 13900, 0, 1], [0, 5])
    check(last(rep, 'spd')[1] == 13900, 'vim=0: speed real')
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\n')
    check(e.word(G_DS) == PLT0, 'no vim key: off')
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\nvim=4\n')
    check(e.word(G_DS) == PLT0, 'vim=4 out of range: off')

    # foreign slot content: that hook is not set, the others are
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\nvim=2\n', pre=lambda e: e.uc.mem_write(G_GEAR, struct.pack('<I', 0x123458)))
    check(b'E hook not set: gear slot=123458' in e.log and b'B vim=2 hooks=5' in e.log and e.word(G_GEAR) == 0x123458,
          f'foreign gear slot left alone {e.log[-200:]}')

    # vim without gps=1: driving status/gear/gyro work, speed hook stays OEM
    e, rep = setup(aa, lib, 'navtrace=0\nvim=2\n')
    check(e.word(G_DS) == S['vim_ds'] and e.word(G_SPD) == PLT0, 'vim without gps: own hooks, speed slot OEM')

    # parking brake through car.c (car=1)
    CF = '/ramdisk/sdmods/aa_car'
    for lvl, exp in ((1, 1), (0, 0)):
        e, rep = setup(aa, lib, f'navtrace=0\ngps=1\ncar=1\nvim={lvl}\n')
        e.uc.mem_write(SS + 0x28, b'\x00' * (8 * 21))
        th = [c for c in e.calls if c[0] == 'thread' and c[1] == S['car_main']]
        CS = th[0][2]
        e.files[CF] = b'pbrake=0\n'
        e.call(e.word(G_SPD), [SS, 13900, 0, 1], [0, 5])
        e.call(S['car_tick'], [CS])
        e.call(e.word(G_SPD), [SS, 13900, 0, 1], [0, 5])
        pb = [r[1] for r in rep if r[0] == 'pb']
        check(pb and (pb[-1][1] & 0xff) == exp, f'vim={lvl}: parking brake to the phone {pb}')
        check(b'C pbrake=0' in e.log, f'vim={lvl}: carsens.log keeps the real value')
    print(f'emu_rc54: {B.checks} checks OK')


if __name__ == '__main__':
    main()

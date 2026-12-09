#!/usr/bin/env python3
"""RC60 tlat=1 (tlat.c) inside the real RC60 binary (unicorn, host-only).

Usage: emu_rc60.py AndroidAuto.RC60-AA7E aa.sym

The touch side runs through six_touch (the AA GOT hook of
InputSource::reportTouch) with a minimal six state whose real reportTouch is a
"bx lr"; the video side through the decode call site 0x1252dc
(pipeline_decode) as in emu_rc50. Checks: T line per DOWN/UP/POINTER and only
for the first MOVE after DOWN (mv counts the rest), V line only for the first
picture after a T with rt = time since T and gap = time since the picture
before, no V without T, a T older than 1 s gives no V but counts as miss,
S summary after 10 s (n, sum, max, miss), reportTouch still called with the
unchanged arguments, tlat=0 writes nothing and allocates no state.
"""
import re
import struct
import sys
import emu_rc50 as E50
from unicorn import UC_HOOK_CODE
from unicorn.arm_const import UC_ARM_REG_CPSR, UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_R0

r9 = E50.r9
check = E50.check
SELF = 0x104d94                     # pthread_self PLT (crash.c CR_PTHREAD_SELF)
CFG_SIX, CFG_TLAT = 0x6f4, 0x6c4    # struct cfg offsets (cfg.c, RC60)
FAKE = r9.DATA + 0x4000             # minimal six_state + ids/xs/ys + bx lr
BXLR = 0xe12fff1e


class Emu(E50.Emu):
    def __init__(self, path, files):
        super().__init__(path, files)
        self.reported = []

    def mock(self, uc, addr, size, user):
        if addr == SELF:
            return self.ret(0x2a)
        return super().mock(uc, addr, size, user)


def syms(path):
    out = {}
    for line in open(path).read().split('\n'):
        if line.strip():
            n, a = line.split()
            out[n] = int(a, 16)
    return out


def setup(e, S):
    cs = S['cfg_state']
    st = bytearray(0x400)
    struct.pack_into('<4I', st, 0, 9, 0, 0, FAKE + 0x3f0)    # fd = log fd of the mock, sec0, lib, touch -> bx lr
    e.uc.mem_write(FAKE, bytes(st))
    e.uc.mem_write(FAKE + 0x3f0, struct.pack('<I', BXLR))
    e.uc.hook_add(UC_HOOK_CODE,
                  lambda uc, a, s, u: e.reported.append(tuple(e.reg(i) for i in range(4))),
                  begin=FAKE + 0x3f0, end=FAKE + 0x3f0)
    e.uc.mem_write(cs + CFG_SIX, struct.pack('<I', FAKE))
    X, Y, I = r9.DATA + 0x5000, r9.DATA + 0x5040, r9.DATA + 0x5080
    e.uc.mem_write(X, struct.pack('<2I', 400, 410))
    e.uc.mem_write(Y, struct.pack('<2I', 200, 210))
    e.uc.mem_write(I, struct.pack('<2I', 0, 1))
    return I, X, Y


def touch(e, S, P, act, at, n=1):
    I, X, Y = P
    e.clock = at
    uc = e.uc
    uc.reg_write(UC_ARM_REG_CPSR, 0x10)
    sp = r9.base.STACK - 0x100
    uc.mem_write(sp, b''.join(struct.pack('<I', v) for v in (n, I, X, Y, act, 0)))
    uc.reg_write(UC_ARM_REG_SP, sp)
    for i, v in enumerate((0x6000, 0, 0x1234, 0)):
        uc.reg_write(r9.base.R[i], v)
    uc.reg_write(UC_ARM_REG_LR, r9.STOP)
    uc.emu_start(S['six_touch'], r9.STOP, count=2_000_000)
    return uc.reg_read(UC_ARM_REG_R0)


def frame(e, at, n=64):
    return E50.put(e, 0x5_0000_0000 + at, at, b'v', n)


def tl(e):
    return [l for l in e.log.decode('latin-1').splitlines() if re.match(r'^[TVS] ', l)]


def main():
    path, S = sys.argv[1], syms(sys.argv[2])
    cs = S['cfg_state']
    A = 20_000_000
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'tlat=1\n'})
    r9.video_obj(e)
    frame(e, A)                                       # config loaded by the first picture
    check(not tl(e), 'no line without a touch')
    P = setup(e, S)
    check(struct.unpack('<I', e.uc.mem_read(cs + CFG_TLAT, 4))[0] == 0, 'no state before the first touch')
    touch(e, S, P, 0, A + 100_000)                    # DOWN
    check(struct.unpack('<I', e.uc.mem_read(cs + CFG_TLAT, 4))[0] != 0, 'state allocated on the first touch')
    check(len(e.reported) == 1 and e.reported[0][0] == 0x6000, 'real reportTouch called %r' % e.reported)
    touch(e, S, P, 2, A + 110_000)                    # first MOVE
    touch(e, S, P, 2, A + 120_000)                    # counted only
    touch(e, S, P, 2, A + 130_000)
    check(len(e.reported) == 4, 'every MOVE still reaches reportTouch')
    frame(e, A + 145_000)                             # first picture after the last T (MOVE at 110 ms)
    frame(e, A + 160_000)                             # no V
    touch(e, S, P, 1, A + 200_000)                    # UP, mv=3
    frame(e, A + 260_000)
    L = tl(e)
    check(L[0] == 'T %u a=0 n=1 x=400 y=200 mv=0 tid=42' % (A + 100_000), 'DOWN line %r' % L[:1])
    check(L[1] == 'T %u a=2 n=1 x=400 y=200 mv=0 tid=42' % (A + 110_000), 'first MOVE line %r' % L[1:2])
    check(L[2] == 'V %u rt=35000 gap=0 len=64' % (A + 145_000), 'V after MOVE: rt 35 ms, gap 0 = no picture seen since the state exists %r' % L[2:3])
    check(L[3] == 'T %u a=1 n=1 x=400 y=200 mv=3 tid=42' % (A + 200_000), 'UP line counts all MOVEs since DOWN %r' % L[3:4])
    check(L[4] == 'V %u rt=60000 gap=100000 len=64' % (A + 260_000), 'V after UP %r' % L[4:5])
    check(len(L) == 5, 'exactly one V per T %r' % L)
    # T without answer within 1 s -> miss, no V
    touch(e, S, P, 0, A + 1_000_000)
    frame(e, A + 2_500_000)
    check(not any(l.startswith('V %u' % (A + 2_500_000)) for l in tl(e)), 'picture 1.5 s after T: no V')
    # POINTER_DOWN (5) and a second touch in a row: the first T is replaced
    touch(e, S, P, 5, A + 3_000_000, n=2)
    touch(e, S, P, 1, A + 3_010_000)
    frame(e, A + 3_050_000)
    L = tl(e)
    check(L[-3].startswith('T %u a=5 n=2 x=400 y=200' % (A + 3_000_000)), 'POINTER_DOWN line %r' % L[-3:])
    check(L[-1] == 'V %u rt=40000 gap=550000 len=64' % (A + 3_050_000), 'V measured from the newest T %r' % L[-1])
    # S line after 10 s from the first V (window start at A + 145 ms)
    touch(e, S, P, 0, A + 10_200_000)
    frame(e, A + 10_220_000)
    s = [l for l in tl(e) if l.startswith('S ')]
    check(s == ['S %u n=4 sum=155000 max=60000 miss=1' % (A + 10_220_000)], 'S line %r' % s)
    # tlat=0: nothing
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'tlat=0\n'})
    r9.video_obj(e)
    frame(e, A)
    P = setup(e, S)
    touch(e, S, P, 0, A + 100_000)
    frame(e, A + 150_000)
    check(not tl(e) and len(e.reported) == 1, 'tlat=0: no lines, reportTouch still called')
    check(struct.unpack('<I', e.uc.mem_read(cs + CFG_TLAT, 4))[0] == 0, 'tlat=0: no state')
    print('emu_rc60: %d checks OK' % E50.n_ok)


if __name__ == '__main__':
    main()

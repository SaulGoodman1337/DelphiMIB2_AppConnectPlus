#!/usr/bin/env python3
"""RC50: playout buffer (pace.c) inside the real RC50 binary.

Usage: emu_rc50.py AndroidAuto.RC50-AA6U
The receive thread (decode call site) and the pace thread run as two contexts
of one emulator: the pace thread runs when the test calls run() or when the
receive thread waits in delay() for it (queue full, teardown). Checks: a
burst leaves the queue evenly spaced at timestamp + base + pace, late
pictures are shown at once, flush/uninit discard the queue and leave no
packet in the decoder, oversized packets and pace=0 take the direct path,
P lines in jitter.log. Host-only.
"""
import re
import struct
import sys
import emu_rc19 as E19
from unicorn.arm_const import UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_PC, UC_ARM_REG_R0, UC_ARM_REG_CPSR
r9 = E19.r9
base = r9.base
n_ok = 0
CSTACK = 0x3f00000


def check(cond, what):
    global n_ok
    assert cond, 'FAILED: ' + what
    n_ok += 1


class Emu(E19.Emu):
    def __init__(self, path, files):
        super().__init__(path, files)
        self.uc.mem_map(CSTACK - 0x10000, 0x10000)
        self.arena = 0x3000000                                 # operator new: room for the 3 MB queue
        self.uc.mem_map(self.arena, 0x800000)
        self.mode, self.saved, self.pt, self.shown, self.psem = 'main', None, None, [], None

    def mock(self, uc, addr, size, user):
        r = self.reg
        if addr == r9.CLOCK:
            uc.mem_write(r(1), struct.pack('<II', self.clock // 1000000, (self.clock % 1000000) * 1000))
            return self.ret(0)
        if addr == r9.PTHREAD and r(3) >= 0x3000000:          # pace thread: fn, arg = state
            self.pt = (r(2), r(3))
            uc.mem_write(r(0), struct.pack('<I', 5))
            return self.ret(0)
        if addr == r9.SEM_INIT and r(0) >= 0x3000000:
            self.psem = r(0)
        if addr == r9.SEM_WAIT and r(0) == self.psem and self.sem.get(r(0), 0) == 0:
            assert self.mode == 'cons', 'receive thread waits on the pace semaphore'
            self.mode = 'main'
            if self.saved is None:
                return uc.emu_stop()
            uc.context_restore(self.saved)                     # back into delay() of the receive thread
            self.saved = None
            return self.ret(0)
        if addr == r9.DELAY:
            self.clock += r(0) * 1000
            if self.mode == 'main' and self.pt and self.sem.get(self.psem, 0) > 0:
                self.saved = uc.context_save()
                self.enter()
                return
            if self.mode == 'main':
                self.spins = getattr(self, 'spins', 0) + 1
                assert self.spins < 500, 'receive thread spins in delay()'
            return self.ret(0)
        return super().mock(uc, addr, size, user)

    def mock2(self, uc, addr, size, user):
        if addr == r9.VP_DECODE:
            req = struct.unpack('<5I', uc.mem_read(self.reg(1), 20))
            self.shown.append((self.clock, self.mode, bytes(uc.mem_read(req[1], min(req[2], 4)))))
        return super().mock2(uc, addr, size, user)

    def enter(self):
        uc = self.uc
        self.mode = 'cons'
        uc.reg_write(UC_ARM_REG_SP, CSTACK - 0x100)
        uc.reg_write(UC_ARM_REG_LR, r9.STOP)
        uc.reg_write(UC_ARM_REG_R0, self.pt[1])
        uc.reg_write(UC_ARM_REG_PC, self.pt[0])

    def run(self):
        """pace thread until it waits for the next packet"""
        self.uc.reg_write(UC_ARM_REG_CPSR, 0x10)
        self.enter()
        self.uc.emu_start(self.pt[0], r9.STOP, count=2_000_000)
        assert self.mode == 'main'

    def site(self, at, regs, stack=()):
        uc = self.uc
        uc.reg_write(UC_ARM_REG_CPSR, 0x10)
        sp = base.STACK - 0x100
        uc.mem_write(sp, b''.join(struct.pack('<I', v) for v in stack) or b'\0')
        uc.reg_write(UC_ARM_REG_SP, sp)
        for i, v in enumerate(regs):
            uc.reg_write(base.R[i], v)
        self.spins = 0
        uc.emu_start(at, at + 4, count=2_000_000)
        return uc.reg_read(UC_ARM_REG_R0)


def put(e, ts, at, tag, n=64):
    e.clock = at
    e.uc.mem_write(r9.DATA, tag + b'A' * (64 - len(tag)))
    return e.site(0x1252dc, [r9.OBJ, 0, ts & 0xffffffff, ts >> 32], [r9.DATA, n])


def main():
    path = sys.argv[1]
    T0, A0 = 0x5_0000_1000, 20_000_000
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'pace=60\njitter=1\n'})
    r9.video_obj(e)
    check(put(e, T0, A0, b'f000') == 0 and not e.shown and e.pt, 'first packet queued, pace thread created, nothing decoded yet')
    e.run()
    check(len(e.shown) == 1 and e.shown[0][1] == 'cons' and e.shown[0][2] == b'f000', 'decoded on the pace thread')
    check(0 <= e.shown[0][0] - (A0 + 60000) <= 1500, f'first picture held 60 ms: {e.shown[0][0] - A0}')
    # burst: four pictures captured 16.667 ms apart arrive together, 80 ms after the first one
    for i in (1, 2, 3, 4):
        check(put(e, T0 + i * 16667, A0 + 80000 + i * 500, b'f00%d' % i) == 0, 'burst queued')
    check(len(e.shown) == 1, 'burst waits in the queue')
    e.run()
    t = [s[0] for s in e.shown]
    check([s[2] for s in e.shown] == [b'f00%d' % i for i in range(5)], 'order kept')
    check(t[1] - (A0 + 82000) <= 1500, f'picture 1 (due at 76.7 ms) was late already: shown at once ({t[1] - A0})')
    want = [A0 + 60000 + i * 16667 for i in (2, 3, 4)]
    check(all(-1000 <= t[i] - w <= 1500 for i, w in zip((2, 3, 4), want)), f'pictures 2..4 at timestamp + base + 60 ms: {[x - A0 for x in t]}')
    # earlier arrival lowers the base (faster path seen)
    put(e, T0 + 100 * 16667, A0 + 100 * 16667 - 5000, b'f100'); e.run()
    check(0 <= e.shown[-1][0] - (A0 + 100 * 16667 - 5000 + 60000) <= 1500, 'faster path: base follows down')
    # teardown discards the queue and leaves the decoder alone
    n = len(e.shown)
    for i in (1, 2, 3):
        put(e, T0 + (200 + i) * 16667, A0 + 4_000_000 + i * 1000, b'x00%d' % i)
    e.site(0x1267b0, [7])
    check(len(e.shown) == n and ('uninit', 7) in e.calls, 'uninit: queued packets discarded, none decoded')
    hd, tl, busy, drop = struct.unpack('<4I', e.uc.mem_read(e.pt[1] + 16, 16))
    check(hd == tl and busy == 0 and drop == 0, f'queue empty and idle after uninit {hd} {tl} {busy} {drop}')
    put(e, T0 + 300 * 16667, A0 + 9_000_000, b'y001')
    e.site(0x12567c, [r9.OBJ])
    check(len(e.shown) == n and ('flush', r9.OBJ) in e.calls, 'flush: queued packet discarded')
    # new session with a timestamp jump: base is taken again
    put(e, 0x9_0000_0000, A0 + 20_000_000, b'z001'); e.run()
    check(0 <= e.shown[-1][0] - (A0 + 20_000_000 + 60000) <= 1500, 'after teardown: new base, held 60 ms')
    # queue full: the receive thread waits for the pace thread
    n = len(e.shown)
    for i in range(40):
        check(put(e, 0x9_0000_0000 + (i + 1) * 16667, A0 + 20_100_000, b'q%03d' % i) == 0, 'queue full: put returns')
    e.run()
    check([s[2] for s in e.shown[n:]] == [b'q%03d' % i for i in range(40)], '40 packets through a queue of 32, in order')
    # oversized packet: queue drained first, then decoded on the receive thread
    n = len(e.shown)
    put(e, 0x9_0001_0000, A0 + 30_000_000, b'a001')
    put(e, 0x9_0001_4000, A0 + 30_001_000, b'BIG!', n=0x18001)
    check([(s[1], s[2]) for s in e.shown[n:]] == [('cons', b'a001'), ('main', b'BIG!')], f'oversized: queue drained, then direct {e.shown[n:]}')
    log = e.log.decode()
    check(len(re.findall(r'^P \d+ n=\d+ late=\d+ hold=\d+ q=\d+$', log, re.M)) >= 1, 'P lines in jitter.log')
    check(len(re.findall(r'^F ', log, re.M)) == 5 + 1 + 3 + 1 + 1 + 40 + 2, 'F line for every packet')

    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'pace=0\n'})
    r9.video_obj(e)
    put(e, T0, A0, b'd000')
    check(len(e.shown) == 1 and e.shown[0][1] == 'main' and e.pt is None, 'pace=0: decoded on the receive thread, no thread')
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'pace=10\n'})
    r9.video_obj(e)
    put(e, T0, A0, b'd000')
    check(len(e.shown) == 1 and e.pt is None, 'pace below 20: off')
    print(f'emu_rc50: {n_ok} checks OK')


if __name__ == '__main__':
    main()

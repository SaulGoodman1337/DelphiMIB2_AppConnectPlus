#!/usr/bin/env python3
"""RC25 rxprio: the audio sink callback vtable slots point to the wrappers,
the wrappers hand every register and stack argument unchanged to the OEM
callbacks, and with rxprio=N each calling thread is raised once through the
device libc pthread_setschedparam (SCHED_RR, N) with a crash.log line.
Without the key nothing but the OEM callback runs. Host-only.

Usage: emu_rc25.py AndroidAuto.RC25-RxPrio libautoreceiver.so.1 libc.so.3
"""
import struct
import sys
import emu_base as B
import emu_rc22 as E22
from unicorn.arm_const import UC_ARM_REG_SP
check = B.check

SETSCHED, GETSCHED = 0x202f0, 0x105010
SLOTS = [(0x175d7c, 0x1276fc), (0x175de4, 0x128b84)]


class Emu(E22.Emu):
    def __init__(self, aa, lib, libc, cfg):
        super().__init__(aa, lib, libc, cfg)
        self.tid, self.sets, self.oem = 7, [], []
        self.uc.hook_add(B.UC_HOOK_CODE, self.setsched, begin=E22.LIBC + SETSCHED, end=E22.LIBC + SETSCHED)
        for _, t in SLOTS:
            self.uc.hook_add(B.UC_HOOK_CODE, self.target, begin=t, end=t)

    def setsched(self, uc, addr, size, _):
        self.sets.append((self.reg(0), self.reg(1), self.word(self.reg(2))))
        self.ret(0)

    def target(self, uc, addr, size, _):
        sp = uc.reg_read(UC_ARM_REG_SP)
        self.oem.append((addr, [self.reg(i) for i in range(4)], [self.word(sp + 4 * i) for i in range(3)]))
        self.ret(0x55)

    def mock(self, uc, addr, size, _):
        if addr == E22.PTHREAD_SELF:
            return self.ret(self.tid)
        if addr == GETSCHED:
            uc.mem_write(self.reg(1), struct.pack('<i', 1))
            uc.mem_write(self.reg(2), struct.pack('<I', 10))
            return self.ret(0)
        return super().mock(uc, addr, size, _)


def run(e, slot):
    va, _ = slot
    fn = e.word(va)
    e.oem.clear()
    r = e.call(fn, [0x1000, 0x2000, 0x3000, 0x4000], stack=[0xa1, 0xa2, 0xa3])
    return fn, r


def main():
    aa, lib, libc = (open(p, 'rb').read() for p in sys.argv[1:4])
    S = E22.syms('aa.sym')
    base = 'navtrace=0\nmedia=0\nphonetrace=0\n'
    e = Emu(aa, lib, libc, base + 'rxprio=22\n')
    check(e.word(SLOTS[0][0]) == S['rx_media_data'] and e.word(SLOTS[1][0]) == S['rx_guid_data'], 'vtable slots patched')
    e.site()
    check('armed=1' in e.log.decode(), 'crash_init armed')
    for slot in SLOTS:
        e.log = b''
        fn, r = run(e, slot)
        check(r == 0x55, 'OEM return value passed back')
        check(e.oem == [(slot[1], [0x1000, 0x2000, 0x3000, 0x4000], [0xa1, 0xa2, 0xa3])], f'args unchanged: {e.oem}')
    check(e.sets == [(7, 2, 22)], f'one setschedparam for tid 7: {e.sets}')
    e.tid = 9
    e.log = b''
    run(e, SLOTS[0])
    check(e.sets[-1] == (9, 2, 22) and len(e.sets) == 2, f'second thread: {e.sets}')
    check(e.log.decode() == '# rxprio tid=9 old=1/10 new=22 rc=0\n', 'log line: ' + e.log.decode())
    for t in (10, 11, 12, 13):
        e.tid = t
        run(e, SLOTS[1])
    check(len(e.sets) == 4, f'at most four threads: {e.sets}')

    e = Emu(aa, lib, libc, base)
    e.site()
    run(e, SLOTS[0])
    check(e.sets == [] and len(e.oem) == 1, 'no key: OEM only')
    e = Emu(aa, lib, libc, base + 'rxprio=99\n')
    e.site()
    run(e, SLOTS[1])
    check(e.sets == [] and len(e.oem) == 1, 'out of range: OEM only')
    print(f'emu_rc25: {B.checks} checks OK')


if __name__ == '__main__':
    main()

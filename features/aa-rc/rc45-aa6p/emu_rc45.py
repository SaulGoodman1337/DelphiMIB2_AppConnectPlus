#!/usr/bin/env python3
"""RC45: log ring (logbuf.c) and core binding (cpu_pin in crash.c) inside the
real RC45 binary, with libautoreceiver and the device libc.so.3 mapped.

Usage: emu_rc45.py AndroidAuto.RC45-AA6P libautoreceiver.so.1 libc.so.3

logbuf=1: log lines of a registered fd go into the ring and reach write()
only through lb_drain_once (the writer thread's body); records of one file
are joined, order and content survive a wrap of the ring, a full ring drops
and counts, other fds are written directly, the fault handler flushes the
ring before its report. logbuf=0: direct writes, no ring, no thread.
cpu=1/2: one ThreadCtl(_NTO_TCTL_RUNMASK, mask) per thread, logged. Host-only.
"""
import struct
import sys
import emu_base as B
import emu_rc22 as E22

check = B.check
LIBC = E22.LIBC
THREADCTL = 0x38884
CFG_STATE, LOGBUF_OFF = 0x176890, 0x708
WRITE, DELAY = 0x104d04, 0x104adc
RING, SIZE = 0x40 + 0, 0x20000


class Emu(E22.Emu):
    def __init__(self, aa, lib, libc, cfg):
        super().__init__(aa, lib, libc, cfg)
        self.w, self.tc, self.tid = [], [], 7
        self.uc.hook_add(B.UC_HOOK_CODE, self.threadctl, begin=LIBC + THREADCTL, end=LIBC + THREADCTL)

    def site(self):                       # clearing the ring takes more than the base limit
        uc = self.uc
        uc.reg_write(B.UC_ARM_REG_CPSR, 0x10)
        uc.reg_write(B.UC_ARM_REG_R0, B.GAL)
        uc.reg_write(B.UC_ARM_REG_SP, B.STACK - 0x800)
        uc.emu_start(B.HOOK, B.HOOK + 4, count=5000000)
        return uc.reg_read(B.UC_ARM_REG_R0)

    def call(self, fn, args, stack=()):
        uc = self.uc
        uc.reg_write(B.UC_ARM_REG_CPSR, 0x10)
        sp = B.STACK - 0x800
        for i, v in enumerate(stack):
            uc.mem_write(sp + 4 * i, struct.pack('<I', v & 0xffffffff))
        for i, v in enumerate(args):
            uc.reg_write(B.R[i], v & 0xffffffff)
        uc.reg_write(B.UC_ARM_REG_SP, sp)
        uc.reg_write(B.UC_ARM_REG_LR, B.STOP)
        uc.emu_start(fn, B.STOP, count=5000000)
        return uc.reg_read(B.UC_ARM_REG_R0)

    def threadctl(self, uc, addr, size, _):
        self.tc.append((self.reg(0), self.reg(1)))
        self.ret(0)

    def mock(self, uc, addr, size, _):
        if addr == WRITE:
            self.w.append((self.reg(0), bytes(uc.mem_read(self.reg(1), self.reg(2)))))
            self.log += self.w[-1][1]
            return self.ret(self.reg(2))
        if addr == DELAY:
            self.delays += 1
            return self.ret(0)
        if addr == E22.PTHREAD_SELF:
            return self.ret(self.tid)
        return super().mock(uc, addr, size, _)


def main():
    aa, lib, libc = (open(p, 'rb').read() for p in sys.argv[1:4])
    S = E22.syms('aa.sym')
    base = 'navtrace=0\nmedia=0\nphonetrace=0\n'
    D = B.DATA

    # ---- logbuf=0: as before ----
    e = Emu(aa, lib, libc, base)
    e.site()
    check(e.word(CFG_STATE + LOGBUF_OFF) == 0, 'logbuf off: no ring')
    check(not [c for c in e.calls if c[0] == 'thread' and c[1] == S['lb_main']], 'logbuf off: no writer thread')
    e.uc.mem_write(D, b'direct\n')
    n0 = len(e.w)
    check(e.call(S['lb_write'], [9, D, 7]) == 7 and e.w[n0:] == [(9, b'direct\n')], 'logbuf off: write goes straight to the file')

    # ---- logbuf=1 ----
    e = Emu(aa, lib, libc, base + 'logbuf=1\ngps=1\n')
    e.site()
    b = e.word(CFG_STATE + LOGBUF_OFF)
    th = [c for c in e.calls if c[0] == 'thread' and c[1] == S['lb_main']]
    check(b != 0 and len(th) == 1 and th[0][2] == b, 'logbuf on: ring and one writer thread')
    check(b'# aa-logio v1 (RC45)' in e.log and b' B ring=131072 thread=1' in e.log, 'logio.log header and B line')
    check(b'# aa-crash v1 armed=1' in e.log, 'crash.log line is written directly')
    fds = struct.unpack('<8I', bytes(e.uc.mem_read(b + 8, 32)))
    check(fds[0] == 1 << 9, f'log fd registered {fds}')
    drain = lambda timed=1: e.call(S['lb_drain_once'], [b, WRITE, timed])
    while drain():
        pass
    wr = lambda fd, data: (e.uc.mem_write(D, data), e.call(S['lb_write'], [fd, D, len(data)]))[1]
    n0 = len(e.w)
    check(wr(9, b'one\n') == 4 and wr(9, b'two!!\n') == 6 and len(e.w) == n0, 'registered fd: nothing reaches write() in the caller')
    check(e.word(b) - e.word(b + 4) == 8 + 12, 'two records in the ring (4 byte header, padded to 4)')
    check(drain() == 10 and e.w[n0:] == [(9, b'one\ntwo!!\n')], f'writer: both lines in one write, in order {e.w[n0:]}')
    check(drain() == 0 and e.word(b) == e.word(b + 4), 'ring empty afterwards')
    n0 = len(e.w)
    check(wr(5, b'other file') == 10 and e.w[n0:] == [(5, b'other file')], 'fd that is not a log: direct write')
    # second log file: records of different files are not joined
    e.uc.mem_write(b + 8, struct.pack('<I', (1 << 9) | (1 << 10)))
    n0 = len(e.w)
    wr(9, b'a1\n'); wr(10, b'b1\n'); wr(10, b'b2\n'); wr(9, b'a2\n')
    got = []
    while drain():
        pass
    check(e.w[n0:] == [(9, b'a1\n'), (10, b'b1\nb2\n'), (9, b'a2\n')], f'order kept across files {e.w[n0:]}')
    # wrap: 400 records of 700 bytes = 2 x ring size, drained in between
    n0 = len(e.w)
    sent = b''
    for i in range(400):
        rec = bytes([65 + i % 26]) * 699 + b'\n'
        wr(9, rec)
        sent += rec
        if i % 3 == 2:
            while drain():
                pass
    while drain():
        pass
    out = b''.join(d for f, d in e.w[n0:])
    check(out == sent, 'content and order survive the ring wrap')
    check(max(len(d) for f, d in e.w[n0:]) <= 4096, 'joined writes stay within 4 KiB')
    check(e.word(b) > SIZE and e.word(b) == e.word(b + 4), 'head passed the ring size, ring empty')
    # full ring: lines are dropped and counted, the caller never waits
    drop0 = e.word(b + 8 + 32)
    n0, d0 = len(e.w), e.delays
    for i in range(200):
        check(wr(9, b'x' * 999 + b'\n') == 1000, 'full ring: caller still gets its length') if i == 199 else wr(9, b'x' * 999 + b'\n')
    drop = e.word(b + 8 + 32) - drop0
    check(drop == 200 - SIZE // 1004 and len(e.w) == n0 and e.delays == d0, f'full ring: {drop} lines dropped, no write, no wait in the caller')
    while drain():
        pass
    check(sum(len(d) for f, d in e.w[n0:]) == (200 - drop) * 1000, 'the lines that fitted are written completely')
    # record longer than the join buffer: direct
    n0 = len(e.w)
    e.uc.mem_write(D, b'L' * 5000)
    check(e.call(S['lb_write'], [9, D, 5000]) == 5000 and len(e.w) == n0 + 1 and len(e.w[-1][1]) == 5000, 'oversize record is written directly')
    # close of a log fd: waits for the ring, then unregisters
    wr(10, b'last\n')
    e.call(S['lb_close'], [10])
    check(e.delays > d0 and not (e.word(b + 8) >> 10) & 1, 'lb_close waits for the writer and unregisters the fd')
    while drain():
        pass
    # fault handler: the rest of the ring goes out before the report
    wr(9, b'line before the crash\n')
    si = [6, 0, 0, 0, 0, 0, 0, 0]
    e.uc.mem_write(D + 0x2000, struct.pack('<8I', *si))
    e.uc.mem_write(D + 0x2100, struct.pack('<64I', *([0] * 64)))
    n0 = len(e.w)
    e.call(S['crash_handler'], [6, D + 0x2000, D + 0x2100])
    new = e.w[n0:]
    check(new[0] == (9, b'line before the crash\n') and new[1][1].startswith(b'#CRASH sig=00000006'), f'ring flushed before #CRASH {new[:2]}')
    n0 = len(e.w)
    check(wr(9, b'after\n') == 6 and e.w[n0:] == [(9, b'after\n')], 'after a fault: direct writes')

    # ---- cpu ----
    for cpu, mask in ((1, 2), (2, 1)):
        e = Emu(aa, lib, libc, base + f'cpu={cpu}\n')
        e.site()
        e.log = b''
        e.call(S['cpu_pin'], [])
        e.call(S['cpu_pin'], [])
        check(e.tc == [(4, mask)], f'cpu={cpu}: one ThreadCtl(RUNMASK, {mask}) per thread {e.tc}')
        check(f'# cpu tid=7 mask={mask} rc=0'.encode() in e.log, f'cpu={cpu}: logged {e.log}')
        e.tid = 13
        e.call(S['rx_prio'], [])
        check(e.tc == [(4, mask), (4, mask)], 'second thread (audio callback) bound as well')
    e = Emu(aa, lib, libc, base)
    e.site()
    e.call(S['cpu_pin'], [])
    check(e.tc == [], 'cpu off: no ThreadCtl')
    e = Emu(aa, lib, libc, base + 'cpu=1\n')
    e.uc.mem_write(LIBC + THREADCTL, b'\0\0\0\0')
    e.site()
    e.log = b''
    e.call(S['cpu_pin'], [])
    check(e.tc == [] and b'rc=-100' in e.log, 'unexpected libc code at ThreadCtl: not called, logged')
    print(f'emu_rc45: {B.checks} checks OK')


if __name__ == '__main__':
    main()

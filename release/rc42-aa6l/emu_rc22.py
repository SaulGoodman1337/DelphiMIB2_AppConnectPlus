#!/usr/bin/env python3
"""Emulates the RC22 crash logger inside the real RC22 binary (unicorn, ARMv7),
with the real libautoreceiver.so.1 and the device libc.so.3 (sha 76ff9b07..)
mapped at 0x1000000 like on the radio.

Usage: emu_rc22.py AndroidAuto.RC22-CrashLog libautoreceiver.so.1 libc.so.3

Checks: crash_init finds libc through the memset GOT slot, verifies the
code words and installs the handler for 11/10/4/8 with SA_SIGINFO; the ring
records events; crash_handler, called like the QNX signal stub does
(signo, siginfo*, ucontext*) for a fault in the memset stm loop, restores the
default action first and writes registers, lr-libc, stack, backtrace
candidates, buffer classification and the ring. Also: wrong libc words ->
armed=-3 and no sigaction call. Host-only.
"""
import struct
import sys
import emu_base as B

LIBC = 0x1000000
SIGACTION, MEMSET = 0x198ec, 0x5c228
GOT_MEMSET, PTHREAD_SELF = 0x17636c, 0x104d94
check = B.check


def syms(path):
    out = {}
    for line in open(path):
        if line.strip():
            n, a = line.split()
            out[n] = int(a, 16)
    return out


class Emu(B.Emu):
    def __init__(self, aa, lib, libc, cfg, bad_libc=False):
        super().__init__(aa, lib, cfg)
        mapped = set()
        B.load(self.uc, libc, LIBC, mapped)
        self.uc.mem_write(GOT_MEMSET, struct.pack('<I', LIBC + MEMSET))
        if bad_libc:
            self.uc.mem_write(LIBC + SIGACTION, b'\0\0\0\0')
        self.sigs = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.sa, begin=LIBC + SIGACTION, end=LIBC + SIGACTION)

    def sa(self, uc, addr, size, _):
        act = struct.unpack('<4I', bytes(uc.mem_read(self.reg(1), 16))) if self.reg(1) else None
        self.sigs.append((self.reg(0), act))
        self.ret(0)

    def mock(self, uc, addr, size, _):
        if addr == PTHREAD_SELF:
            return self.ret(7)
        return super().mock(uc, addr, size, _)


def main():
    aa, lib, libc = (open(p, 'rb').read() for p in sys.argv[1:4])
    S = syms('aa.sym')
    cfg = 'navtrace=0\nmedia=0\nphonetrace=0\n'

    e = Emu(aa, lib, libc, cfg, bad_libc=True)
    check(e.site() == 0x77, 'bad libc: return value')
    check(e.sigs == [], 'bad libc: no sigaction')
    check('armed=-3' in e.log.decode(), 'bad libc logged: ' + e.log.decode())

    e = Emu(aa, lib, libc, cfg)
    check(e.site() == 0x77, 'return value passed through')
    head = e.log.decode()
    check(head.startswith('# aa-crash v1 armed=1 libc=1000000'), 'armed line: ' + head)
    check([s for s, _ in e.sigs] == [11, 10, 4, 8, 6], f'signals {e.sigs}')
    check(all(a[0] == S['crash_handler'] and a[1] == 2 and a[2:] == (0, 0) for _, a in e.sigs), 'handler + SA_SIGINFO')
    st = e.word(0x176ffc)
    check(st != 0, 'state pointer at 0x176ffc')
    e.site()
    check(len(e.sigs) == 5, 'installed once')

    # a few ring events (the G of the two gal starts are already in)
    for i in range(600):
        e.call(S['EV'], [ord('D'), i, 2, 3], stack=[4])
    D = B.DATA
    si = [11, 1, 0, 3, LIBC + 0x5c280, 0x86123000, 0, 0]
    sp = D + 0x4000
    stack = [0] * 512
    stack[3], stack[9], stack[40] = 0x11d240, 0x200123, 0x78105000
    e.uc.mem_write(sp, struct.pack('<512I', *stack))
    gpr = [0x86000000, 0, 0x100, 0x86123000] + [0x40 + i for i in range(9)] + [sp, 0x11d240, LIBC + 0x5c280, 0x60000010]
    uc = [0, 0, 0, 0, 0, 0] + gpr + [0] * 20
    e.uc.mem_write(D, struct.pack('<8I', *si))
    e.uc.mem_write(D + 0x100, struct.pack(f'<{len(uc)}I', *uc))
    e.log = b''
    e.call(S['crash_handler'], [11, D, D + 0x100])
    out = e.log.decode().splitlines()
    check(e.sigs[-1] == (11, (0, 0, 0, 0)), 'default action restored first')
    check(out[0].startswith('#CRASH sig=0000000b code=00000001 fltno=00000003 ip=0105c280 addr=86123000 tid=00000007'), out[0])
    check(out[0].endswith('gpr@00000006'), 'gpr offset self-check')
    regs = ' '.join(l for l in out if l.startswith('r0=') or l.startswith('r4=') or l.startswith('r8=') or l.startswith('r12=') or l.startswith('cpsr='))
    check('r2=00000100' in regs and 'r3=86123000' in regs and 'lr=0011d240' in regs and 'pc=0105c280' in regs and 'cpsr=60000010' in regs, regs)
    check(any('lr-libc=ff11d240' in l for l in out), 'lr-libc line')
    bt = ' '.join(l for l in out if l.startswith('bt:'))
    check('0000000c=0011d240' in bt and '00000024=00200123' in bt and '000000a0=78105000' in bt, bt)
    check(sum(1 for l in out if l.startswith('sp+')) == 8, 'stack words')
    check(any(l.startswith('zc state=') for l in out), 'zc line')
    ev = [l for l in out if len(l) > 11 and l[8] == ' ' and l[9] in 'DG']
    check(len(ev) == 512, f'ring size {len(ev)}')
    check(ev[-1].split()[3] == '%08x' % 599 and ev[0].split()[3] == '%08x' % 88, f'oldest first {ev[0]} .. {ev[-1]}')
    check(out[-1] == '#END', 'end marker')

    # ucontext with the registers two words later: found through fltip
    e.log = b''
    e.uc.mem_write(D + 0x100, struct.pack(f'<{len(uc)}I', *([0, 0] + uc[:-2])))
    e.call(S['crash_handler'], [11, D, D + 0x100])
    out = e.log.decode().splitlines()
    check(out[0].endswith('gpr@00000008') and any('lr=0011d240' in l for l in out), 'gpr search: ' + out[0])
    print(f'emu_rc22: {B.checks} checks OK')


if __name__ == '__main__':
    main()

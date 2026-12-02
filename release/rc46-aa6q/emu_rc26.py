#!/usr/bin/env python3
"""RC26 audio focus: bl Controller::setAudioFocus at 0x120dfc goes to af_set,
which sends LOSS (3) as LOSS_TRANSIENT (5) only with afocus=1, passes every
other state and the unsolicited flag unchanged and logs "A focus=.." to the
media log ring; the audioFocusRequestCallback vtable slot goes to af_req,
which logs "A req=.." and runs the OEM callback with unchanged arguments.
Host-only.

Usage: emu_rc26.py AndroidAuto.RC26-AFocus libautoreceiver.so.1
"""
import struct
import sys
import emu_base as B
import emu_rc20 as E20
from unicorn.arm_const import UC_ARM_REG_SP
check = B.check

SITE, PLT, CALLER = 0x120dfc, 0x104b0c, 0x120dcc
SLOT, OEM_REQ = 0x175f28, 0x134700


def syms(path):
    return {n: int(a, 16) for n, a in (l.split() for l in open(path) if l.strip())}


class Emu(E20.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        self.sent, self.req = [], []
        self.uc.hook_add(B.UC_HOOK_CODE, self.oem_req, begin=OEM_REQ, end=OEM_REQ)
        self.uc.hook_add(B.UC_HOOK_CODE, self.no_server, begin=0x1189e0, end=0x1189e0)   # RC27: Server singleton

    def no_server(self, uc, addr, size, _):
        self.ret(0)

    def oem_req(self, uc, addr, size, _):
        self.req.append((self.reg(0), self.reg(1), self.reg(2), self.reg(3)))
        self.ret(0)

    def mock(self, uc, addr, size, _):
        if addr == PLT:
            self.sent.append((self.reg(0), self.reg(1), self.reg(2)))
            return self.ret(0)
        return super().mock(uc, addr, size, _)

    def heap_has(self, text):
        return text.encode() in bytes(self.uc.mem_read(B.HEAP, self.heap - B.HEAP))


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = syms('aa.sym')
    w = struct.unpack_from('<I', aa, SITE - 0x100000)[0]
    off = w & 0xffffff
    off -= (off & 0x800000) << 1
    check(w >> 24 == 0xeb and SITE + 8 + off * 4 == S['af_set'], 'bl 0x120dfc -> af_set')
    base = 'navtrace=0\nphonetrace=0\n'
    e = Emu(aa, lib, base + 'media=1\nafocus=1\n')
    check(e.word(SLOT) == S['af_req'], 'vtable slot -> af_req')
    e.site()
    for state, unsol, want in ((1, 0, 1), (3, 0, 5), (3, 1, 5), (5, 0, 5), (4, 1, 4)):
        e.sent.clear()
        e.call(CALLER, [0x5000, state, unsol])
        check(e.sent == [(0x5000 + 3360, want, unsol)], f'afocus=1 state {state}: {e.sent}')
    check(e.heap_has('A focus=3 unsol=0 sent=5'), 'media log line')
    e.call(e.word(SLOT), [0x6000, 1, 0x77, 0x88])
    check([r[:2] for r in e.req] == [(0x6000, 1)], f'request passed through: {e.req}')   # RC27: C wrapper, (this, type) only
    check(e.heap_has('A req=1'), 'request logged')

    e = Emu(aa, lib, base + 'media=0\n')
    e.site()
    e.call(CALLER, [0x5000, 3, 0])
    check(e.sent == [(0x5000 + 3360, 3, 0)], f'afocus off: LOSS unchanged {e.sent}')
    e.call(e.word(SLOT), [0x6000, 4, 0, 0])
    check([r[:2] for r in e.req] == [(0x6000, 4)], 'media=0: request still passed through')
    print(f'emu_rc26: {B.checks} checks OK')


if __name__ == '__main__':
    main()

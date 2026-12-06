#!/usr/bin/env python3
"""RC27 focus reply: bl Server::setAudioFocusToPhone at 0x1135bc goes to
af_vw (log "A vw=..", remember the state, count states dropped while the
sink is not ready, then the OEM call). With afocus=2 a phone focus request
(gain types 1..3) is answered at once with the remembered VW gain once the
sink is ready; no reply for release requests, for a remembered loss, or
without bit 2. Host-only.

Usage: emu_rc27.py AndroidAuto.RC27-AFReply libautoreceiver.so.1
"""
import struct
import sys
import emu_base as B
import emu_rc26 as E26
check = B.check

SITE, TO_PHONE, SERVER = 0x1135bc, 0x11976c, 0x1189e0
SRV, SINK = B.DATA + 0x8000, B.DATA + 0x9000


class Emu(E26.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        self.phone = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.to_phone, begin=TO_PHONE, end=TO_PHONE)
        self.ready(False)

    def ready(self, on):
        self.uc.mem_write(SRV + 0xd8, struct.pack('<IB', SINK, 1 if on else 0))
        self.uc.mem_write(SINK + 0xf4, b'\1')

    def to_phone(self, uc, addr, size, _):
        self.phone.append((self.reg(0), self.reg(1), self.reg(2) & 0xff))
        self.ret(0)

    def no_server(self, uc, addr, size, _):   # replaces the RC26 stub (returns 0)
        self.ret(SRV)


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = E26.syms('aa.sym')
    w = struct.unpack_from('<I', aa, SITE - 0x100000)[0]
    off = w & 0xffffff
    off -= (off & 0x800000) << 1
    check(w >> 24 == 0xeb and SITE + 8 + off * 4 == S['af_vw'], 'bl 0x1135bc -> af_vw')
    base = 'navtrace=0\nphonetrace=0\nmedia=1\n'
    e = Emu(aa, lib, base + 'afocus=2\n')
    e.site()
    req = e.word(E26.SLOT)
    e.call(S['af_vw'], [SRV, 1, 1])
    check(e.phone == [(SRV, 1, 1)], f'VW state passed on: {e.phone}')
    check(e.heap_has('A vw=1 unsol=1 ready=0'), 'vw line, not ready')
    e.ready(True)
    e.phone.clear()
    e.call(req, [0x6000, 1])
    check([r[:2] for r in e.req] == [(0x6000, 1)], f'OEM request handler ran: {e.req}')
    check(e.phone == [(SRV, 1, 0)], f'reply with remembered gain: {e.phone}')
    check(e.heap_has('A req=1 vw=1 ready=1 drop=1') and e.heap_has('A reply=1'), 'req/reply lines')
    e.phone.clear()
    e.call(req, [0x6000, 4])
    check(e.phone == [], 'no reply to release')
    e.call(S['af_vw'], [SRV, 3, 0])
    e.phone.clear()
    e.call(req, [0x6000, 1])
    check(e.phone == [], f'no reply after a VW loss: {e.phone}')

    e = Emu(aa, lib, base + 'afocus=1\n')
    e.site()
    e.ready(True)
    e.call(S['af_vw'], [SRV, 1, 0])
    e.phone.clear()
    e.call(e.word(E26.SLOT), [0x6000, 1])
    check(e.phone == [], 'afocus=1: no reply')
    e.sent.clear()
    e.call(E26.CALLER, [0x5000, 3, 0])
    check(e.sent == [(0x5000 + 3360, 5, 0)], 'afocus=1 still maps LOSS')
    print(f'emu_rc27: {B.checks} checks OK')


if __name__ == '__main__':
    main()

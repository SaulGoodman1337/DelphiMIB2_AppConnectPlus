#!/usr/bin/env python3
"""RC56 guidduck: the guidance data callback (vtable 0x175de4 -> rx_guid_data)
stamps the prompt (gd_mark, media.log "G on n=.."), then runs the OEM callback
0x128b84. While guidance data came in the last 2.5 s, af_set sends a VW LOSS
(3) or LOSS_TRANSIENT (5) to the phone as LOSS_TRANSIENT_CAN_DUCK (4); other
states, the unsolicited flag and the behaviour outside a prompt stay as in
RC26/RC27. Host-only.

Usage: emu_rc56.py AndroidAuto.RC56-AA7A libautoreceiver.so.1
"""
import sys
import emu_base as B
import emu_rc26 as E26
check = B.check

GSLOT, OEM_GUID = 0x175de4, 0x128b84
CALLER = E26.CALLER


class Emu(E26.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        self.guid = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.oem_guid, begin=OEM_GUID, end=OEM_GUID)

    def oem_guid(self, uc, addr, size, _):
        self.guid.append((self.reg(0), self.reg(1), self.reg(2), self.reg(3)))
        self.ret(0)

    def focus(self, state, unsol=0):
        self.sent.clear()
        self.call(CALLER, [0x5000, state, unsol])
        return [s[1:] for s in self.sent]

    def prompt(self):
        self.call(self.word(GSLOT), [0x7000, 0x11, 0x22, 0x33])


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = E26.syms('aa.sym')
    base = 'navtrace=0\nphonetrace=0\nmedia=1\n'
    e = Emu(aa, lib, base + 'guidduck=1\n')
    check(e.word(GSLOT) == S['rx_guid_data'], 'vtable 0x175de4 -> rx_guid_data')
    e.site()
    check(e.focus(3) == [(3, 0)], 'no prompt yet: LOSS unchanged')
    e.prompt()
    check(e.guid == [(0x7000, 0x11, 0x22, 0x33)], f'OEM guidance callback with unchanged args: {e.guid}')
    check(e.heap_has('G on n=1'), 'media log G line for the first prompt')
    check(e.focus(3, 1) == [(4, 1)], 'prompt: unsolicited LOSS -> CAN_DUCK')
    check(e.focus(5, 1) == [(4, 1)], 'prompt: unsolicited LOSS_TRANSIENT -> CAN_DUCK')
    check(e.focus(3, 0) == [(3, 0)], 'RC58 prompt: solicited LOSS (call start after phone release) unchanged')
    check(e.focus(5, 0) == [(5, 0)], 'RC58 prompt: solicited LOSS_TRANSIENT unchanged')
    check(e.heap_has('A focus=3 unsol=0 sent=3'), 'RC58 focus log shows sent=3 for the solicited loss')
    check(e.focus(1) == [(1, 0)], 'prompt: GAIN unchanged')
    check(e.heap_has('A focus=3 unsol=1 sent=4'), 'focus log shows sent=4')
    e.prompt()
    check(not e.heap_has('G on n=2'), 'continuous guidance data: no second G line')
    e.clock += 3_000_000_000
    check(e.focus(3) == [(3, 0)], '3 s after the prompt: LOSS unchanged')
    e.prompt()
    check(e.heap_has('G on n=2'), 'next prompt after a gap: G line n=2')

    e = Emu(aa, lib, base + 'afocus=1\n')
    e.site()
    e.prompt()
    check(e.focus(3) == [(5, 0)], 'guidduck off: afocus=1 behaviour (LOSS -> LOSS_TRANSIENT)')
    check(len(e.guid) == 1, 'guidduck off: OEM guidance callback still runs')
    print(f'emu_rc56: {B.checks} checks OK')


if __name__ == '__main__':
    main()

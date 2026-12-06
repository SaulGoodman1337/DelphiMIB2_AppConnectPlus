#!/usr/bin/env python3
"""RC29 Bluetooth/channel logger (bt.c): with bt=1 the call site 0x11eb94
(nav_gal_start) redirects seven AA GOT slots (BluetoothEndpoint calls,
ProtocolEndpointBase onChannelOpened/Closed) and two RW vtable slots
(pairing request 0x175e18, service discovery 0x175f08). Each wrapper writes
one bt.log line and calls the original with unchanged arguments. bt=0 or an
unexpected slot leaves everything alone. Host-only.

Usage: emu_bt.py AndroidAuto.RC29-BT libautoreceiver.so.1
"""
import struct
import sys
import emu_base as B
import emu_rc26 as E26
import emu_gps as EG
check = B.check

PLT0 = 0x1047ec
GOT = {'addr': (0x176190, 0x70184), 'meth': (0x176400, 0x70704), 'ready': (0x1763a4, 0x6fd54),
       'auth': (0x176398, 0x6fedc), 'delay': (0x176474, 0x6fd68), 'open': (0x176198, 0x82834),
       'close': (0x17627c, 0x82850)}
VT = {'pair': (0x175e18, 0x12e7b8), 'disc': (0x175f08, 0x134028)}
STR = B.DATA + 0xb000
EP = B.DATA + 0xc000


class Emu(EG.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        self.hits = []
        for name, (_, off) in GOT.items():
            self.uc.hook_add(B.UC_HOOK_CODE, self.hit(name, 2), begin=B.LIB + off, end=B.LIB + off)
        self.uc.hook_add(B.UC_HOOK_CODE, self.hit('pair', 3), begin=VT['pair'][1], end=VT['pair'][1])
        self.uc.hook_add(B.UC_HOOK_CODE, self.hit('disc', 6), begin=VT['disc'][1], end=VT['disc'][1])

    def hit(self, name, n):
        def f(uc, addr, size, _):
            regs = [self.reg(i) for i in range(min(n, 4))] + self.stack(max(0, n - 4))
            self.hits.append((name, regs))
            self.ret(0x40 + len(self.hits))
        return f

    def last(self):
        return self.log.decode().strip().split('\n')[-1]


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = E26.syms('aa.sym')
    base = 'navtrace=0\nphonetrace=0\n'
    e = Emu(aa, lib, base + 'bt=0\n')
    e.site()
    check(all(e.word(g) == PLT0 for g, _ in GOT.values()), 'bt=0: GOT untouched')
    check(all(e.word(v) == o for v, o in VT.values()), 'bt=0: vtables untouched')
    check(b'aa-bt' not in e.log, 'bt=0: no bt.log')

    e = Emu(aa, lib, base + 'bt=1\n')
    e.site()
    for name, (g, _) in GOT.items():
        check(e.word(g) == S['bt_' + name], f'GOT {g:#x} -> bt_{name}')
    for name, (v, _) in VT.items():
        check(e.word(v) == S['bt_' + name], f'vtable {v:#x} -> bt_{name}')
    check(b'# aa-bt v1' in e.log and b'B lib=40000000 hooks=9' in e.log, f'header/B: {e.log[-120:]}')
    e.site()
    check(e.log.count(b'# aa-bt v1') == 1, 'once per process')

    lab, dev, sm = e.string(STR, 'Android Auto'), e.string(STR + 0x200, 'aa-proxy (AAWireless 1)'), e.string(STR + 0x400, 'x' * 40)
    r = e.call(e.word(VT['disc'][0]), [0x6000, sm, 0, 0], [lab, dev])
    check(e.hits[-1] == ('disc', [0x6000, sm, 0, 0, lab, dev]) and r == 0x40 + len(e.hits), f'disc passed through: {e.hits[-1]}')
    check(e.last().endswith('D label=Android Auto device=aa-proxy (AAWireless 1) icons=40/0/0'), e.last())

    a = e.string(STR + 0x600, 'B4:F1:DA:12:34:56')
    e.call(e.word(VT['pair'][0]), [0x6000, a, 1])
    check(e.hits[-1] == ('pair', [0x6000, a, 1]), 'pair passed through')
    check(e.last().endswith('P phone=B4:F1:DA:12:34:56 method=1'), e.last())

    ha = e.string(STR + 0x800, 'AC:7A:4D:00:11:22')
    e.call(e.word(GOT['addr'][0]), [0x7000, ha])
    check(e.hits[-1] == ('addr', [0x7000, ha]) and e.last().endswith('A car=AC:7A:4D:00:11:22'), e.last())
    e.uc.mem_write(STR + 0xa00, struct.pack('<i', 4))
    e.call(e.word(GOT['meth'][0]), [0x7000, STR + 0xa00])
    check(e.hits[-1] == ('meth', [0x7000, STR + 0xa00]) and e.last().endswith('M method=4'), e.last())
    e.call(e.word(GOT['ready'][0]), [0x7000, 0x101])
    check(e.hits[-1] == ('ready', [0x7000, 0x101]) and e.last().endswith('R already_paired=1'), e.last())
    k = e.string(STR + 0xc00, '123456')
    e.call(e.word(GOT['auth'][0]), [0x7000, k])
    check(e.hits[-1] == ('auth', [0x7000, k]) and e.last().endswith('K auth len=6 data=123456'), e.last())
    e.call(e.word(GOT['delay'][0]), [0x7000])
    check(e.hits[-1][0] == 'delay' and e.last().endswith('L delayed pairing requested'), e.last())
    e.uc.mem_write(EP + 0xc, struct.pack('<I', 5))
    e.call(e.word(GOT['open'][0]), [EP, 0x10b])
    check(e.hits[-1] == ('open', [EP, 0x10b]) and e.last().endswith('C open svc=5 ch=11'), e.last())
    e.call(e.word(GOT['close'][0]), [EP, 11])
    check(e.hits[-1] == ('close', [EP, 11]) and e.last().endswith('C close svc=5 ch=11'), e.last())

    e = Emu(aa, lib, base + 'bt=1\n')
    e.uc.mem_write(GOT['open'][0], struct.pack('<I', 0x123456))
    e.site()
    check(e.word(GOT['addr'][0]) == PLT0 and e.word(VT['pair'][0]) == VT['pair'][1], 'foreign slot: nothing changed')
    check(b'E hook not set: step=5' in e.log, 'E line names the slot')
    e = Emu(aa, lib, base + 'bt=1\n')
    e.uc.mem_write(VT['disc'][0], struct.pack('<I', 0x135000))
    e.site()
    check(e.word(GOT['addr'][0]) == PLT0 and b'E hook not set: step=7' in e.log, 'foreign vtable: nothing changed')

    e = Emu(aa, lib, base + 'bt=1\ngps=1\n')
    e.site()
    check(e.word(0x1763e8) == S['gps_loc'] and e.word(GOT['open'][0]) == S['bt_open'], 'gps and bt together')
    print(f'emu_bt: {B.checks} checks OK')


if __name__ == '__main__':
    main()

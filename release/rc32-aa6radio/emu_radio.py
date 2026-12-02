#!/usr/bin/env python3
"""Radio service stage 1 (radio.c): with radio=1 nav_gal_start builds a
RadioEndpoint object for libautoreceiver, registers it with the next free
service id and logs open/close and every phone message raw. The library's own
RadioEndpoint::addDiscoveryInfo is then run for real on that object and the
resulting RadioProperties message is checked field by field (struct layout
proof). radio=0: nothing. Host-only.

Usage: emu_radio.py AndroidAuto.<rc> libautoreceiver.so.1   (aa.sym in cwd)
"""
import struct
import sys
import emu_base as B
import emu_rc26 as E26
import emu_rc21 as E21
check = B.check
LIB = B.LIB
L_VT, L_OPENED, L_ROUTE, L_DISC, L_EP_OPENED, L_EP_CLOSED = 0x117240, 0x84688, 0x82ac0, 0x83164, 0x82834, 0x82850
TRAP = 0x600000


def jump_slots(e, d):
    """R_ARM_JUMP_SLOT: defined symbols -> library, undefined -> trap page (hooked by name)."""
    shoff, shnum = B.u32(d, 0x20), struct.unpack_from('<H', d, 0x30)[0]
    sh = [struct.unpack_from('<10I', d, shoff + 40 * i) for i in range(shnum)]
    dynsym = [s for s in sh if s[1] == 11][0]
    dynstr = sh[dynsym[6]]
    names = {}
    for s in sh:
        if s[1] != 9:
            continue
        for o in range(s[4], s[4] + s[5], 8):
            r_off, info = struct.unpack_from('<II', d, o)
            typ, si = info & 0xff, info >> 8
            if typ != 22:
                continue
            nm, val = B.u32(d, dynsym[4] + 16 * si), B.u32(d, dynsym[4] + 16 * si + 4)
            shndx = struct.unpack_from('<H', d, dynsym[4] + 16 * si + 14)[0]
            if shndx:
                e.uc.mem_write(LIB + r_off, struct.pack('<I', LIB + val))
            else:
                end = d.index(b'\0', dynstr[4] + nm)
                a = TRAP + 4 * len(names)
                names[a] = d[dynstr[4] + nm:end].decode()
                e.uc.mem_write(LIB + r_off, struct.pack('<I', a))
    return names


class Emu(E21.Emu):
    def __init__(self, aa, lib, cfg, **kw):
        super().__init__(aa, lib, cfg, **kw)
        self.base_calls = []
        for name, off in (('opened', L_EP_OPENED), ('closed', L_EP_CLOSED)):
            self.uc.hook_add(B.UC_HOOK_CODE, self.base(name), begin=LIB + off, end=LIB + off)
        self.radio_lib = []
        for off in (L_OPENED, L_ROUTE):
            self.uc.hook_add(B.UC_HOOK_CODE, lambda uc, a, s, _: self.radio_lib.append(a), begin=LIB + off, end=LIB + off)

    def mock(self, uc, addr, size, _):
        if addr == B.REGISTER:               # like GalReceiver: an id can be used once
            sid = self.word(self.reg(1) + 0xc)
            used = [c[3] for c in self.calls if c[0] == 'register' and c[4]]
            ok = sid >= self.reg_ok_from and sid not in used
            self.calls.append(('register', self.reg(0), self.reg(1), sid, ok))
            return self.ret(1 if ok else 0)
        return super().mock(uc, addr, size, _)

    def base(self, name):
        def f(uc, addr, size, _):
            self.base_calls.append((name, self.reg(0), self.reg(1) & 0xff))
            if name == 'opened':
                uc.mem_write(self.reg(0) + 4, bytes([1, self.reg(1) & 0xff]))
            self.ret(0)
        return f

    def externals(self, lib):
        self.uc.mem_map(TRAP, 0x4000)
        self.names = jump_slots(self, lib)
        self.ext = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.trap, begin=TRAP, end=TRAP + 0x3fff)

    def trap(self, uc, addr, size, _):
        n = self.names[addr]
        self.ext.append(n)
        if n in ('_Znwj', '_Znaj', 'malloc'):
            a = self.heap
            self.heap += (self.reg(0) + 15) & ~7
            uc.mem_write(a, b'\0' * ((self.reg(0) + 15) & ~7))
            return self.ret(a)
        if n in ('_ZdlPv', '_ZdaPv', 'free'):
            return self.ret(0)
        if n == 'memcpy':
            uc.mem_write(self.reg(0), bytes(uc.mem_read(self.reg(1), self.reg(2))))
            return self.ret(self.reg(0))
        if n == 'memset':
            uc.mem_write(self.reg(0), bytes([self.reg(1) & 0xff]) * self.reg(2))
            return self.ret(self.reg(0))
        if 'RepeatedPtrFieldBase7ReserveEi' in n or ('RepeatedField' in n and 'Reserve' in n):
            ptr = 'Ptr' in n          # {elements, current, [allocated,] total}
            f, want = self.reg(0), max(self.reg(1), 4)
            a = self.heap
            self.heap += 4 * want
            cur = self.word(f + 4)
            if cur:
                uc.mem_write(a, bytes(uc.mem_read(self.word(f), 4 * cur)))
            uc.mem_write(f, struct.pack('<I', a))
            uc.mem_write(f + (12 if ptr else 8), struct.pack('<I', want))
            return self.ret(0)
        raise AssertionError('unexpected external ' + n)


def lines(e, k):
    return [l.split(' ', 1)[1] for l in e.log.decode().splitlines() if not l.startswith('#') and l.split(' ', 1)[1].startswith(k)]


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = E26.syms('aa.sym')
    base = 'navtrace=0\nphonetrace=0\nmedia=0\n'

    e = Emu(aa, lib, base + 'radio=0\n', reg_ok_from=9)
    check(e.site() == 0x77, 'radio=0: GalReceiver::start result passed through')
    check(not [c for c in e.calls if c[0] == 'register'] and b'aa-radio' not in e.log, 'radio=0: nothing registered, no log')

    e = Emu(aa, lib, base + 'radio=1\n', reg_ok_from=9)
    check(e.site() == 0x77, 'radio=1: GalReceiver::start result passed through')
    regs = [c for c in e.calls if c[0] == 'register' and c[4]]
    check(len(regs) == 1 and regs[0][1] == B.GAL and regs[0][3] == 9, f'registered once with id 9: {regs}')
    ep = regs[0][2]
    check(b'# aa-radio v1' in e.log and lines(e, 'B ') == ['B lib=40000000 gal=%x' % B.GAL], f'head/B {e.log}')
    check(lines(e, 'R ') == ['R id=9 ok=1'], 'R line')
    vt = e.word(ep)
    mine = [e.word(vt - 8 + 4 * i) for i in range(10)]
    ov = [e.word(LIB + L_VT + 4 * i) for i in range(10)]
    check(ov[6] == LIB + L_OPENED and ov[7] == LIB + L_ROUTE and ov[9] == LIB + L_DISC, 'library vtable untouched')
    check(mine[6] == S['radio_opened'] and mine[4] == S['radio_closed'] and mine[7] == S['radio_route'], 'slots 4/6/7 wrapped')
    check(all(mine[i] == ov[i] for i in (0, 1, 2, 3, 5, 8, 9)) and not any(m & 1 for m in mine[4:8]), 'other slots copied, ARM')
    check(e.word(ep + 8) == B.GAL and e.word(ep + 0xc) == 9 and e.word(ep + 4) == 0 and e.word(ep + 0x10) == 0, 'endpoint base fields')
    pb, pe = e.word(ep + 0x18), e.word(ep + 0x1c)
    check(pe - pb == 80 and e.word(ep + 0x20) == pe, 'one RadioPropertiesStruct of 80 bytes')
    cb = e.word(ep + 0x28)
    cbvt = e.word(cb)
    check(all(e.word(cbvt + 4 * i) == S['radio_cb_stub'] for i in range(14)), 'callback stub table (slots 0..0x34)')
    check(e.word(e.word(ep + 0x24)) == 0x10000000, 'refcount never reaches 0')

    e.site()
    check(len([c for c in e.calls if c[0] == 'register']) == 1, 'same GalReceiver: no second registration')

    # channel open / close: base class only, RadioEndpoint::onChannelOpened never runs
    e.call(mine[6], [ep, 0x10d])
    check(e.base_calls[-1] == ('opened', ep, 13) and lines(e, 'O ')[-1] == 'O ch=13', f'open {e.base_calls}')
    # messages: v1, v2 and junk are logged raw, never reach the library, return 0
    D = B.DATA
    cases = [(0x8017, b'', 'M type=8017 len=0 hex='),
             (0x801e, b'\x08\x01\x10\xb8\xd3\x05', 'M type=801e len=6 hex=080110b8d305'),
             (0x8023, bytes(range(200)), 'M type=8023 len=200 hex=' + bytes(range(96)).hex()),
             (0x0001, b'\xff', 'M type=1 len=1 hex=ff')]
    for t, pl, want in cases:
        sp = E21.iobuf(e, D + 0x400, pl)
        check(e.call(mine[7], [ep, 13, t, sp]) == 0, f'type {t:#x} returns 0')
        check(lines(e, 'M ')[-1] == want, lines(e, 'M ')[-1])
    check(e.call(mine[7], [ep, 13, 0x8002, E21.iobuf(e, D + 0x400, b'\x01', bogus=1)]) == 0, 'inconsistent buffer')
    check(e.call(mine[7], [ep, 13, 0x8002, 0]) == 0 and lines(e, 'M ')[-1] == 'M type=8002 len=0 hex=', 'null shared_ptr')
    e.call(mine[4], [ep, 13])
    check(e.base_calls[-1] == ('closed', ep, 13) and lines(e, 'C ')[-1] == 'C ch=13', 'close')
    check(not e.radio_lib and not e.routed, 'RadioEndpoint::onChannelOpened/routeMessage never entered')

    # the library's own addDiscoveryInfo on our object (real code, real protobuf classes)
    e.externals(lib)
    sdr = D + 0x2000                       # ServiceDiscoveryResponse: only the services RepeatedPtrField matters
    e.uc.mem_write(sdr, b'\0' * 0x80)
    e.call(mine[9], [ep, sdr])
    check(e.word(sdr + 8) == 1, 'one Service added')
    svc = e.word(e.word(sdr + 4))
    check(e.word(svc + 0x34) == 9 and e.word(svc + 0x3c) & 0x41 == 0x41, 'Service.id = 9, radio_service present')
    rs = e.word(svc + 0x18)
    check(e.word(rs + 8) == 1, 'one RadioProperties')
    rp = e.word(e.word(rs + 4))
    w = lambda o: e.word(rp + o)
    check((w(4), w(8)) == (1, 1), 'radio_id 1, type FM')
    check(w(0x10) == 1, 'one channel_range')
    rg = e.word(w(0xc))
    check((e.word(rg + 4), e.word(rg + 8)) == (87500, 108000), 'range 87500..108000 kHz')
    check(w(0x30) == 1 and e.word(w(0x2c)) == 100 and w(0x48) == 100, 'spacings [100], spacing 100')
    check(w(0x4c) == 1 and w(0x50) == 1, 'region ITU 1, RDS')
    has = w(0x68)
    check(has == 0x01 | 0x02 | 0x10 | 0x40 | 0x80, f'has bits: only id, type, spacing, region, rds ({has:#x})')

    # second GalReceiver (reconnect): new registration, same log
    e2 = Emu(aa, lib, base + 'radio=1\nnavtrace=1\n', reg_ok_from=9)
    e2.site()
    ids = [c[3] for c in e2.calls if c[0] == 'register' and c[4]]
    check(ids == [9, 10] and b'R id=10 ok=1' in e2.log, f'with nav: radio takes the next free id {ids}')

    # unexpected library: nothing registered
    e3 = Emu(aa, lib, base + 'radio=1\n', reg_ok_from=9)
    e3.uc.mem_write(LIB + L_VT + 4 * 7, struct.pack('<I', LIB + 0x1234))
    check(e3.site() == 0x77, 'foreign vtable: AA continues')
    check(not [c for c in e3.calls if c[0] == 'register'] and b'E radio not registered: step=3' in e3.log, f'E line {e3.log[-80:]}')
    print(f'emu_radio: {B.checks} checks OK')


if __name__ == '__main__':
    main()

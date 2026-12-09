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
CM = 0x0cafe000                  # RC62: fake ChannelManager* at MessageRouter+0x4fc (never dereferenced)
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
            ok = sid >= self.reg_ok_from and not self.word(self.reg(0) + 0x100 + 4 * sid)
            self.calls.append(('register', self.reg(0), self.reg(1), sid, ok))
            if ok:
                uc.mem_write(self.reg(0) + 0x100 + 4 * sid, struct.pack('<I', self.reg(1)))
            return self.ret(1 if ok else 0)
        if addr == 0x104a34:                 # malloc (media.c)
            if not getattr(self, 'arena', 0):
                self.arena = 0x2000000
                uc.mem_map(self.arena, 0x200000)
            a = self.arena
            self.arena += (self.reg(0) + 15) & ~15
            return self.ret(a)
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
    check(b'# aa-radio v5 (RC53)' in e.log and lines(e, 'B ') == ['B lib=40000000 gal=%x' % B.GAL], f'head/B {e.log}')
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

    # ---- RC34 stage 2 (radio=2): state on open, answers to radio API v1 ----
    class Emu2(Emu):
        """adds small files (station list, card root, request file) and the lib send function"""
        def __init__(self, *a, files=None, **kw):
            super().__init__(*a, **kw)
            self.files, self.fdn, self.fds, self.out = dict(files or {}), 30, {}, []
            # RC62: radio_send reads MessageRouter+0x4fc (ChannelManager*) itself and calls the lib PLT
            # stub 0x6c0a8 = ChannelManager::queueOutgoing(cm, ch, bool 0, buf, len on the stack)
            self.uc.mem_write(B.GAL + 0x4fc, struct.pack('<I', CM))
            self.uc.hook_add(B.UC_HOOK_CODE, self.h_send, begin=LIB + 0x6c0a8, end=LIB + 0x6c0a8)
            self.uc.hook_add(B.UC_HOOK_CODE, self.h_old, begin=LIB + 0x7f5d8, end=LIB + 0x7f5d8)
            self.old = 0

        def h_send(self, uc, addr, size, _):
            n = struct.unpack('<I', uc.mem_read(uc.reg_read(B.UC_ARM_REG_SP), 4))[0]
            check(self.reg(2) == 0, 'bool argument 0 like MessageRouter::queueOutgoing')
            self.out.append((B.GAL if self.reg(0) == CM else self.reg(0), self.reg(1), bytes(uc.mem_read(self.reg(3), n))))
            self.ret(0)

        def h_old(self, uc, addr, size, _):   # MessageRouter::queueOutgoing: six.c huui path (not the radio since RC62)
            self.old += 1
            self.out.append((self.reg(0), self.reg(1), bytes(uc.mem_read(self.reg(2), self.reg(3)))))
            self.ret(0)

        def mock(self, uc, addr, size, _):
            r = self.reg
            if addr == B.OPEN:
                p = self.cstr(r(0))
                if p.startswith('/ramdisk/sdmods/aa_radio') or p == '/ramdisk/sdmods/aa6_huui' or p == '/ramdisk/sdmods/card' or p.endswith('radio.txt'):
                    if r(1) & 0x100:
                        self.files[p] = b''
                    if p not in self.files:
                        return self.ret(-1)
                    self.fdn += 1
                    self.fds[self.fdn] = [p, 0]
                    return self.ret(self.fdn)
            if addr == B.READ and r(0) in self.fds:
                p, pos = self.fds[r(0)]
                d = self.files[p][pos:pos + r(2)]
                uc.mem_write(r(1), d)
                self.fds[r(0)][1] += len(d)
                return self.ret(len(d))
            if addr == B.WRITE and r(0) in self.fds:
                self.files[self.fds[r(0)][0]] += bytes(uc.mem_read(r(1), r(2)))
                return self.ret(r(2))
            return super().mock(uc, addr, size, _)

    import emu_rc37 as E34
    P, fv, fl = E34.parse, E34.fv, E34.fl
    LIST = b'# Sender\r\n92.6 NDR 2\r\n103200 N-JOY\n 89,1  WDR 2 Suedwestfalen und noch mehr Text\n120.0 falsch\nabc\n'
    e = Emu2(aa, lib, base + 'radio=2\n', reg_ok_from=9, files={'/ramdisk/sdmods/card': b'/sdc1', '/sdc1/mods/aa/radio.txt': LIST})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    vt = e.word(ep)
    opened, route = e.word(vt + 16), e.word(vt + 20)
    e.call(opened, [ep, 12])
    check(lines(e, 'S ')[-1] == 'S stations=3 from=/mods/aa/radio.txt cur=92600', lines(e, 'S '))
    check(len(e.out) == 1 and e.out[0][0] == B.GAL and e.out[0][1] == 12 and e.out[0][2][:2] == b'\x80\x19', 'state notification sent on open')
    st = P(e.out[0][2][2:])
    station = lambda khz, name: fv(1, 1) + fv(2, khz) + (fl(4, fl(3, fl(4, name))) if name else b'')
    check(st[:4] == [(1, 0, 1), (2, 0, 0), (3, 0, 1), (4, 2, station(92600, b'NDR 2'))], 'state: enabled, not muted, radio 1, current station')
    check([f[2] for f in st[4:]] == [station(92600, b'NDR 2'), station(103200, b'N-JOY'), station(89100, b'WDR 2 Suedwestfalen')]
          and all(f[0] == 5 for f in st[4:]), 'state: program list, name cut to 19 chars')
    check(lines(e, 'A ')[-1] == 'A type=8019 len=%d khz=92600' % (len(e.out[0][2]) - 2), lines(e, 'A '))
    D = B.DATA

    def req(t, pl):
        n = len(e.out)
        check(e.call(route, [ep, 12, t, E21.iobuf(e, D + 0x400, pl)]) == 0, f'stage 2 type {t:#x} returns 0')
        return [(o[2][0] << 8 | o[2][1], P(o[2][2:])) for o in e.out[n:]]

    info = lambda khz, name: (0x8012, [(1, 0, 1), (2, 2, station(khz, name))])
    check(req(0x8009, fv(1, 1) + fv(2, 103200)) == [(0x800a, [(1, 0, 0), (2, 0, 1)]), info(103200, b'N-JOY')], 'tune -> response + station info')
    check(e.files['/ramdisk/sdmods/aa_radio.req'] == b'1 tune 103200\n', 'request file for the tuner bridge: %r' % e.files.get('/ramdisk/sdmods/aa_radio.req'))
    check(req(0x8009, fv(1, 1) + fv(2, 999)) == [(0x800a, [(1, 0, 0), (2, 0, 1)]), info(103200, b'N-JOY')], 'tune out of band keeps the station')
    check(req(0x8003, fv(1, 1) + fv(2, 1) + fv(3, 0)) == [(0x8004, [(1, 0, 0), (2, 0, 1)]), info(103300, b'')], 'step up 100 kHz')
    check(req(0x8005, fv(1, 1) + fv(2, 1) + fv(3, 0)) == [(0x8006, [(1, 0, 0), (2, 0, 1)]), info(89100, b'WDR 2 Suedwestfalen')], 'seek up wraps to the lowest station')
    check(req(0x8005, fv(1, 1) + fv(2, 0) + fv(3, 0))[1] == info(103200, b'N-JOY'), 'seek down wraps to the highest station')
    check(req(0x8005, fv(1, 1) + fv(2, 0) + fv(3, 0))[1] == info(92600, b'NDR 2'), 'seek down to the next lower station')
    check(req(0x800b, fv(1, 1)) == [(0x800c, [(1, 0, 0), (2, 0, 1), (3, 0, 1)] + [(4, 2, station(k, n)) for k, n in
          ((92600, b'NDR 2'), (103200, b'N-JOY'), (89100, b'WDR 2 Suedwestfalen'))])], 'program list response')
    check(req(0x8002, fv(1, 1)) == [(0x8001, [(1, 0, 0), (2, 0, 1), (3, 2, station(92600, b'NDR 2'))])], 'select active radio')
    check(req(0x8007, fv(1, 1) + fv(2, 1) + fv(3, 1) + fv(4, 0)) == [(0x8008, [(1, 0, 0), (2, 0, 1), (3, 0, 0)])], 'scan: not started')
    check(req(0x800e, fv(1, 1)) == [(0x800f, [(1, 0, 0), (2, 0, 1)])], 'cancel')
    check(req(0x8010, fv(1, 1) + fv(2, 50)) == [(0x8011, [(1, 0, 0), (2, 0, 1), (3, 0, 100)])], 'channel spacing stays 100')
    check(req(0x8013, fv(1, 1) + fv(2, 1)) == [(0x8014, [(1, 0, 0), (2, 0, 1), (3, 0, 1)])], 'mute')
    check(req(0x8015, fv(1, 1)) == [(0x8016, [(1, 0, 0), (2, 0, 1)])], 'traffic update: empty')
    check(req(0x8017, b'') == [(0x8018, [(1, 0, 0), (2, 0, 1)])], 'radio source')
    check(req(0x801e, fv(1, 1) + fv(2, 92600)) == [] and req(0x8009, b'\xff\xff') == [(0x800a, [(1, 0, 0), (2, 0, 1)]), info(92600, b'NDR 2')],
          'v2/unknown: log only; malformed request: defaults')
    check(lines(e, 'Q ')[0] == 'Q tune id=1 a=103200 b=0 -> khz=103200', lines(e, 'Q ')[0])
    e.call(e.word(vt + 8), [ep, 12])
    e.uc.mem_write(ep + 4, b'\0')
    n = len(e.out)
    e.call(route, [ep, 12, 0x8017, E21.iobuf(e, D + 0x400, b'')])
    check(len(e.out) == n and lines(e, 'A ')[-1].startswith('A type=8018 len=0'), 'closed channel: nothing sent')

    # ---- RC51 radio=3: radio API v2 ----
    e = Emu2(aa, lib, base + 'radio=3\n', reg_ok_from=9, files={'/ramdisk/sdmods/card': b'/sdc1', '/sdc1/mods/config/radio.txt': LIST})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    vt = e.word(ep)
    opened, route = e.word(vt + 16), e.word(vt + 20)
    e.call(opened, [ep, 12])
    pinfo = lambda khz, name: fl(1, fl(1, fv(1, 1) + fv(2, khz))) + (fl(2, fl(1, name)) if name else b'')
    sent = [(o[2][0] << 8 | o[2][1], o[2][2:]) for o in e.out]
    check([t for t, _ in sent] == [0x8020, 0x801a, 0x801b], f'v2 on open: favorites, list, station {[hex(t) for t, _ in sent]}')
    check(sent[0][1] == b'', 'favorites empty at start')
    check(P(sent[1][1]) == [(1, 2, pinfo(k, n)) for k, n in ((92600, b'NDR 2'), (103200, b'N-JOY'), (89100, b'WDR 2 Suedwestfalen'))], 'v2 program list')
    check(P(sent[2][1]) == [(1, 2, pinfo(92600, b'NDR 2')), (2, 0, 0), (3, 0, 0)], 'v2 current station: not muted, no favorite')
    check(not [o for o in e.out if o[2][:2] == b'\x80\x19'], 'no v1 state notification with radio=3')

    def req2(t, pl):
        n = len(e.out)
        check(e.call(route, [ep, 12, t, E21.iobuf(e, D + 0x400, pl)]) == 0, f'v2 type {t:#x} returns 0')
        return [(o[2][0] << 8 | o[2][1], P(o[2][2:])) for o in e.out[n:]]

    cur = lambda khz, name, fav=0, mute=0: (0x801b, [(1, 2, pinfo(khz, name)), (2, 0, mute), (3, 0, fav)])
    sel = lambda khz: fl(1, fl(1, fv(1, 1) + fv(2, khz)))
    _r = req2(0x801e, sel(103200))
    check(_r == [(0x801f, [(1, 0, 1)]), cur(103200, b'N-JOY')], 'v2 tune -> SUCCESS + station')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'tune 103200\n'), 'v2 tune in request file')
    # ---- RC62: session ended (MessageRouter::shutdown cleared +0x4fc): nothing reaches the lib ----
    e.uc.mem_write(B.GAL + 0x4fc, b'\0\0\0\0')
    n, old = len(e.out), e.old
    check(req2(0x801c, fv(1, 1)) == [] and req2(0x801c, fv(1, 0)) == [], 'rc62: router shut down -> no send')
    check(e.old == old, 'rc62: MessageRouter::queueOutgoing (would crash on 0+0x808) never called')
    dl = lines(e, 'D ')
    check(len(dl) == 1 and dl[0] == 'D type=801d not sent: session ended (router shut down)', f'rc62: one D line per session {dl}')
    e.uc.mem_write(B.GAL + 0x4fc, struct.pack('<I', CM))
    check(req2(0x801c, fv(1, 0)) == [(0x801d, [(1, 0, 0)])], 'rc62: router back -> answered again')
    lib_plt = e.word(LIB + 0x6c0a8), e.word(LIB + 0x6c0b0)
    check(lib_plt == (0xe28fc600, 0xe5bcf59c), 'rc62: PLT stub words as checked in radio_cm %r' % (lib_plt,))
    e.uc.mem_write(LIB + 0x6c0b0, struct.pack('<I', 0))
    check(req2(0x801c, fv(1, 0)) == [], 'rc62: foreign PLT stub -> no send')
    e.uc.mem_write(LIB + 0x6c0b0, struct.pack('<I', 0xe5bcf59c))
    check(req2(0x801e, sel(50000)) == [(0x801f, [(1, 0, 1)]), cur(103200, b'N-JOY')], 'v2 tune out of band keeps station')
    check(req2(0x8021, fv(1, 1)) == [(0x8020, [(1, 2, pinfo(103200, b'N-JOY'))]), cur(103200, b'N-JOY', fav=1)], 'v2 favorite add -> list + heart')
    check(req2(0x8022, fv(1, 1)) == [(0x801f, [(1, 0, 1)]), cur(89100, b'WDR 2 Suedwestfalen')], 'v2 seek up wraps')
    check(req2(0x8022, fv(1, 2)) == [(0x801f, [(1, 0, 1)]), cur(103200, b'N-JOY', fav=1)], 'v2 seek down, heart again')
    check(req2(0x8021, fv(1, 0)) == [(0x8020, []), cur(103200, b'N-JOY')], 'v2 favorite remove')
    check(req2(0x801c, fv(1, 1)) == [(0x801d, [(1, 0, 1)])], 'v2 mute')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'pause 103200\n'), 'RC53 pause request with station')
    check(req2(0x801e, sel(92600))[1] == cur(92600, b'NDR 2', mute=1), 'station info carries mute')
    r = req2(0x8023, fl(1, b'scan_fm'))
    check([t for t, _ in r] == [0x8020, 0x801a, 0x801b] and 'Q action=scan_fm' in lines(e, 'Q '), f'v2 search: favorites + list again, action logged {lines(e, "Q ")[-2:]}')
    check(req2(0x8009, fv(1, 1) + fv(2, 103200)) == [] and req2(0x801e, b'\xff') [0] == (0x801f, [(1, 0, 1)]), 'v1 id ignored, malformed v2 tune answered')
    # ---- RC52: AM band, favorites = VW presets (aa_radio.fav), frequency search ----
    e = Emu2(aa, lib, base + 'radio=3\n', reg_ok_from=9, files={
        '/ramdisk/sdmods/aa_radio.list': b'92600 NDR 2\n103200 N-JOY\n1440 RTL AM\n549 DLF MW\n',
        '/ramdisk/sdmods/aa_radio.fav': b'103200 N-JOY\n1440 RTL AM\n'})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    vt = e.word(ep)
    opened, route = e.word(vt + 16), e.word(vt + 20)
    e.call(opened, [ep, 12])
    sent = [(o[2][0] << 8 | o[2][1], P(o[2][2:])) for o in e.out]
    check(sent[0] == (0x8020, [(1, 2, pinfo(103200, b'N-JOY')), (1, 2, pinfo(1440, b'RTL AM'))]), f'RC52 favorites from the VW presets {sent[0]}')
    check(sent[1] == (0x801a, [(1, 2, pinfo(k, n)) for k, n in ((92600, b'NDR 2'), (103200, b'N-JOY'), (1440, b'RTL AM'), (549, b'DLF MW'))]), 'RC52 list with AM stations')
    check('S favorites=2 from=/ramdisk/sdmods/aa_radio.fav' in lines(e, 'S '), lines(e, 'S '))
    check(req2(0x801e, sel(1440)) == [(0x801f, [(1, 0, 1)]), cur(1440, b'RTL AM', fav=1)], 'RC52 AM tune, heart from the VW preset')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'tune 1440\n'), 'RC52 AM tune in request file')
    check(req2(0x8022, fv(1, 1)) == [(0x801f, [(1, 0, 1)]), cur(549, b'DLF MW')], 'RC52 seek up stays in AM (wraps to 549)')
    check(req2(0x8022, fv(1, 1)) == [(0x801f, [(1, 0, 1)]), cur(1440, b'RTL AM', fav=1)], 'RC52 seek up AM again')
    check(req2(0x8021, fv(1, 0)) == [(0x8020, [(1, 2, pinfo(103200, b'N-JOY'))]), cur(1440, b'RTL AM')], 'RC52 remove favorite')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'unfav 1440\n'), 'RC52 unfav request for the VW preset')
    check(req2(0x801e, sel(92600))[1] == cur(92600, b'NDR 2'), 'RC52 tune NDR 2: old fav file is not read back within 5 s')
    _r = req2(0x8021, fv(1, 1))
    check(_r == [(0x8020, [(1, 2, pinfo(103200, b'N-JOY')), (1, 2, pinfo(92600, b'NDR 2'))]), cur(92600, b'NDR 2', fav=1)], f'RC52 add favorite {_r}')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'fav 92600\n'), 'RC52 fav request for the VW preset')
    r = req2(0x8023, fl(1, b'98,4'))
    check([t for t, _ in r] == [0x8020, 0x801a, 0x801b] and r[2] == cur(98400, b''), f'RC52 search "98,4" tunes 98.4 MHz {r[-1:]}')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'tune 98400\n'), 'RC52 search tune in request file')
    r = req2(0x8023, fl(1, b'1008'))
    check(r[2] == cur(1008, b''), 'RC52 search "1008" tunes AM 1008 kHz')
    for i in range(20):
        req2(0x801e, sel(103200)); req2(0x8021, fv(1, 1)); req2(0x8022, fv(1, 2)); req2(0x8021, fv(1, 1))
    check(len(req2(0x801a, b'')) == 0, 'unknown type ignored after many toggles')
    r = req2(0x8023, fl(1, b'scan_am'))
    check(len(P(e.out[-3][2][2:])) <= 16, 'RC52 at most 16 favorites')
    # ---- RC53: VW state file at open, play request, radio=4 frequency step ----
    e = Emu2(aa, lib, base + 'radio=4\n', reg_ok_from=9, files={
        '/ramdisk/sdmods/aa_radio.list': b'92600 NDR 2\n103200 N-JOY\n1440 RTL AM\n',
        '/ramdisk/sdmods/aa_radio.state': b'0 104700\n'})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    vt = e.word(ep)
    opened, route = e.word(vt + 16), e.word(vt + 20)
    e.call(opened, [ep, 12])
    sent = [(o[2][0] << 8 | o[2][1], P(o[2][2:])) for o in e.out]
    check(sent[-1] == cur(92600, b'NDR 2', mute=1), f'RC53 VW radio off -> AA shows paused {sent[-1]}')
    check([l for l in lines(e, 'V ') if 'playing=0 khz=104700 -> muted=1' in l], lines(e, 'V '))
    check(req2(0x801c, fv(1, 0)) == [(0x801d, [(1, 0, 0)])], 'RC53 play answered not muted')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'play 92600\n'), 'RC53 play request with station')
    check(req2(0x8022, fv(1, 1)) == [(0x801f, [(1, 0, 1)]), cur(92700, b'')], 'RC53 radio=4 step up 100 kHz')
    check(req2(0x8022, fv(1, 2))[1] == cur(92600, b'NDR 2'), 'RC53 step down back to NDR 2')
    req2(0x801e, sel(108000))
    check(req2(0x8022, fv(1, 1))[1] == cur(87500, b''), 'RC53 step wraps 108.0 -> 87.5')
    check(req2(0x8022, fv(1, 2))[1] == cur(108000, b''), 'RC53 step wraps 87.5 -> 108.0')
    req2(0x801e, sel(98450))
    check(req2(0x8022, fv(1, 1))[1] == cur(98600, b''), 'RC53 step snaps 98.45 onto the raster, then up')
    req2(0x801e, sel(1440))
    check(req2(0x8022, fv(1, 1))[1] == cur(1449, b''), 'RC53 AM step 9 kHz')
    req2(0x801e, sel(1602))
    check(req2(0x8022, fv(1, 1))[1] == cur(531, b''), 'RC53 AM wraps 1602 -> 531')
    check(e.files['/ramdisk/sdmods/aa_radio.req'].endswith(b'tune 531\n'), 'RC53 step tunes the VW radio')
    # VW radio playing: AA shows playing and the VW station
    e = Emu2(aa, lib, base + 'radio=3\n', reg_ok_from=9, files={
        '/ramdisk/sdmods/aa_radio.list': b'92600 NDR 2\n103200 N-JOY\n',
        '/ramdisk/sdmods/aa_radio.state': b'1 103200\n'})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    vt = e.word(ep)
    opened, route = e.word(vt + 16), e.word(vt + 20)
    e.call(opened, [ep, 12])
    sent = [(o[2][0] << 8 | o[2][1], P(o[2][2:])) for o in e.out]
    check(sent[-1] == cur(103200, b'N-JOY'), f'RC53 VW radio playing N-JOY -> AA playing N-JOY {sent[-1]}')
    check(req2(0x8022, fv(1, 1))[1] == cur(92600, b'NDR 2'), 'RC53 radio=3 arrows still jump stations')
    # no list at all: band start, empty program list, still answers
    e = Emu2(aa, lib, base + 'radio=2\n', reg_ok_from=9)
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    e.call(e.word(e.word(ep) + 16), [ep, 12])
    check(P(e.out[0][2][2:]) == [(1, 0, 1), (2, 0, 0), (3, 0, 1), (4, 2, station(87500, b''))] and lines(e, 'S ')[-1] == 'S stations=0 from=- cur=87500',
          'no station file: state with 87.5 MHz, empty list')
    # RAM list from the HMI bridge wins over the card
    e = Emu2(aa, lib, base + 'radio=2\n', reg_ok_from=9, files={'/ramdisk/sdmods/aa_radio.list': b'104300 1LIVE\n', '/ramdisk/sdmods/card': b'/sdc1', '/sdc1/mods/aa/radio.txt': LIST})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    e.call(e.word(e.word(ep) + 16), [ep, 12])
    check(lines(e, 'S ')[-1] == 'S stations=1 from=/ramdisk/sdmods/aa_radio.list cur=104300', lines(e, 'S '))
    # radio=1 stays a pure logger
    e = Emu2(aa, lib, base + 'radio=1\n', reg_ok_from=9)
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    e.call(e.word(e.word(ep) + 16), [ep, 12])
    e.call(e.word(e.word(ep) + 20), [ep, 12, 0x8017, E21.iobuf(e, B.DATA + 0x400, b'')])
    check(not e.out and not lines(e, 'A '), 'radio=1: logger only, nothing sent')

    # ---- RC34: receiver rebuilt at the same address -> everything registers again ----
    e = Emu(aa, lib, 'navtrace=1\nphonetrace=1\nmedia=1\nradio=2\ncmedia=1\n', reg_ok_from=9)
    e.site()
    first = [c[3] for c in e.calls if c[0] == 'register' and c[4]]
    e.site()
    check([c[3] for c in e.calls if c[0] == 'register' and c[4]] == first and len(first) == 5, f'same receiver started twice: no second registration {first}')
    e.uc.mem_write(B.GAL + 0x100, b'\0' * 0x400)          # new object at the old address
    e.site()
    again = [c[3] for c in e.calls if c[0] == 'register' and c[4]]
    check(again == first + first, f'rebuilt receiver: all five services registered again {again}')
    # ---- RC35: video sink (service 1) wrapper, phone message 0x8011 ----
    VS = B.DATA + 0x900
    def vs(cfg, files=None):
        e = Emu2(aa, lib, base + cfg, reg_ok_from=9, files=files or {})
        e.vcalls = []
        def orig(uc, a, sz, _):
            e.vcalls.append(e.reg(2) & 0xffff)
            e.ret(0x55)
        e.uc.hook_add(B.UC_HOOK_CODE, orig, begin=LIB + 0x7e904, end=LIB + 0x7e904)
        e.uc.mem_write(VS, struct.pack('<IIII', LIB + 0x117358, 0x0101, B.GAL, 1))
        e.uc.mem_write(B.GAL + 0x100 + 4, struct.pack('<I', VS))
        e.site()
        return e
    def vroute(e, typ, body):
        return e.call(e.word(e.word(VS) + 20), [VS, 1, typ, E21.iobuf(e, B.DATA + 0x400, body)])
    body = bytes(range(256)) * 2 + bytes(219)                     # 731 bytes like the device
    e = vs('touch=1\n')
    check(e.word(VS) == LIB + 0x117358, 'huui off: video sink untouched')
    e = vs('huui=1\n')
    vt = e.word(VS)
    check(vt != LIB + 0x117358 and all(e.word(vt - 8 + 4 * i) == e.word(LIB + 0x117350 + 4 * i) for i in range(18) if i != 7), 'huui=1: vtable copy, only route replaced')
    check(vroute(e, 0x8011, body) == 0x55 and e.vcalls == [0x8011] and not e.out, 'huui=1: logged and passed on to the lib')
    hl = [l for l in e.log.decode().splitlines() if ' H ' in l and l[0] != '#']
    check(hl[0].endswith('H ch=1 type=8011 len=731 reply=0') and len(hl) == 9 and hl[1].split()[-1] == body[:96].hex() and hl[8].split()[-2:] == ['672', body[672:].hex()], f'huui=1: full payload in the log {hl[:2]}')
    check(vroute(e, 0x8000, b'\x08\x03') == 0x55 and e.vcalls == [0x8011, 0x8000], 'other video messages go to the lib')
    e.site()
    check(e.word(VS) == vt, 'second start: no second wrap')
    e = vs('huui=2\n')
    check(vroute(e, 0x8011, body) == 0 and not e.vcalls and e.out == [(B.GAL, 1, b'\x80\x12')], f'huui=2: empty 0x8012 sent, lib not called {e.out}')
    check(e.files.get('/ramdisk/sdmods/aa6_huui') == b'1', 'huui=2: mark set')
    e.clock += 6_000_000_000
    check(vroute(e, 0, b'\0' * 8) == 0x55 and e.files['/ramdisk/sdmods/aa6_huui'] == b'0', 'video still running 6 s later: mark cleared')
    check(vroute(e, 0x8011, body) == 0 and len(e.out) == 2, 'next request is answered again')
    check(vroute(e, 0x8011, body) == 0x55 and len(e.out) == 2, 'request while the last reply is unconfirmed: no reply, lib answers')
    e = vs('huui=2\n', files={'/ramdisk/sdmods/aa6_huui': b'1'})
    check(vroute(e, 0x8011, body) == 0x55 and not e.out, 'mark left by a dead session: no reply until reboot')
    # ---- RC36: protocol trace ----
    raw = lambda e: e.log.decode().splitlines()
    def tl(e, d):
        need = {'E': ' obj=', 'B': ' eps=', 'N': ' count='}.get(d, ' ch=')
        return [l for l in raw(e) if len(l.split()) > 1 and l.split()[1] == d and need in l]
    e = Emu2(aa, lib, base + 'radio=2\ncmedia=1\ntrace=1\n', reg_ok_from=9, files={'/ramdisk/sdmods/card': b'/sdc1', '/sdc1/mods/aa/radio.txt': LIST})
    e.site()
    regs = [c for c in e.calls if c[0] == 'register' and c[4]]
    rep, rid = regs[0][2], regs[0][3]
    check(len(tl(e, 'E')) == len(regs) and tl(e, 'B')[-1].endswith(f'eps={len(regs)}'), f'trace: every registered endpoint wrapped {tl(e, "E")} {tl(e, "B")}')
    tvt = e.word(rep)
    check(e.word(tvt + 20) == S['tr_route'], 'trace: route slot of the radio endpoint replaced')
    e.call(e.word(tvt + 16), [rep, rid])                         # onChannelOpened through the copy
    n0 = len(e.out)
    check(e.call(e.word(tvt + 20), [rep, rid, 0x8017, E21.iobuf(e, B.DATA + 0x400, b'\x08\x01')]) == 0 and len(e.out) == n0 + 1, 'trace: message reaches the module behind the wrapper')
    check(tl(e, '<')[-1].endswith(f'< ch={rid} type=8017 len=2 #1') and raw(e)[-1 - [l.startswith('  hex 0 0801') for l in raw(e)][::-1].index(True)] == '  hex 0 0801', f'trace: incoming line with payload {tl(e, "<")}')
    for i in range(40):
        e.call(e.word(tvt + 20), [rep, rid, 0x8017, E21.iobuf(e, B.DATA + 0x400, b'\x08\x01')])
    got = [l for l in tl(e, '<') if 'type=8017' in l]
    check(len(got) == 30 and got[2].endswith('#3') and got[3].endswith('#4 hex=0801') and got[-1].endswith('#30 hex=0801'), f'trace: 3 full, 27 short, then counted {len(got)}')
    ne = len(tl(e, 'E'))
    e.site()
    check(len(tl(e, 'E')) == ne and [l for l in tl(e, 'N') if l.endswith(f'N < ch={rid} type=8017 count=41')], f'trace: second start keeps the wrappers, counter line {tl(e, "N")}')
    e.uc.mem_write(B.GAL + 0x100, b'\0' * 0x400)                 # receiver rebuilt
    e.site()
    rep2 = [c for c in e.calls if c[0] == 'register' and c[4]][len(regs)][2]
    check(len(tl(e, 'E')) == 2 * ne and e.word(e.word(rep2) + 20) == S['tr_route'], 'trace: rebuilt receiver wrapped again')
    # video sink: trace on top of the huui wrapper, no loop
    def vs2(cfg):
        e = Emu2(aa, lib, base + cfg, reg_ok_from=9)
        e.vcalls = []
        def orig(uc, a, sz, _):
            e.vcalls.append(e.reg(2) & 0xffff)
            e.ret(0x55)
        e.uc.hook_add(B.UC_HOOK_CODE, orig, begin=LIB + 0x7e904, end=LIB + 0x7e904)
        e.uc.mem_write(VS, struct.pack('<IIII', LIB + 0x117358, 0x0101, B.GAL, 1))
        e.uc.mem_write(B.GAL + 0x100 + 4, struct.pack('<I', VS))
        e.site()
        return e
    e = vs2('huui=2\ntrace=1\n')
    check(e.word(e.word(VS) + 20) == S['tr_route'], 'trace + huui: trace is the outer wrapper')
    check(vroute(e, 0x8011, body) == 0 and e.out == [(B.GAL, 1, b'\x80\x12')] and not e.vcalls, 'trace + huui: 0x8011 still answered')
    hx = [l for l in raw(e) if l.startswith('  hex ')]
    check(tl(e, '<')[-1].endswith('< ch=1 type=8011 len=731 #1') and len(hx) == 8 and hx[0] == '  hex 0 ' + body[:96].hex(), f'trace: 0x8011 payload in aatrace {tl(e, "<")} {len(hx)}')
    e.site(); e.site()
    check(vroute(e, 0x8000, b'\x08\x03') == 0x55 and e.vcalls == [0x8000], 'trace + huui: later starts do not stack wrappers')
    e = vs2('trace=1\n')
    check(vroute(e, 0x8011, body) == 0x55 and e.vcalls == [0x8011] and tl(e, '<'), 'trace alone: logged, lib handles the message')
    e = vs2('huui=2\n')
    check(not tl(e, '<') and not tl(e, 'E'), 'trace off: nothing wrapped by the trace')
    # ---- RC46: new card layout (mods/config), old paths as fallback ----
    e = Emu2(aa, lib, base + 'radio=2\n', reg_ok_from=9, files={'/ramdisk/sdmods/card': b'/sdc2\n', '/sdc2/mods/config/radio.txt': b'88.8 NEU\n', '/sdc2/mods/aa/radio.txt': LIST})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    e.call(e.word(e.word(ep) + 16), [ep, 12])
    check(lines(e, 'S ')[-1] == 'S stations=1 from=/mods/config/radio.txt cur=88800', f'rc46: mods/config/radio.txt wins {lines(e, "S ")}')
    e = Emu2(aa, lib, base + 'radio=2\n', reg_ok_from=9, files={'/ramdisk/sdmods/card': b'/sdc1'})
    e.site()
    ep = [c for c in e.calls if c[0] == 'register' and c[4]][0][2]
    e.call(e.word(e.word(ep) + 16), [ep, 12])
    check(lines(e, 'S ')[-1].startswith('S stations=0 from=- '), f'rc46: no list on either path {lines(e, "S ")}')
    order = ['/ramdisk/sdmods/aa.cfg'] + [f'/sdc{n}/mods/{d}/aa.cfg' for d in ('config', 'aa') for n in (1, 2, 0)]
    for i, pth in enumerate(order):
        class EC(Emu):
            cfg_path = pth
        e = EC(aa, lib, base + 'radio=1\n', reg_ok_from=9)
        e.site()
        tried = [c[1] for c in e.calls if c[0] == 'open' and c[1].endswith('aa.cfg')]
        check(tried[:i + 1] == order[:i + 1] and [c for c in e.calls if c[0] == 'register' and c[4]], f'rc46: aa.cfg from {pth}: {tried}')
    print(f'emu_radio: {B.checks} checks OK')


if __name__ == '__main__':
    main()

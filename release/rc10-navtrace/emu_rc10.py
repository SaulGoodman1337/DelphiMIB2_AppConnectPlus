#!/usr/bin/env python3
"""Emulates the RC10 nav trace inside the real RC10 binary (unicorn, ARMv7),
with the real libautoreceiver.so.1 mapped next to it.

Usage: emu_rc10.py AndroidAuto.RC10-NavTrace libautoreceiver.so.1

Runs the patched call site 0x11eb94 (bl GalReceiver::start -> nav_gal_start)
for navtrace=0/1/2 and with a broken vtable, then drives the registered
endpoint through the OEM vtable (onChannelOpened/Closed run as real library
code), calls the callback object like NavigationStatusEndpoint does, and runs
the logger thread for two rounds. libc/PLT calls are mocked. Host-only;
nothing runs on the head unit. Needs: pip install unicorn
"""
import re
import struct
import sys
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_ARM, UC_HOOK_CODE
from unicorn.arm_const import (UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3,
                               UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_PC, UC_ARM_REG_CPSR)

LIB = 0x40000000
STACK, HEAP, STOP, DATA = 0x800000, 0x900000, 0x700000, 0xa00000
GAL = 0xa08000
R = [UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3]

NEW, GAL_START, REGISTER = 0x10513c, 0x104aac, 0x104df4
OPEN, READ, CLOSE = 0x1048c0, 0x104b30, 0x104d64
CLOCK, WRITE, SNPRINTF, DELAY, PTHREAD = 0x1048b4, 0x104d04, 0x104af4, 0x104adc, 0x104cf8
GOT_BT = 0x176520
NAV_PTR, HOOK = 0x176f94, 0x11eb94
L_START, L_VT = 0x7fe30, 0x117168
# AA PLT -> libautoreceiver: ProtocolEndpointBase::onChannelOpened/Closed/mayOpenChannel
PLT_LIB = {0x104914: 0x82834, 0x104bc0: 0x82850, 0x104ff8: 0x82844}


def u32(b, o=0):
    return struct.unpack_from('<I', b, o)[0]


def load(uc, d, base, mapped):
    phoff, n = u32(d, 0x1c), struct.unpack_from('<H', d, 0x2c)[0]
    for i in range(n):
        t, off, va, _, fs, ms, _, _ = struct.unpack_from('<8I', d, phoff + 32 * i)
        if t != 1:
            continue
        lo, hi = (base + va) & ~0xfff, (base + va + ms + 0xfff) & ~0xfff
        for pg in range(lo, hi, 0x1000):
            if pg not in mapped:
                uc.mem_map(pg, 0x1000)
                mapped.add(pg)
        uc.mem_write(base + va, d[off:off + fs])


def dynsyms(d):
    """[(name, value, shndx)] of the dynamic symbol table."""
    shoff, shnum = u32(d, 0x20), struct.unpack_from('<H', d, 0x30)[0]
    sh = [struct.unpack_from('<10I', d, shoff + 40 * i) for i in range(shnum)]
    ds = [s for s in sh if s[1] == 11][0]
    st = sh[ds[6]]
    out = []
    for o in range(ds[4], ds[4] + ds[5], 16):
        nm, val, _, _, _, shndx = struct.unpack_from('<IIIBBH', d, o)
        e = d.index(b'\0', st[4] + nm)
        out.append((d[st[4] + nm:e].decode(), val, shndx))
    return sh, out


def canonical(aa):
    """Executable symbols that win over the library, like the dynamic linker
    does: undefined but with a value (address-taken PLT entry)."""
    return {n: v for n, v, shndx in dynsyms(aa)[1] if shndx == 0 and v}


def relocate(uc, d, base, exe):
    """R_ARM_RELATIVE and R_ARM_ABS32/GLOB_DAT; executable symbols first."""
    sh, syms = dynsyms(d)
    for s in sh:
        if s[1] != 9:
            continue
        for o in range(s[4], s[4] + s[5], 8):
            r_off, info = struct.unpack_from('<II', d, o)
            typ, si = info & 0xff, info >> 8
            if typ == 23:
                uc.mem_write(base + r_off, struct.pack('<I', (u32(bytes(uc.mem_read(base + r_off, 4))) + base) & 0xffffffff))
            elif typ in (2, 21):
                name, val, shndx = syms[si]
                if name in exe:
                    uc.mem_write(base + r_off, struct.pack('<I', exe[name]))
                elif shndx:
                    uc.mem_write(base + r_off, struct.pack('<I', base + val))


class Emu:
    def __init__(self, aa, lib, cfg, break_vt=False, reg_ok_from=10):
        self.uc = uc = Uc(UC_ARCH_ARM, UC_MODE_ARM)
        mapped = set()
        load(uc, aa, 0, mapped)
        load(uc, lib, LIB, mapped)
        relocate(uc, lib, LIB, canonical(aa))
        for a, n in ((STACK - 0x10000, 0x20000), (HEAP, 0x40000), (STOP, 0x1000), (DATA, 0x10000)):
            uc.mem_map(a, n)
        uc.mem_write(GOT_BT, struct.pack('<I', LIB + 0x116f80))
        if break_vt:
            uc.mem_write(LIB + L_VT + 4 * 7, struct.pack('<I', 0))
        self.cfg, self.reg_ok_from = cfg.encode(), reg_ok_from
        self.calls, self.log, self.heap, self.clock, self.delays = [], b'', HEAP, 5_000_000_000, 0
        self.max_delays = None
        uc.hook_add(UC_HOOK_CODE, self.mock, begin=0x104000, end=0x106fff)
        uc.hook_add(UC_HOOK_CODE, self.lib_start, begin=LIB + L_START, end=LIB + L_START)

    def reg(self, i):
        return self.uc.reg_read(R[i])

    def word(self, a):
        return u32(bytes(self.uc.mem_read(a, 4)))

    def cstr(self, a):
        s = b''
        while True:
            c = bytes(self.uc.mem_read(a, 1))
            if c == b'\0':
                return s.decode('latin-1')
            s += c
            a += 1

    def ret(self, val):
        self.uc.reg_write(UC_ARM_REG_R0, val & 0xffffffff)
        self.uc.reg_write(UC_ARM_REG_PC, self.uc.reg_read(UC_ARM_REG_LR))

    def printf(self, fmt, first, sp):
        args = [first] + [self.word(sp + 4 * i) for i in range(8)]
        it = iter(args)

        def conv(m):
            v = next(it)
            w, c = m.group(1), m.group(2)
            if c == 'd':
                v = v - (1 << 32) if v & 0x80000000 else v
                return str(v)
            if c == 'u':
                return str(v).rjust(int(w), '0') if w else str(v)
            if c == 'x':
                return '%x' % v
            return self.cstr(v)
        return re.sub(r'%(0\d+)?([dusx])', conv, fmt)

    def mock(self, uc, addr, size, _):
        r = self.reg
        sp = uc.reg_read(UC_ARM_REG_SP)
        if addr == NEW:
            a = self.heap
            self.heap += (r(0) + 15) & ~7
            self.calls.append(('new', r(0), a))
            return self.ret(a)
        if addr == GAL_START:
            self.calls.append(('gal_start', r(0)))
            return self.ret(0x77)
        if addr == REGISTER:
            ep = r(1)
            sid = self.word(ep + 0xc)
            self.calls.append(('register', r(0), ep, sid))
            return self.ret(1 if sid >= self.reg_ok_from else 0)
        if addr == OPEN:
            p = self.cstr(r(0))
            self.calls.append(('open', p, r(1), r(2)))
            if p == '/ramdisk/sdmods/aa.cfg' and self.cfg:
                self.pos = 0
                return self.ret(3)
            if p.endswith('.log'):
                return self.ret(9)
            return self.ret(-1)
        if addr == READ:
            n = min(r(2), len(self.cfg) - self.pos)
            uc.mem_write(r(1), self.cfg[self.pos:self.pos + n])
            self.pos += n
            return self.ret(n)
        if addr == CLOSE:
            return self.ret(0)
        if addr == PTHREAD:
            self.calls.append(('thread', r(2), r(3)))
            uc.mem_write(r(0), struct.pack('<I', 42))
            return self.ret(0)
        if addr == CLOCK:
            assert r(0) == 2
            self.clock += 1_234_567
            uc.mem_write(r(1), struct.pack('<II', self.clock // 10**9, self.clock % 10**9))
            return self.ret(0)
        if addr == SNPRINTF:
            text = self.printf(self.cstr(r(2)), r(3), sp).encode('latin-1')
            uc.mem_write(r(0), text[:r(1) - 1] + b'\0')
            return self.ret(len(text))
        if addr == WRITE:
            assert r(0) == 9
            self.log += bytes(uc.mem_read(r(1), r(2)))
            return self.ret(r(2))
        if addr == DELAY:
            assert r(0) == 200
            self.delays += 1
            if self.max_delays and self.delays >= self.max_delays:
                uc.emu_stop()
            return self.ret(0)
        if addr in PLT_LIB:                       # imported OEM function: run the library code
            uc.reg_write(UC_ARM_REG_PC, LIB + PLT_LIB[addr])
            return
        raise AssertionError(f'unexpected PLT call {addr:#x}')

    def lib_start(self, uc, addr, size, _):
        self.calls.append(('nav_start', self.reg(0), uc.mem_read(self.reg(0) + 4, 1)[0]))
        self.ret(0)

    def call(self, fn, args, stack=()):
        uc = self.uc
        uc.reg_write(UC_ARM_REG_CPSR, 0x10)   # user mode first: SP is banked
        sp = STACK - 0x800
        for i, v in enumerate(stack):
            uc.mem_write(sp + 4 * i, struct.pack('<I', v & 0xffffffff))
        for i, v in enumerate(args):
            uc.reg_write(R[i], v & 0xffffffff)
        uc.reg_write(UC_ARM_REG_SP, sp)
        uc.reg_write(UC_ARM_REG_LR, STOP)
        uc.emu_start(fn, STOP, count=500000)
        return uc.reg_read(UC_ARM_REG_R0)

    def site(self):
        """Executes the patched ARM instruction 0x11eb94 with r0 = GalReceiver*."""
        uc = self.uc
        uc.reg_write(UC_ARM_REG_CPSR, 0x10)   # user mode first: SP is banked
        uc.reg_write(UC_ARM_REG_R0, GAL)
        uc.reg_write(UC_ARM_REG_SP, STACK - 0x800)
        uc.emu_start(HOOK, HOOK + 4, count=500000)
        return uc.reg_read(UC_ARM_REG_R0)

    def string(self, at, text):
        """Dinkum std::string (0x1c): +4 buffer or pointer, +0x14 size, +0x18 capacity."""
        b = text.encode()
        if len(b) <= 15:
            body = b + b'\0' * (16 - len(b))
            cap = 15
        else:
            self.uc.mem_write(at + 0x100, b + b'\0')
            body = struct.pack('<I', at + 0x100) + b'\0' * 12
            cap = len(b)
        self.uc.mem_write(at, b'\0' * 4 + body + struct.pack('<II', len(b), cap))
        return at


checks = 0


def check(c, what):
    global checks
    checks += 1
    if not c:
        raise AssertionError('FAILED: ' + what)


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()

    # navtrace=0 (also: no config file at all) -> exactly RC9: only GalReceiver::start
    for cfg in ('navtrace=0\n', ''):
        e = Emu(aa, lib, cfg)
        check(e.site() == 0x77, 'return value passed through')
        kinds = [c[0] for c in e.calls if c[0] != 'open' or c[1].endswith('.log')]
        check(kinds == ['gal_start'] and e.calls[-1] == ('gal_start', GAL), f'navtrace off: {e.calls}')
        check(e.word(NAV_PTR) == 0, 'no state when off')

    # navtrace=1
    e = Emu(aa, lib, 'navtrace=1\n')
    check(e.site() == 0x77, 'nav: return value')
    opens = [c for c in e.calls if c[0] == 'open' and c[1].endswith('.log')]
    check(opens == [('open', '/sdc1/mods/aa/nav.log', 0x109, 0o644)], f'log open {opens}')
    regs = [c for c in e.calls if c[0] == 'register']
    check([c[3] for c in regs] == [9, 10] and all(c[1] == GAL for c in regs), f'register ids {regs}')
    check(e.calls[-1] == ('gal_start', GAL), 'GalReceiver::start called last')
    state = e.word(NAV_PTR)
    ep = regs[-1][2]
    thread = [c for c in e.calls if c[0] == 'thread'][0]
    check(thread[2] == state, 'thread arg = state')
    vt = e.word(ep)
    ov = [e.word(LIB + L_VT + 4 * i) for i in range(10)]
    mine = [e.word(vt - 8 + 4 * i) for i in range(10)]
    check(ov[7] == LIB + 0x805f4 and ov[9] == LIB + 0x7fef8, 'OEM vtable relocated')
    check(ov[6] == 0x104914 and ov[4] == 0x104bc0, 'base slots bound to the AA PLT like on the device')
    check(all(mine[i] == ov[i] for i in (0, 1, 2, 3, 5, 7, 8, 9)), 'vtable copy')
    check(mine[4] & 1 and mine[6] & 1 and mine[4] >> 20 == 2 and mine[6] >> 20 == 2, 'wrapped slots are Thumb RC10 code')
    f = struct.unpack('<IBBHII B3x iiiii II', bytes(e.uc.mem_read(ep, 0x30)))
    check(f[1:3] == (0, 0) and f[4] == GAL and f[5] == 10 and f[6] == 0, f'base fields {f}')
    check(f[7] == 500 and f[8:11] == (0, 0, 0) and f[11] == 2, f'nav fields {f}')
    check(e.word(f[12]) == 0x10000000, 'static refcount')
    cb = f[13]
    cbvt = e.word(cb)
    check(all(e.word(cbvt + 4 * i) & 1 for i in range(5)), 'callback vtable Thumb')

    # phone opens the channel: our slot 6 wraps the real ProtocolEndpointBase::onChannelOpened
    e.call(mine[6], [ep, 5])
    check(bytes(e.uc.mem_read(ep + 4, 2)) == b'\x01\x05', 'channel open via OEM code')
    # callbacks exactly as NavigationStatusEndpoint calls them
    e.call(e.word(cbvt + 8), [cb, 1])
    road = e.string(DATA, 'Hauptstr.')
    img = e.string(DATA + 0x400, '')
    e.call(e.word(cbvt + 0xc), [cb, road, 2, 4], stack=[img, -1, -1])
    long_road = e.string(DATA + 0x800, 'B' * 70)
    e.call(e.word(cbvt + 0xc), [cb, long_road, 0, 19], stack=[img, 90, 3])
    e.call(e.word(cbvt + 0x10), [cb, 250, 12, 250000], stack=[1])
    # logger thread: two rounds
    e.max_delays = 2
    check(thread[1] & 1 == 0, 'thread entry is ARM code (QNX starts threads in ARM state)')
    e.call(thread[1], [state])
    starts = [c for c in e.calls if c[0] == 'nav_start']
    check(starts == [('nav_start', ep, 1)], f'start sent once while open {starts}')
    lines = e.log.decode().splitlines()
    check(lines[0].startswith('# aa-nav v1'), 'header')
    body = [l.split(' ', 1)[1] for l in lines[1:]]
    want = [
        'B mode=1 lib=40000000 gal=a08000',
        'R id=10 ok=1',
        'O ch=5',
        'S 1',
        'T side=2 ev=4 ang=-1 num=-1 img=0 rlen=9 road=' + 'Hauptstr.'.encode().hex(),
        'T side=0 ev=19 ang=90 num=3 img=0 rlen=70 road=' + '42' * 64,
        'D m=250 s=12 e3=250000 u=1',
        'N start sent',
    ]
    check(body == want, 'log lines:\n' + '\n'.join(body))
    check(all(re.match(r'\d+\.\d{3} ', l) for l in lines[1:]), 'timestamps')
    # close via wrapped slot 4 -> real onChannelClosed clears +4
    e.call(mine[4], [ep, 5])
    check(e.uc.mem_read(ep + 4, 1)[0] == 0, 'channel closed via OEM code')
    # second session with the same GalReceiver: no second registration
    n_reg = len([c for c in e.calls if c[0] == 'register'])
    e.site()
    check(len([c for c in e.calls if c[0] == 'register']) == n_reg, 'no double registration')

    # navtrace=2: announce but never send start; custom log path
    e = Emu(aa, lib, 'navtrace=2\nnavtrace_log=/sdc1/nav2.log\n', reg_ok_from=9)
    e.site()
    check(any(c[:2] == ('open', '/sdc1/nav2.log') for c in e.calls), 'custom log path')
    regs = [c for c in e.calls if c[0] == 'register']
    check([c[3] for c in regs] == [9], 'first free id')
    ep = regs[0][2]
    vt = e.word(ep)
    e.call(e.word(vt - 8 + 4 * 6), [ep, 7])
    e.max_delays = 2
    e.call([c for c in e.calls if c[0] == 'thread'][0][1], [e.word(NAV_PTR)])
    check(not [c for c in e.calls if c[0] == 'nav_start'], 'mode 2 sends no start')

    # broken library vtable: logged, nothing registered, AA continues
    e = Emu(aa, lib, 'navtrace=1\n', break_vt=True)
    check(e.site() == 0x77, 'broken vtable: return value')
    check(not [c for c in e.calls if c[0] in ('register',)], 'broken vtable: no registration')
    e.max_delays = 2
    e.call([c for c in e.calls if c[0] == 'thread'][0][1], [e.word(NAV_PTR)])
    check('E vtable mismatch' in e.log.decode(), 'broken vtable logged')

    # invalid value -> off
    e = Emu(aa, lib, 'navtrace=3\n')
    e.site()
    check([c[0] for c in e.calls if c[0] != 'open'] == ['gal_start'], 'invalid value is off')

    print(f'emu_rc10: {checks} checks passed')


if __name__ == '__main__':
    main()

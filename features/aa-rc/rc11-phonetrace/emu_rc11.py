#!/usr/bin/env python3
"""Emulates the RC11 phone trace inside the real RC11 binary with the real
libautoreceiver.so.1 (unicorn, ARMv7). Builds on emu_rc10.py (Emu, mocks).

Usage: emu_rc11.py AndroidAuto.RC11-PhoneTrace libautoreceiver.so.1

Checks: phonetrace off -> no phone state; phonetrace=1 -> log file, thread,
registration with the first free ID after nav, endpoint fields, vtable copy,
channel open/close through real OEM code, then the REAL
PhoneStatusEndpoint::handlePhoneStatus is run on a synthetic PhoneStatus
object and calls our callback: log line (lengths only), every OEM allocation
freed once with the matching operator. Host-only; needs: pip install unicorn
"""
import struct
import sys
from unicorn import UC_HOOK_CODE
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import emu_rc10 as e10  # noqa: E402
from emu_rc10 import LIB, GAL, DATA, check  # noqa: E402

PHONE_PTR = 0x176fa0
L_PVT, L_HANDLE = 0x1171d8, 0x816ec
AA_GOT = {0x1761fc: '_ZdlPv', 0x176194: '_ZdaPv'}     # AndroidAuto GOT of PLT 0x104a40 / 0x104908
TRAMP = 0x60000000


def jump_slots(d):
    shoff, shnum = e10.u32(d, 0x20), struct.unpack_from('<H', d, 0x30)[0]
    sh = [struct.unpack_from('<10I', d, shoff + 40 * i) for i in range(shnum)]
    dynsym = [s for s in sh if s[1] == 11][0]
    dynstr = sh[dynsym[6]]
    out = {}
    for s in sh:
        if s[1] != 9:
            continue
        for o in range(s[4], s[4] + s[5], 8):
            r_off, info = struct.unpack_from('<II', d, o)
            if info & 0xff != 22:
                continue
            name_off = e10.u32(d, dynsym[4] + 16 * (info >> 8))
            a = dynstr[4] + name_off
            out[r_off] = d[a:d.index(b'\0', a)].decode()
    return out


def dynsyms(d):
    """name -> (st_value, st_shndx) from .dynsym."""
    shoff, shnum = e10.u32(d, 0x20), struct.unpack_from('<H', d, 0x30)[0]
    sh = [struct.unpack_from('<10I', d, shoff + 40 * i) for i in range(shnum)]
    ds = [s for s in sh if s[1] == 11][0]
    st = sh[ds[6]]
    out = {}
    for o in range(ds[4], ds[4] + ds[5], 16):
        name_off, val = struct.unpack_from('<II', d, o)
        shndx = struct.unpack_from('<H', d, o + 14)[0]
        a = st[4] + name_off
        out[d[a:d.index(b'\0', a)].decode()] = (val, shndx)
    return out


def canonical_plt(uc, aa, lib):
    """Like the device's dynamic linker: an R_ARM_ABS32/GLOB_DAT in the library
    against a symbol that the executable lists with a non-zero value (PLT
    canonical address, even if undefined there) resolves to the executable's
    address. Returns the patched library offsets."""
    exe = {n: v for n, (v, _) in dynsyms(aa).items() if v}
    shoff, shnum = e10.u32(lib, 0x20), struct.unpack_from('<H', lib, 0x30)[0]
    sh = [struct.unpack_from('<10I', lib, shoff + 40 * i) for i in range(shnum)]
    ds = [s for s in sh if s[1] == 11][0]
    st = sh[ds[6]]
    patched = []
    for s in sh:
        if s[1] != 9:
            continue
        for o in range(s[4], s[4] + s[5], 8):
            r_off, info = struct.unpack_from('<II', lib, o)
            if info & 0xff not in (2, 21):
                continue
            name_off = e10.u32(lib, ds[4] + 16 * (info >> 8))
            a = st[4] + name_off
            name = lib[a:lib.index(b'\0', a)].decode()
            if name in exe:
                uc.mem_write(LIB + r_off, struct.pack('<I', exe[name]))
                patched.append(r_off)
    return patched


class Emu(e10.Emu):
    def __init__(self, aa, lib, cfg, device_links=True, **kw):
        super().__init__(aa, lib, cfg, **kw)
        uc = self.uc
        self.patched = canonical_plt(uc, aa, lib) if device_links else []
        uc.mem_map(TRAMP, 0x10000)
        bx_lr = struct.pack('<I', 0xe12fff1e)
        self.names = {}
        for i, (got, name) in enumerate(sorted(jump_slots(lib).items())):
            t = TRAMP + 4 * i
            self.names[t] = name
            uc.mem_write(t, bx_lr)
            uc.mem_write(LIB + got, struct.pack('<I', t))
        for i, (got, name) in enumerate(sorted(AA_GOT.items())):
            t = TRAMP + 0x8000 + 4 * i      # the AndroidAuto PLT stub runs and jumps here
            self.names[t] = name
            uc.mem_write(t, bx_lr)
            uc.mem_write(got, struct.pack('<I', t))
        uc.hook_add(UC_HOOK_CODE, self.lib_import, begin=TRAMP, end=TRAMP + 0xffff)
        self.live, self.freed, self.taken = {}, [], set()

    def lib_import(self, uc, addr, size, _):
        name, r = self.names[addr], self.reg
        if name in ('_Znaj', '_Znwj'):
            a = self.heap
            self.heap += (r(0) + 15) & ~7
            self.live[a] = 'new[]' if name == '_Znaj' else 'new'
            uc.reg_write(e10.R[0], a)
            return
        if name in ('_ZdlPv', '_ZdaPv'):
            kind, p = ('new' if name == '_ZdlPv' else 'new[]'), r(0)
            assert self.live.get(p) == kind, f'{kind} delete of {p:#x} ({self.live.get(p)})'
            del self.live[p]
            self.freed.append(kind)
            return
        if name == 'memcpy':
            uc.mem_write(r(0), bytes(uc.mem_read(r(1), r(2))))
            return
        raise AssertionError(f'unexpected library import {name}')

    def mock(self, uc, addr, size, user):
        if addr == e10.REGISTER:                 # like the OEM router: a used id is refused
            ep, sid = self.reg(1), self.word(self.reg(1) + 0xc)
            self.calls.append(('register', self.reg(0), ep, sid))
            ok = sid >= self.reg_ok_from and sid not in self.taken
            if ok:
                self.taken.add(sid)
            return self.ret(1 if ok else 0)
        if 0x104908 <= addr < 0x104914 or 0x104a40 <= addr < 0x104a4c:   # PLT stub runs, jumps via GOT
            return
        return super().mock(uc, addr, size, user)


def dstring(e, at, text):
    b = text.encode('latin-1')
    if len(b) < 16:
        body, cap = b + bytes(16 - len(b)), 15
    else:
        e.uc.mem_write(at + 0x20, b + b'\0')
        body, cap = struct.pack('<I', at + 0x20) + bytes(12), len(b)
    e.uc.mem_write(at, bytes(4) + body + struct.pack('<II', len(b), cap))
    return at


def phone_status(e, calls, signal):
    ps, arr, cur = DATA + 0x4000, DATA + 0x4100, DATA + 0x4200
    for i, c in enumerate(calls):
        obj = cur; cur += 0x40
        mask, ptrs = 3, [0, 0, 0, 0]
        for k, key in enumerate(('number', 'id', 'type', 'thumb')):
            if key in c:
                ptrs[k] = dstring(e, cur, c[key]); cur += 0x20 + len(c[key]) + 8 & ~3; mask |= 4 << k
        e.uc.mem_write(obj, struct.pack('<9I', 0, c['state'], c['dur'], *ptrs, 0, mask))
        e.uc.mem_write(arr + 4 * i, struct.pack('<I', obj))
    e.uc.mem_write(ps, struct.pack('<12I', 0, arr, len(calls), *([0] * 6), signal or 0, 0,
                                   2 if signal is not None else 0))
    return ps


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()

    # off (default, explicit 0, invalid): no phone state, no phone log
    for cfg in ('', 'phonetrace=0\n', 'phonetrace=2\n', 'navtrace=1\n'):
        e = Emu(aa, lib, cfg)
        check(e.site() == 0x77, 'return value')
        check(e.word(PHONE_PTR) == 0, f'no phone state for {cfg!r}')
        check(not any(c[0] == 'open' and 'phone' in c[1] for c in e.calls), 'no phone log')

    # nav and phone on: nav gets the first free id, phone the next
    e = Emu(aa, lib, 'navtrace=1\nphonetrace=1\n', reg_ok_from=9)
    check(e.site() == 0x77, 'both: return value')
    opens = [c[1] for c in e.calls if c[0] == 'open' and c[1].endswith('.log')]
    check(opens == ['/sdc1/mods/log/nav.log', '/sdc1/mods/log/phone.log'], f'logs {opens}')
    check(all(c[1] & 1 == 0 for c in e.calls if c[0] == 'thread'), 'nav and phone thread entries are ARM')
    regs = [c for c in e.calls if c[0] == 'register']
    check([c[3] for c in regs] == [9, 9, 10], f'ids {regs}')
    check(e.calls[-1] == ('gal_start', GAL), 'GalReceiver::start last')

    # library-internal resolution (as in the older emulation) is accepted too
    e = Emu(aa, lib, 'navtrace=1\nphonetrace=1\n', device_links=False, reg_ok_from=9)
    e.site()
    check([c[3] for c in e.calls if c[0] == 'register'] == [9, 9, 10], 'lib-resolved slots accepted')

    # phone only, ids from 10 free (AA 1..8, something on 9)
    e = Emu(aa, lib, 'phonetrace=1\nphonetrace_log=/sdc1/p.log\n', reg_ok_from=10)
    e.site()
    check(any(c[:2] == ('open', '/sdc1/p.log') for c in e.calls), 'custom phone log path')
    regs = [c for c in e.calls if c[0] == 'register']
    check([c[3] for c in regs] == [9, 10] and regs[-1][1] == GAL, f'phone ids {regs}')
    ep, state = regs[-1][2], e.word(PHONE_PTR)
    check(state != 0 and e.word(e10.NAV_PTR) == 0, 'phone state only')
    f = struct.unpack('<IBBHIIB3xII', bytes(e.uc.mem_read(ep, 0x1c)))
    check(f[1:3] == (0, 0) and f[4] == GAL and f[5] == 10 and f[6] == 0, f'base fields {f}')
    check(e.word(f[7]) == 0x10000000, 'static refcount')
    cb = f[8]
    cbvt = e.word(cb)
    check(all(e.word(cbvt + 4 * i) & 1 for i in range(3)), 'callback vtable Thumb')
    vt = f[0]
    ov = [e.word(LIB + L_PVT + 4 * i) for i in range(10)]
    mine = [e.word(vt - 8 + 4 * i) for i in range(10)]
    check(ov[7] == LIB + 0x820b8 and ov[9] == LIB + 0x81604, 'OEM phone vtable relocated')
    check(ov[6] == 0x104914 and ov[4] == 0x104bc0, 'channel slots resolved to AndroidAuto PLT like on the device')
    check(all(mine[i] == ov[i] for i in (0, 1, 2, 3, 5, 7, 8, 9)) and mine[4] & 1 and mine[6] & 1, 'vtable copy')
    thread = [c for c in e.calls if c[0] == 'thread'][0]
    check(thread[2] == state, 'thread arg')
    check(all(c[1] & 1 == 0 for c in e.calls if c[0] == 'thread'), 'thread entries are ARM code (QNX ignores the Thumb bit)')

    e.call(mine[6], [ep, 6])
    check(bytes(e.uc.mem_read(ep + 4, 2)) == b'\x01\x06', 'channel open via OEM code')
    secret = '+49 170 0000000 00'
    ps = phone_status(e, [dict(state=1, dur=65, number=secret, id='Max Mustermann Langname',
                               type='mobile', thumb='P' * 300),
                          dict(state=4, dur=0, number='112')], 3)
    src = set(e.live)
    e.call(LIB + L_HANDLE, [ep, ps])            # real OEM code -> our callback
    ps = phone_status(e, [dict(state=2, dur=7)], None)
    e.call(LIB + L_HANDLE, [ep, ps])
    check(not e.live, f'leaks {e.live}')
    check(e.freed.count('new') == 3 and e.freed.count('new[]') == 2, f'frees {e.freed}')
    e.call(mine[4], [ep, 6])
    check(e.uc.mem_read(ep + 4, 1)[0] == 0, 'channel closed via OEM code')
    e.max_delays = 2
    e.call(thread[1], [state])
    lines = e.log.decode().splitlines()
    check(lines[0].startswith('# aa-phone v1'), 'header')
    body = [l.split(' ', 1)[1] for l in lines[1:]]
    want = [
        'B lib=40000000 gal=a08000',
        'R id=10 ok=1',
        'O ch=6',
        'P n=2 sig_raw=0x00000003 [st=1 dur=65 num=18 id=23 typ=6 img=300] [st=4 dur=0 num=3 id=0 typ=0 img=0]',
        'P n=1 sig_raw=',
        'C ch=6',
    ]
    check(len(body) == len(want) and all(b.startswith(w) for b, w in zip(body, want)), 'log:\n' + '\n'.join(body))
    check(body[4].endswith('[st=2 dur=7 num=0 id=0 typ=0 img=0]'), 'absent signal line')
    check(secret not in e.log.decode() and 'Muster' not in e.log.decode(), 'no phone data in log')
    check(all(l.split(' ', 1)[0].count('.') == 1 for l in lines[1:]), 'timestamps')
    n_reg = len([c for c in e.calls if c[0] == 'register'])
    e.site()
    check(len([c for c in e.calls if c[0] == 'register']) == n_reg, 'no double registration')

    # broken library vtable: logged, nothing registered
    e = Emu(aa, lib, 'phonetrace=1\n')
    e.uc.mem_write(LIB + L_PVT + 4 * 7, struct.pack('<I', 0))
    check(e.site() == 0x77, 'broken vtable: return value')
    check(not [c for c in e.calls if c[0] == 'register'], 'broken vtable: no registration')
    e.max_delays = 2
    e.call([c for c in e.calls if c[0] == 'thread'][0][1], [e.word(PHONE_PTR)])
    check('E vtable mismatch' in e.log.decode(), 'broken vtable logged')
    print(f'emu_rc11: {e10.checks} checks passed')


if __name__ == '__main__':
    main()

#!/usr/bin/env python3
"""Emulates the RC8 hooks inside the real RC8 binary image (unicorn, ARMv7).

Usage: emu_rc8.py /path/to/AndroidAuto.RC8-Config
Runs each patched ARM call site (blx -> Thumb hook -> OEM code or mock) with
mocked libc/PLT calls and checks the results. Host-only; nothing runs on the
head unit. Needs: pip install unicorn
"""
import struct
import sys
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_ARM, UC_HOOK_CODE
from unicorn.arm_const import (UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3,
                               UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_PC, UC_ARM_REG_CPSR)

OPEN, READ, CLOSE, ASSIGN = 0x1048c0, 0x104b30, 0x104d64, 0x106bcc
ADD_CONFIG, SET_CAR, SET_HU = 0x104e78, 0x120aa4, 0x120b14
STACK, HEAP = 0x800000, 0x900000
R = [UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3]


class Emu:
    def __init__(self, path, files):
        d = open(path, 'rb').read()
        self.files, self.calls = files, []
        self.uc = uc = Uc(UC_ARCH_ARM, UC_MODE_ARM)
        phoff, = struct.unpack_from('<I', d, 0x1c)
        n, = struct.unpack_from('<H', d, 0x2c)
        for i in range(n):
            t, off, va, _, fs, ms, _, _ = struct.unpack_from('<8I', d, phoff + 32 * i)
            if t != 1:
                continue
            lo, hi = va & ~0xfff, (va + ms + 0xfff) & ~0xfff
            uc.mem_map(lo, hi - lo)
            uc.mem_write(va, d[off:off + fs])
        uc.mem_map(STACK - 0x10000, 0x20000)
        uc.mem_map(HEAP, 0x10000)
        self.fd = None
        uc.hook_add(UC_HOOK_CODE, self.mock, begin=0x104000, end=0x106fff)
        uc.hook_add(UC_HOOK_CODE, self.mock, begin=0x120aa4, end=0x120b14)

    def reg(self, i):
        return self.uc.reg_read(R[i])

    def cstr(self, a):
        s = b''
        while True:
            c = self.uc.mem_read(a, 1)
            if c == b'\0':
                return s.decode()
            s += c; a += 1

    def ret(self, val):
        uc = self.uc
        uc.reg_write(UC_ARM_REG_R0, val & 0xffffffff)
        lr = uc.reg_read(UC_ARM_REG_LR)
        uc.reg_write(UC_ARM_REG_PC, lr)   # bit 0 selects Thumb, like bx lr

    def mock(self, uc, addr, size, _):
        if addr == OPEN:
            p = self.cstr(self.reg(0))
            self.calls.append(('open', p))
            if p in self.files:
                self.fd, self.pos = p, 0
                return self.ret(3)
            return self.ret(-1)
        if addr == READ:
            data = self.files[self.fd].encode()
            n = min(self.reg(2), len(data) - self.pos, 5)
            uc.mem_write(self.reg(1), data[self.pos:self.pos + n]); self.pos += n
            return self.ret(n)
        if addr == CLOSE:
            return self.ret(0)
        if addr == ASSIGN:
            self.calls.append(('assign', self.reg(0), self.cstr(self.reg(1))))
            return self.ret(self.reg(0))
        if addr == ADD_CONFIG:
            sp = uc.reg_read(UC_ARM_REG_SP)
            st = struct.unpack('<4I', uc.mem_read(sp, 16))
            self.calls.append(('add', self.reg(1), self.reg(2), self.reg(3)) + st)
            return self.ret(7)
        if addr in (SET_CAR, SET_HU):
            self.calls.append(('set', addr, self.reg(0)))
            return self.ret(0)

    def site(self, at, regs, stack=()):
        uc = self.uc
        uc.reg_write(UC_ARM_REG_CPSR, 0x10)          # user mode, ARM state (banks SP)
        sp = STACK - 0x100
        uc.mem_write(sp, b''.join(struct.pack('<I', v) for v in stack) or b'\0')
        uc.reg_write(UC_ARM_REG_SP, sp)
        for i, v in enumerate(regs):
            uc.reg_write(R[i], v)
        uc.emu_start(at, at + 4, count=20000)
        return uc.reg_read(UC_ARM_REG_R0)


def scenario(path, files):
    e = Emu(path, files)
    sink, obj = HEAP, HEAP + 0x1000
    e.site(0x124d98, [sink, 4])
    credits, = struct.unpack('<I', e.uc.mem_read(sink + 0x1c, 4))
    r = e.site(0x125010, [sink, 1, 60, 0], [0, 110, 0, 10000])
    e.site(0x120cc4, [obj, 1, 2, 3], [4])
    e.site(0x120d08, [obj, 1, 2, 3], [4])
    return e, credits, r


def main():
    path = sys.argv[1]
    fails = []

    def check(cond, what):
        if not cond:
            fails.append(what)

    e, credits, r = scenario(path, {})
    opens = [c for c in e.calls if c[0] == 'open']
    check(opens == [('open', '/ramdisk/sdmods/aa.cfg'), ('open', '/sdc1/mods/aa/aa.cfg')], f'no file opens {opens}')
    check(credits == 4, 'default credits')
    check(r == 7 and ('add', 1, 60, 0, 0, 110, 0, 10000) in e.calls, 'default video')
    check(not [c for c in e.calls if c[0] == 'assign'], 'no assign without file')
    check([c[1] for c in e.calls if c[0] == 'set'] == [SET_CAR, SET_HU], 'OEM setters still called')

    cfg = ('# test\r\ndpi=140\r\ncredits=2\r\nfps=30\r\nresolution=800x480\r\n'
           'make=Google\r\nmodel=Desktop Headunit\r\nyear=2024\r\nvehicle_id=X1\r\n'
           'hu_make=Google\r\nhu_model=Desktop Headunit\r\nhu_sw_build=b\r\nhu_sw_version=1.0\r\n')
    e, credits, r = scenario(path, {'/sdc1/mods/aa/aa.cfg': cfg})
    obj = HEAP + 0x1000
    check(credits == 2, f'cfg credits {credits}')
    check(('add', 1, 30, 0, 0, 140, 0, 10000) in e.calls, 'cfg video')
    got = [(c[1] - obj, c[2]) for c in e.calls if c[0] == 'assign']
    want = [(0x14, 'Google'), (0x30, 'Desktop Headunit'), (0x4c, '2024'), (0x68, 'X1'),
            (0x84, 'Google'), (0xa0, 'Desktop Headunit'), (0xbc, 'b'), (0xd8, '1.0')]
    check(got == want, f'identity {got}')
    check(len([c for c in e.calls if c[0] == 'open']) == 2, 'config read once')

    e, credits, r = scenario(path, {'/ramdisk/sdmods/aa.cfg': 'dpi=120\nfps=99\n', '/sdc1/mods/aa/aa.cfg': 'dpi=200\n'})
    check(('add', 1, 60, 0, 0, 120, 0, 10000) in e.calls and credits == 4, 'tmp first, invalid fps ignored')

    from pathlib import Path
    tpl = (Path(__file__).resolve().parent / 'aa.cfg').read_text()
    e, credits, r = scenario(path, {'/ramdisk/sdmods/aa.cfg': tpl.replace('#make=Google', 'make=Google')})
    check(('add', 1, 60, 0, 0, 110, 0, 10000) in e.calls and credits == 4, 'template = defaults')
    got = [(c[1] - obj, c[2]) for c in e.calls if c[0] == 'assign']
    check(got == [(0x14, 'Google')], f'template identity line at the end is read {got}')

    if fails:
        print('FAIL', *fails, sep='\n  ')
        sys.exit(1)
    print('PASS emulated call sites: defaults, full config, /tmp precedence, template')


if __name__ == '__main__':
    main()

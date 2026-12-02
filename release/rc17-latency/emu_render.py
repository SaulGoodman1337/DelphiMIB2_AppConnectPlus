#!/usr/bin/env python3
"""Runs the real OEM render function 0x11d36c (with the copy hook at
0x11d498) in the RC17 image for copy=0..3, screen calls mocked.
Usage: emu_render.py AndroidAuto.RC17-FastCopy"""
import sys, struct, os
sys.path.insert(0, __import__('os').path.dirname(__import__('os').path.abspath(__file__)))
import emu_rc17 as m
from unicorn.arm_const import *
LOGGER, GETP, GETB, POST = 0x104b78, 0x1048f0, 0x104f50, 0x105040
OBJ2 = 0x905000
class E(m.Emu):
    def mock(self, uc, addr, size, user):
        r = self.reg
        if addr == LOGGER:
            return self.ret(OBJ2)
        if addr == 0x104010:   # logger->enabled()
            return self.ret(0)
        if addr == GETP:
            self.calls.append(('getp', r(1))); return self.ret(0)
        if addr == GETB:
            self.calls.append(('getb', r(1))); uc.mem_write(r(2), struct.pack('<I', m.DST)); return self.ret(0)
        if addr == POST:
            self.calls.append(('post',)); return self.ret(0)
        return super().mock(uc, addr, size, user)
    def mock2(self, uc, addr, size, user):
        if addr == m.r9.RENDER and self.real: return
        return super().mock2(uc, addr, size, user)
fails = []
for mode in range(4):
    e = E(sys.argv[1], {'/ramdisk/sdmods/aa.cfg': f'copy={mode}\nprofile=1\n'})
    e.real = False; m.r9.video_obj(e); m.r9.decode(e); e.real = True
    e.uc.mem_write(OBJ2 + 0x1c, struct.pack('<I', 0x104010))
    w, h = 64, 48
    n = w * h * 3 // 2
    data = os.urandom(n); e.uc.mem_write(m.SRC, data)
    # screen globals the function reads must be non-zero
    e.uc.reg_write(UC_ARM_REG_R0, m.SRC); e.uc.reg_write(UC_ARM_REG_R1, w); e.uc.reg_write(UC_ARM_REG_R2, h)
    uc = e.uc
    uc.reg_write(UC_ARM_REG_CPSR, 0x10); uc.reg_write(UC_ARM_REG_SP, m.base.STACK - 0x400)
    uc.reg_write(UC_ARM_REG_R0, m.SRC); uc.reg_write(UC_ARM_REG_R1, w); uc.reg_write(UC_ARM_REG_R2, h)
    uc.reg_write(UC_ARM_REG_LR, m.r9.STOP)
    # make the screen-context global non-zero
    g = 0x11d4dc; base_r4 = struct.unpack('<I', uc.mem_read(g, 4))[0] + 0x11d378 + 8
    for off in (0x548, 0x54c, 0x554):
        a = base_r4 + off
        if struct.unpack('<I', uc.mem_read(a, 4))[0] == 0: uc.mem_write(a, struct.pack('<I', 0x906000 + off))
    sp0 = m.base.STACK - 0x400
    uc.emu_start(0x11d36c, m.r9.STOP, count=200000)
    got = bytes(uc.mem_read(m.DST, n))
    ok = got == data and uc.reg_read(UC_ARM_REG_SP) == sp0 and ('post',) in e.calls
    fails += [] if ok else [mode]
    print(mode, 'copy ok' if got == data else 'BAD', 'sp ok' if uc.reg_read(UC_ARM_REG_SP) == sp0 else 'SP BAD', [c for c in e.calls if c[0] in ('getb','post')][-2:], 'r4', hex(uc.reg_read(UC_ARM_REG_R4)))
if fails:
    print('FAIL render modes', fails); sys.exit(1)
print('PASS render function with copy hook, copy=0..3')

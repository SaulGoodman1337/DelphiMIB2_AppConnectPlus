#!/usr/bin/env python3
"""Emulates RC9 inside the real RC9 binary image (unicorn, ARMv7).

Usage: emu_rc9.py /path/to/AndroidAuto.RC9a-Profiler
Runs the patched ARM call sites (decode caller, flush, config hooks) and the
profiler thread function with mocked libc/OEM calls. Host-only; nothing runs
on the head unit. Needs: pip install unicorn
"""
import re
import struct
import sys
from pathlib import Path
from unicorn import UC_HOOK_CODE
from unicorn.arm_const import UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_CPSR

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / 'rc8-config'))
import emu_rc8 as base  # noqa: E402

SEM_INIT, SEM_WAIT, SEM_POST, PTHREAD = 0x10480c, 0x105214, 0x105058, 0x104cf8
VP_DECODE, RENDER, FLUSH, UNINIT = 0x13ed00, 0x11d36c, 0x126864, 0x13e47c
CLOCK, WRITE, SNPRINTF, DELAY, MEMCPY = 0x1048b4, 0x104d04, 0x104af4, 0x104adc, 0x104944
PIPE, PROF = 0x176740, 0x176778
STOP = 0x700000
OBJ, IN, OUT1, OUT2, DATA = 0x900100, 0x901000, 0x902000, 0x903000, 0x904000


class Emu(base.Emu):
    def __init__(self, path, files):
        super().__init__(path, files)
        self.sem, self.threads, self.log, self.clock = {}, [], b'', 0
        self.max_writes = None
        for a in (VP_DECODE, RENDER, FLUSH, UNINIT):
            self.uc.hook_add(UC_HOOK_CODE, self.mock2, begin=a, end=a)
        self.uc.mem_map(STOP, 0x1000)
        self.uc.mem_map(0x904000 & ~0xffff, 0x10000) if False else None

    def word(self, a):
        return struct.unpack('<I', self.uc.mem_read(a, 4))[0]

    def mock(self, uc, addr, size, user):
        r = self.reg
        if addr == SEM_INIT:
            self.sem[r(0)] = r(2); return self.ret(0)
        if addr == SEM_POST:
            self.sem[r(0)] = self.sem.get(r(0), 0) + 1; return self.ret(0)
        if addr == SEM_WAIT:
            s = r(0)
            if self.sem.get(s, 0) == 0 and s == PIPE + 16:      # done: let the render thread run once
                assert self.sem.get(PIPE, 0) == 1, 'render job missing'
                self.sem[PIPE] -= 1
                self.calls.append(('render', self.word(PIPE + 0x28), self.word(PIPE + 0x2c), self.word(PIPE + 0x30)))
                self.sem[s] = 1
            assert self.sem.get(s, 0) > 0, f'deadlock on {s:#x}'
            self.sem[s] -= 1
            return self.ret(0)
        if addr == PTHREAD:
            self.threads.append(r(2))
            uc.mem_write(r(0), struct.pack('<I', len(self.threads)))
            return self.ret(0)
        if addr == CLOCK:
            assert r(0) == 2
            self.clock += 1000                                  # 1 ms per call
            uc.mem_write(r(1), struct.pack('<II', self.clock // 1000000, (self.clock % 1000000) * 1000))
            return self.ret(0)
        if addr == MEMCPY:
            uc.mem_write(r(0), bytes(uc.mem_read(r(1), r(2)))); return self.ret(r(0))
        if addr == DELAY:
            assert r(0) == 1000; return self.ret(0)
        if addr == WRITE:
            self.calls.append(('write', r(0)))
            self.log += bytes(uc.mem_read(r(1), r(2)))
            if self.max_writes and len([c for c in self.calls if c[0] == 'write']) >= self.max_writes:
                uc.emu_stop()
            return self.ret(r(2))
        if addr == SNPRINTF:
            fmt = self.cstr(r(2))
            sp = uc.reg_read(UC_ARM_REG_SP)
            n = fmt.count('%u')
            args = [r(3)] + [self.word(sp + 4 * i) for i in range(n - 1)]
            text = re.sub('%u', lambda m, it=iter(args): str(next(it)), fmt).encode()[:r(1) - 1]
            uc.mem_write(r(0), text + b'\0')
            return self.ret(len(text))
        if addr == base.OPEN and self.cstr(r(0)).endswith('.log'):
            self.calls.append(('open_log', self.cstr(r(0)), r(1), r(2)))
            return self.ret(9)
        return super().mock(uc, addr, size, user)

    def mock2(self, uc, addr, size, user):
        r = self.reg
        if addr == VP_DECODE:
            req = struct.unpack('<5I', uc.mem_read(r(1), 20))
            self.calls.append(('decode', r(0), req, r(3)))
            uc.mem_write(r(2) + 8, struct.pack('<I', req[4]))
            return self.ret(0)
        if addr == RENDER:
            self.calls.append(('render', r(0), r(1), r(2))); return self.ret(0)
        if addr in (FLUSH, UNINIT):
            self.calls.append(('flush' if addr == FLUSH else 'uninit', r(0))); return self.ret(0)

    def thread(self, fn):
        uc = self.uc
        uc.reg_write(UC_ARM_REG_CPSR, 0x10)
        uc.reg_write(UC_ARM_REG_SP, base.STACK - 0x400)
        uc.reg_write(UC_ARM_REG_LR, STOP)
        uc.emu_start(fn, STOP, count=200000)


def video_obj(e, out2=OUT2):
    e.uc.mem_map(0x900000 & ~0xfffff | 0x100000, 0x10000) if False else None
    o = struct.pack('<B3x12I', 1, 800, 480, 7, IN, OUT1, out2, 0x1000, 0x1000, 0x1000 if out2 else 0, 0, 0, 0)
    e.uc.mem_write(OBJ, o)
    e.uc.mem_write(DATA, b'\x00\x00\x00\x01' + b'A' * 60)


def decode(e):
    return e.site(0x1252dc, [OBJ, 0, 0, 0], [DATA, 64])


def main():
    path = sys.argv[1]
    fails = []

    def check(cond, what):
        if not cond:
            fails.append(what)

    # A: profiler on
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'credits=3\nprofile=1\nprofile_log=/sdc1/p.log\n'})
    e.uc.mem_map(0x900000 + 0x100000, 0x10000)
    for at, regs, stack in ((0x124d98, [base.HEAP, 4], ()), (0x125010, [base.HEAP, 1, 60, 0], [0, 110, 0, 10000])):
        e.site(at, regs, stack)
    check(struct.unpack('<I', e.uc.mem_read(base.HEAP + 0x1c, 4))[0] == 3, 'credits from config')
    video_obj(e)
    results = [decode(e) for _ in range(3)]
    dec = [c for c in e.calls if c[0] == 'decode']
    check(results == [0, 0, 0], f'decode results {results}')
    check([c[2][3] for c in dec] == [OUT1, OUT2, OUT1], 'slots alternate')
    check([c[2][0] for c in dec] == [0, 1, 2] and all(c[2][2] == 64 and c[2][1] == IN and c[3] == 300 for c in dec), 'requests')
    check([c[1] for c in e.calls if c[0] == 'render'] == [OUT1, OUT2], 'render order')
    check(('open_log', '/sdc1/p.log', 0x109, 0o644) in e.calls, 'log opened O_WRONLY|O_APPEND|O_CREAT')
    check(len(e.threads) == 2, f'threads {len(e.threads)}')
    check(all(t % 2 == 0 for t in e.threads), 'thread entries must be ARM (QNX starts threads without interworking)')
    e.site(0x12567c, [OBJ])
    check(('flush', OBJ) in e.calls, 'flush hook')
    e.max_writes = 2
    e.thread(e.threads[0])                                    # profiler thread: header + first line
    lines = e.log.decode().split('\n')
    check(lines[0].startswith('# aa-profile v1:'), f'header {lines[0]!r}')
    m = re.match(r'1 n=(\d+) np=0 kB=0 dec=(\d+)/(\d+) wait=(\d+)/(\d+) ren=0/0 gap=(\d+)$', lines[1])
    check(m and m.group(1) == '3', f'line {lines[1]!r}')
    if m:
        check(int(m.group(2)) == 3000 and int(m.group(3)) == 1000, f'dec sums {lines[1]}')
        check(int(m.group(6)) > 0, 'gap')

    # B: no config -> profiler off, no clock calls, no log
    e = Emu(path, {})
    e.uc.mem_map(0x900000 + 0x100000, 0x10000)
    video_obj(e)
    decode(e)
    check(e.clock == 0 and not [c for c in e.calls if c[0] == 'open_log'], 'profiler off')
    check(len(e.threads) == 1, 'only render thread')

    if fails:
        print('FAIL', *fails, sep='\n  ')
        sys.exit(1)
    print('PASS emulated RC9: decode caller, two slots, flush hook, config, profiler thread line, profiler off')
    print('  ' + lines[1])


if __name__ == '__main__':
    main()
